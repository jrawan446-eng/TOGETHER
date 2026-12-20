package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.FriendsAndPrivacyRepository
import com.example.data.local.ExperienceRoomEntity
import com.example.data.local.FriendRequestEntity
import com.example.data.local.LocalAccountEntity
import com.example.data.local.TogetherDatabase
import com.example.model.PublicProfile
import com.example.viewmodel.toContactEntry
import com.example.viewmodel.toUserPrivate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TogetherFriendsAndPrivacyTest {

    private lateinit var context: Context
    private lateinit var db: TogetherDatabase
    private lateinit var repo: FriendsAndPrivacyRepository

    private val myUid = "uid_pk_alice"
    private val peerUid = "uid_uk_bob"

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TogetherDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = FriendsAndPrivacyRepository(
            context = context,
            accountDao = db.accountDao(),
            contactDao = db.contactDao(),
            friendRequestDao = db.friendRequestDao()
        )
        db.accountDao().upsert(
            LocalAccountEntity(
                uid = myUid,
                email = "alice@example.com",
                username = "alice",
                usernameLower = "alice",
                displayName = "Alice",
                countryCode = "+92",
                passwordHash = "test_hash",
                passwordSalt = "test_salt",
                ecdhPublicKey = "test_pub",
                ecdhPrivateKeyEnc = "test_priv",
                togetherNumber = "1234567890",
                togetherCountryIso = "PK",
                togetherCountryDialCode = "+92",
                togetherQualifiedNumber = "PK_1234567890"
            )
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun peerProfile(whoCanFriendRequest: String = "EVERYONE") = PublicProfile(
        id = peerUid,
        userId = peerUid,
        username = "bob",
        usernameLower = "bob",
        displayName = "Bob UK",
        togetherNumber = "1234567890",
        togetherCountryIso = "GB",
        togetherCountryDialCode = "+44",
        togetherQualifiedNumber = "GB_1234567890",
        whoCanFriendRequest = whoCanFriendRequest
    )

    @Test
    fun deterministicRequestIdIsSymmetric() {
        assertEquals(
            repo.deterministicRequestId("uid_a", "uid_b"),
            repo.deterministicRequestId("uid_b", "uid_a")
        )
        assertTrue(repo.deterministicRequestId("uid_b", "uid_a").startsWith("fr_"))
    }

    @Test
    fun preventsSelfRequest() = runBlocking {
        val selfProfile = PublicProfile(id = myUid, userId = myUid, username = "alice", displayName = "Alice")
        val res = repo.sendFriendRequest(myUid, selfProfile)
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()?.message?.contains("yourself", ignoreCase = true) == true)
    }

    @Test
    fun preventsDuplicatePendingRequest() = runBlocking {
        val first = repo.sendFriendRequest(myUid, peerProfile())
        assertTrue(first.isSuccess)
        val duplicate = repo.sendFriendRequest(myUid, peerProfile())
        assertTrue(duplicate.isFailure)
        assertTrue(duplicate.exceptionOrNull()?.message?.contains("already sent", ignoreCase = true) == true)
    }

    @Test
    fun blocksRequestWhenReceiverPrivacyIsNobody() = runBlocking {
        val res = repo.sendFriendRequest(myUid, peerProfile(whoCanFriendRequest = "NOBODY"))
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()?.message?.contains("privacy", ignoreCase = true) == true)
    }

    @Test
    fun blocksRequestToBlockedUserAndUnblocksCleanly() = runBlocking {
        repo.setBlockedState(myUid, peerUid, blocked = true)
        val blockedAttempt = repo.sendFriendRequest(myUid, peerProfile())
        assertTrue(blockedAttempt.isFailure)

        val accAfterBlock = db.accountDao().getAccount(myUid)!!
        assertTrue(accAfterBlock.toUserPrivate().blockedUids.contains(peerUid))

        repo.setBlockedState(myUid, peerUid, blocked = false)
        val accAfterUnblock = db.accountDao().getAccount(myUid)!!
        assertFalse(accAfterUnblock.toUserPrivate().blockedUids.contains(peerUid))
        assertTrue(repo.sendFriendRequest(myUid, peerProfile()).isSuccess)
    }

    @Test
    fun acceptAndRemoveFriendMaintainQualifiedTogetherNumber() = runBlocking {
        val incoming = FriendRequestEntity(
            requestId = repo.deterministicRequestId(myUid, peerUid),
            ownerUid = myUid,
            senderUid = peerUid,
            senderName = "Bob UK",
            senderUsername = "bob",
            senderTogetherNumber = "1234567890",
            senderCountryIso = "GB",
            senderCountryDialCode = "+44",
            senderQualifiedDisplay = "GB +44 1234567890",
            receiverUid = myUid,
            status = "PENDING",
            direction = "INCOMING"
        )
        db.friendRequestDao().upsert(incoming)

        assertEquals(1, repo.observeIncomingPending(myUid).first().size)
        assertTrue(repo.acceptFriendRequest(myUid, incoming).isSuccess)
        assertEquals(0, repo.observeIncomingPending(myUid).first().size)

        val contact = db.contactDao().getContact(myUid, peerUid)!!
        val entry = contact.toContactEntry()
        assertEquals("GB", entry.togetherCountryIso)
        assertEquals("+44", entry.togetherCountryDialCode)
        assertEquals("GB_1234567890", entry.togetherQualifiedNumber)
        assertEquals("FRIEND", entry.friendshipStatus)

        repo.removeFriend(myUid, peerUid)
        assertNull(db.contactDao().getContact(myUid, peerUid))
        assertNull(db.friendRequestDao().getById(incoming.requestId))
    }

    @Test
    fun rejectIgnoreAndBlockResponsesUpdateStatus() = runBlocking {
        val reqId = repo.deterministicRequestId(myUid, "uid_charlie")
        val req = FriendRequestEntity(
            requestId = reqId,
            ownerUid = myUid,
            senderUid = "uid_charlie",
            senderName = "Charlie",
            senderUsername = "charlie",
            receiverUid = myUid,
            status = "PENDING",
            direction = "INCOMING"
        )
        db.friendRequestDao().upsert(req)

        repo.respondToFriendRequest(myUid, req, "IGNORED")
        assertEquals("IGNORED", db.friendRequestDao().getById(reqId)?.status)

        repo.respondToFriendRequest(myUid, req, "REJECTED")
        assertEquals("REJECTED", db.friendRequestDao().getById(reqId)?.status)

        repo.respondToFriendRequest(myUid, req, "BLOCKED")
        assertEquals("BLOCKED", db.friendRequestDao().getById(reqId)?.status)
        assertTrue(db.accountDao().getAccount(myUid)!!.toUserPrivate().blockedUids.contains("uid_charlie"))
    }

    @Test
    fun privacyFieldsAndWatchRoomConversationFieldsPersist() = runBlocking {
        val acc = db.accountDao().getAccount(myUid)!!.copy(
            whoCanFriendRequest = "FRIENDS_ONLY",
            whoCanViewProfile = "FRIENDS_ONLY",
            onlineStatusVisibility = "NOBODY",
            whoCanCall = "FRIENDS_ONLY",
            whoCanViewPosts = "NOBODY",
            whoCanDiscoverAccount = "FRIENDS_ONLY",
            whoCanMessage = "CONTACTS",
            lastSeenVisibility = "NOBODY"
        )
        db.accountDao().upsert(acc)
        val mapped = db.accountDao().getAccount(myUid)!!.toUserPrivate()
        assertEquals("FRIENDS_ONLY", mapped.whoCanFriendRequest)
        assertEquals("FRIENDS_ONLY", mapped.whoCanViewProfile)
        assertEquals("NOBODY", mapped.onlineStatusVisibility)
        assertEquals("FRIENDS_ONLY", mapped.whoCanCall)
        assertEquals("NOBODY", mapped.whoCanViewPosts)
        assertEquals("FRIENDS_ONLY", mapped.whoCanDiscoverAccount)
        assertEquals("CONTACTS", mapped.whoCanMessage)
        assertEquals("NOBODY", mapped.lastSeenVisibility)

        val watchRoom = ExperienceRoomEntity(
            id = "wr_test_01",
            ownerUid = myUid,
            roomType = "WATCH",
            title = "Movie Night",
            hostUid = myUid,
            memberUidsCsv = "$myUid,$peerUid",
            conversationId = "chat_alice_bob",
            mediaUrl = "https://www.youtube.com/watch?v=aqz-KE-bpKQ",
            sessionActive = true
        )
        db.experienceRoomDao().upsert(watchRoom)
        val loadedRoom = db.experienceRoomDao().getRoom(myUid, "wr_test_01")!!
        assertEquals("chat_alice_bob", loadedRoom.conversationId)
        assertEquals("https://www.youtube.com/watch?v=aqz-KE-bpKQ", loadedRoom.mediaUrl)
        assertTrue(loadedRoom.sessionActive)
    }
}
