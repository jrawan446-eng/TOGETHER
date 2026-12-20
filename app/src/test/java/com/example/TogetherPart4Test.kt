package com.example

import com.example.data.local.StatusEntity
import com.example.data.local.TogetherDatabase
import com.example.p2p.BusinessQrCard
import com.example.p2p.PeerIdentityCard
import com.example.ui.components.TogetherTab
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TogetherPart4Test {

    @Test
    fun `status idempotency key prevents duplicate rows on retry`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val db = TogetherDatabase.getInstance(context)
        val dao = db.statusDao()
        val stableId = "st_idempotent_001"
        val status = StatusEntity(
            id = stableId,
            ownerUid = "owner_p4",
            authorUid = "owner_p4",
            authorName = "Tester",
            authorUsername = "tester",
            authorAvatarColorHex = "#6366F1",
            mediaType = "TEXT",
            caption = "Hello world",
            bgColorHex = "#312E81",
            visibility = "CONTACTS"
        )

        dao.upsert(status)
        dao.upsert(status.copy(caption = "Hello world"))

        val stored = dao.getStatus("owner_p4", stableId)
        assertNotNull(stored)
        assertEquals(stableId, stored?.id)
        assertEquals("Hello world", stored?.caption)
        dao.delete("owner_p4", stableId)
    }

    @Test
    fun `business qr uri round trips cleanly and contains no private secrets`() {
        val card = BusinessQrCard(
            ownerUid = "biz_owner_42",
            companyName = "Apex Tech Studio",
            category = "Software",
            togetherNumber = "923001234567",
            countryIso = "PK",
            verifiedBadge = true
        )
        val uri = card.toQrUri()
        assertTrue(uri.startsWith("together://business?"))
        assertFalse(uri.contains("token", ignoreCase = true))
        assertFalse(uri.contains("secret", ignoreCase = true))
        assertFalse(uri.contains("password", ignoreCase = true))

        val decoded = BusinessQrCard.fromQrString(uri)
        assertNotNull(decoded)
        assertEquals("biz_owner_42", decoded?.ownerUid)
        assertEquals("Apex Tech Studio", decoded?.companyName)
        assertEquals("Software", decoded?.category)
        assertEquals("923001234567", decoded?.togetherNumber)
        assertEquals("PK", decoded?.countryIso)
        assertEquals(true, decoded?.verifiedBadge)
    }

    @Test
    fun `personal qr uri rejects invalid payloads and contains no private credentials`() {
        val peer = PeerIdentityCard(
            uid = "peer_u_99",
            username = "ali_dev",
            displayName = "Ali",
            ecdhPublicKey = "PUBLIC_ECDH_KEY_SAMPLE",
            togetherNumber = "447700900123",
            togetherCountryIso = "GB",
            togetherCountryDialCode = "+44"
        )
        val uri = peer.toQrUri()
        assertTrue(uri.startsWith("together://peer?"))
        assertFalse(uri.contains("token", ignoreCase = true))
        assertFalse(uri.contains("password", ignoreCase = true))
        assertFalse(uri.contains("private", ignoreCase = true))

        val decoded = PeerIdentityCard.fromQrString(uri)
        assertNotNull(decoded)
        assertEquals("peer_u_99", decoded?.uid)
        assertEquals("ali_dev", decoded?.username)

        assertNull(PeerIdentityCard.fromQrString("https://evil.example/token=123"))
        assertNull(BusinessQrCard.fromQrString(uri))
    }

    @Test
    fun `bottom navigation enum preserves exactly 5 tabs with central TOGETHER and no AI tab`() {
        val tabs = TogetherTab.entries
        assertEquals(5, tabs.size)
        assertEquals(TogetherTab.CALLS, tabs[0])
        assertEquals(TogetherTab.CHAT, tabs[1])
        assertEquals(TogetherTab.TOGETHER, tabs[2])
        assertEquals(TogetherTab.STATUS, tabs[3])
        assertEquals(TogetherTab.WORK, tabs[4])
        assertTrue(tabs.none { it.name.contains("AI", ignoreCase = true) })
    }
}
