package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.core.CryptoManager
import com.example.core.KeystoreCryptoManager
import com.example.data.AuthRepository
import com.example.data.local.LocalAccountEntity
import com.example.data.local.StatusEntity
import com.example.data.local.TogetherDatabase
import com.example.model.WorkspaceRoom
import com.example.model.WorkspaceStroke
import com.example.p2p.P2pEnvelope
import com.example.p2p.P2pPacketTypes
import com.example.p2p.PeerIdentityCard
import com.example.p2p.TogetherP2pEngine
import com.example.p2p.applyWorkspaceOp
import com.example.p2p.mergeStrokesJson
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.QrDiscoveryScreen
import com.example.ui.screens.WorkspaceScreen
import com.example.ui.theme.TogetherTheme
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TogetherCoreFeaturesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `CryptoManager TG2 ECDH envelope roundtrips across two keypairs and falls back for TG1`() {
        val alice = KeystoreCryptoManager.generateEcdhKeyPair()
        val bob = KeystoreCryptoManager.generateEcdhKeyPair()

        val aliceShared = KeystoreCryptoManager.deriveSharedSecretHex(alice.privateKeyBase64, bob.publicKeyBase64)!!
        val bobShared = KeystoreCryptoManager.deriveSharedSecretHex(bob.privateKeyBase64, alice.publicKeyBase64)!!

        val payload = "{\"type\":\"CHAT_MESSAGE\",\"body\":\"Hello E2EE Relay\"}"
        val tg2Frame = CryptoManager.encryptEcdhEnvelope(
            plaintext = payload,
            sharedKeyHex = aliceShared,
            senderPublicKeyBase64 = alice.publicKeyBase64
        )
        assertNotNull(tg2Frame)
        assertTrue(tg2Frame!!.startsWith("TG2:"))
        assertEquals(alice.publicKeyBase64, CryptoManager.extractTg2SenderPublicKey(tg2Frame))

        val decryptedOnBob = CryptoManager.decryptTg2Envelope(tg2Frame, bobShared)
        assertEquals(payload, decryptedOnBob)

        // Wrong recipient shared key cannot decrypt TG2 frame
        val eve = KeystoreCryptoManager.generateEcdhKeyPair()
        val eveShared = KeystoreCryptoManager.deriveSharedSecretHex(eve.privateKeyBase64, alice.publicKeyBase64)!!
        assertNull(CryptoManager.decryptTg2Envelope(tg2Frame, eveShared))

        // Legacy TG1 symmetric key fallback still roundtrips cleanly
        val key = CryptoManager.deriveDirectTopicKey("tg_peer_b")
        val tg1 = CryptoManager.encryptWithKey(payload, key)
        assertTrue(tg1.startsWith("TG1:"))
        assertEquals(payload, CryptoManager.decryptWithKey(tg1, key))
    }

    @Test
    fun `TogetherP2pEngine syncs STATUS_VIEW and STATUS_REACT updates without duplicate viewers`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TogetherDatabase.getInstance(context)
        val ts = System.currentTimeMillis()
        val ownerUid = "tg_owner_$ts"
        val peerUid = "tg_viewer_$ts"

        val pair = KeystoreCryptoManager.generateEcdhKeyPair()
        db.accountDao().upsert(
            LocalAccountEntity(
                uid = ownerUid,
                username = "owner_$ts",
                usernameLower = "owner_$ts",
                displayName = "Owner Phone A",
                countryCode = "+92",
                phoneNumber = "300${ts % 10000000}",
                e164Phone = "+92300${ts % 10000000}",
                phoneHash = "h_$ts",
                passwordSalt = "salt",
                passwordHash = "hash",
                ecdhPublicKey = pair.publicKeyBase64,
                ecdhPrivateKeyEnc = KeystoreCryptoManager.sealWithKeystore(pair.privateKeyBase64),
                authMode = "TESTING"
            )
        )

        val statusId = "st_test_1"
        db.statusDao().upsert(
            StatusEntity(
                id = statusId,
                ownerUid = ownerUid,
                authorUid = ownerUid,
                authorName = "Owner Phone A",
                authorUsername = "owner_$ts",
                mediaType = "TEXT",
                caption = "Live from Phone A",
                visibility = "EVERYONE",
                createdAtMs = ts,
                expiresAtMs = ts + 86_400_000L
            )
        )

        val engine = TogetherP2pEngine(context)
        engine.setActiveUidForTest(ownerUid)

        val viewEnv = P2pEnvelope(
            packetId = "sv_pkt_1",
            type = P2pPacketTypes.STATUS_VIEW,
            senderUid = peerUid,
            senderName = "Viewer Phone B",
            senderUsername = "viewer_b",
            targetUid = ownerUid,
            payloadJson = JSONObject()
                .put("statusId", statusId)
                .put("viewerUid", peerUid)
                .put("viewerName", "Viewer Phone B")
                .put("viewedAtMs", ts + 1000L)
                .toString()
        )
        engine.handleIncomingEnvelope(viewEnv, viaDirectLan = false)
        // Duplicate view with same viewerUid must deduplicate cleanly
        engine.handleIncomingEnvelope(viewEnv.copy(packetId = "sv_pkt_2"), viaDirectLan = false)

        val reactEnv = P2pEnvelope(
            packetId = "sr_pkt_1",
            type = P2pPacketTypes.STATUS_REACT,
            senderUid = peerUid,
            senderName = "Viewer Phone B",
            targetUid = ownerUid,
            payloadJson = JSONObject()
                .put("statusId", statusId)
                .put("reactorUid", peerUid)
                .put("reactorName", "Viewer Phone B")
                .put("emoji", "🔥")
                .toString()
        )
        engine.handleIncomingEnvelope(reactEnv, viaDirectLan = false)

        val updated = db.statusDao().getStatus(ownerUid, statusId)
        assertNotNull(updated)
        assertEquals(peerUid, updated!!.viewerUidsCsv)
        assertTrue(updated.viewerEntriesCsv.contains("Viewer Phone B"))
        assertEquals("🔥 (Viewer Phone B)", updated.reactionSummary)
    }

    @Test
    fun `CRDT mergeStrokesJson and applyWorkspaceOp handle concurrent strokes undo redo and clear`() {
        val s1 = JSONObject()
            .put("id", "st_a1")
            .put("authorUid", "uid_a")
            .put("authorName", "Phone A")
            .put("toolType", "PEN")
            .put("colorHex", "#14B8A6")
            .put("strokeWidth", 6.0)
            .put("pointsEncoded", "0.1,0.1;0.5,0.5")
            .put("timestampMs", 1000L)
            .put("erased", false)

        val s2 = JSONObject()
            .put("id", "st_b1")
            .put("authorUid", "uid_b")
            .put("authorName", "Phone B")
            .put("toolType", "ARROW")
            .put("colorHex", "#6366F1")
            .put("strokeWidth", 5.0)
            .put("pointsEncoded", "0.2,0.2;0.8,0.8")
            .put("timestampMs", 1050L)
            .put("erased", false)

        // Concurrent strokes from A and B merge without overwriting each other
        val jsonA = JSONArray().put(s1).toString()
        val jsonB = JSONArray().put(s2).toString()
        val merged = mergeStrokesJson(jsonA, jsonB)
        val mergedArr = JSONArray(merged)
        assertEquals(2, mergedArr.length())

        // Undo via SET_ERASED(true), Redo via SET_ERASED(false)
        val undone = applyWorkspaceOp(merged, op = "SET_ERASED", strokeId = "st_a1", erased = true)
        assertTrue(JSONArray(undone).getJSONObject(0).getBoolean("erased"))
        val redone = applyWorkspaceOp(undone, op = "SET_ERASED", strokeId = "st_a1", erased = false)
        assertFalse(JSONArray(redone).getJSONObject(0).getBoolean("erased"))

        // Clear board with cutoff marks earlier strokes erased while preserving post-clear stroke
        val s3PostClear = JSONObject(s1.toString()).put("id", "st_c1").put("timestampMs", 2500L)
        val withNewer = applyWorkspaceOp(redone, op = "UPSERT", strokeObj = s3PostClear)
        val cleared = applyWorkspaceOp(withNewer, op = "CLEAR", clearTimestampMs = 2000L)
        val clearedArr = JSONArray(cleared)
        assertEquals(3, clearedArr.length())
        assertTrue(clearedArr.getJSONObject(0).getBoolean("erased"))
        assertTrue(clearedArr.getJSONObject(1).getBoolean("erased"))
        assertFalse(clearedArr.getJSONObject(2).getBoolean("erased"))
    }

    @Test
    fun `WorkspaceScreen renders full multi-tool bar undo redo and sync banner`() {
        var undoCalled = false
        var redoCalled = false
        var clearCalled = false

        val room = WorkspaceRoom(
            id = "ws_test",
            ownerUid = "uid_a",
            title = "Design Review",
            memberUids = listOf("uid_a", "uid_b")
        )
        val strokes = listOf(
            WorkspaceStroke(
                id = "st_1",
                workspaceId = "ws_test",
                authorUid = "uid_a",
                toolType = "RECT",
                colorHex = "#14B8A6",
                strokeWidth = 6.0,
                pointsEncoded = "0.1,0.1;0.4,0.4",
                timestampMs = 1000L
            )
        )

        composeRule.setContent {
            TogetherTheme(darkTheme = true) {
                WorkspaceScreen(
                    workspace = room,
                    tasks = emptyList(),
                    strokes = strokes,
                    canRedo = true,
                    syncStatusText = "2 collaborator(s) • LAN Direct P2P + E2EE Relay",
                    onBack = {},
                    onSaveNotes = {},
                    onSaveLinks = {},
                    onAddTask = { _, _ -> },
                    onToggleTask = {},
                    onAddStroke = { _, _, _ -> },
                    onUndo = { undoCalled = true },
                    onRedo = { redoCalled = true },
                    onClearBoard = { clearCalled = true },
                    onSummarizeWithAi = {}
                )
            }
        }

        composeRule.onNodeWithText("2 collaborator(s) • LAN Direct P2P + E2EE Relay").assertIsDisplayed()
        listOf("pen", "eraser", "line", "arrow", "rect", "circle", "text").forEach { tool ->
            composeRule.onNodeWithTag("workspace_tool_row")
                .performScrollToNode(hasTestTag("workspace_tool_$tool"))
            composeRule.onNodeWithTag("workspace_tool_$tool").assertIsDisplayed()
        }

        composeRule.onNodeWithTag("workspace_undo_button").performClick()
        composeRule.onNodeWithTag("workspace_redo_button").performClick()
        composeRule.onNodeWithTag("workspace_clear_board_button").performClick()

        assertTrue(undoCalled)
        assertTrue(redoCalled)
        assertTrue(clearCalled)
    }

    @Test
    fun `QrDiscoveryScreen scanner tab displays flashlight gallery controls and imports peer card`() {
        val myCard = PeerIdentityCard(
            uid = "tg_me_1",
            username = "ali_pk",
            displayName = "Ali",
            ecdhPublicKey = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEme"
        )
        val friendCard = PeerIdentityCard(
            uid = "tg_friend_2",
            username = "sara_99",
            displayName = "Sara Ahmed",
            ecdhPublicKey = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEfriend"
        )
        var importedPeer: PeerIdentityCard? = null

        composeRule.setContent {
            TogetherTheme(darkTheme = true) {
                QrDiscoveryScreen(
                    myCard = myCard,
                    onBack = {},
                    onImportPeer = { card, _ -> importedPeer = card }
                )
            }
        }

        composeRule.onNodeWithTag("qr_tab_scanner").performClick()
        composeRule.onNodeWithTag("qr_torch_button").assertIsDisplayed()
        composeRule.onNodeWithTag("qr_gallery_button").assertIsDisplayed()

        composeRule.onNodeWithTag("qr_manual_uri_input").performScrollTo().performTextInput(friendCard.toQrUri())
        composeRule.onNodeWithText("Import Peer Identity").performScrollTo().performClick()

        composeRule.onNodeWithText("Sara Ahmed").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Start Chat").performScrollTo().performClick()
        assertEquals("sara_99", importedPeer?.username)
    }

    @Test
    fun `AuthScreen displays three unified login options without mobile phone inputs`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, TogetherDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val authRepo = AuthRepository(
            context = context,
            accountDao = db.accountDao(),
            settingsDao = db.settingsDao(),
            securityDao = db.securityDao(),
            marketplaceDao = db.numberMarketplaceDao()
        )

        try {
            composeRule.setContent {
                TogetherTheme(darkTheme = true) {
                    AuthScreen(
                        authRepository = authRepo,
                        savedAccounts = emptyList(),
                        marketplaceListings = emptyList(),
                        pricingConfigs = emptyList(),
                        onAuthSuccess = {}
                    )
                }
            }

            composeRule.onNodeWithTag("login_option_gmail").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("login_option_username").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("login_option_together_number").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("auth_phone_input").assertDoesNotExist()
            composeRule.onNodeWithTag("auth_country_code_button").assertDoesNotExist()
        } finally {
            db.close()
        }
    }

    @Test
    fun `DISCOVERY_BEACON preserves ECDH public key and LAN endpoint in addContactFromProfile and createOrOpenDirectChat`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TogetherDatabase.getInstance(context)
        val ts = System.currentTimeMillis()
        val aliceUid = "tg_alice_disc_$ts"
        val bobUid = "tg_bob_disc_$ts"
        val aliceKeys = KeystoreCryptoManager.generateEcdhKeyPair()
        val bobKeys = KeystoreCryptoManager.generateEcdhKeyPair()

        db.accountDao().upsert(
            LocalAccountEntity(
                uid = aliceUid,
                username = "alice_$ts",
                usernameLower = "alice_$ts",
                displayName = "Alice",
                countryCode = "+1",
                phoneNumber = "555${ts % 10000000}",
                e164Phone = "+1555${ts % 10000000}",
                phoneHash = "ha_$ts",
                passwordSalt = "salt",
                passwordHash = "hash",
                ecdhPublicKey = aliceKeys.publicKeyBase64,
                ecdhPrivateKeyEnc = KeystoreCryptoManager.sealWithKeystore(aliceKeys.privateKeyBase64),
                authMode = "TESTING"
            )
        )

        val engine = TogetherP2pEngine(context)
        engine.setActiveUidForTest(aliceUid)

        val bobCard = PeerIdentityCard(
            uid = bobUid,
            username = "bob_$ts",
            displayName = "Bob Phone B",
            phoneHash = "hb_$ts",
            phoneMasked = "+1***4567",
            bio = "On LAN",
            avatarColorHex = "#6366F1",
            ecdhPublicKey = bobKeys.publicKeyBase64,
            lanIp = "192.168.1.42",
            lanPort = 45678,
            online = true
        )

        engine.handleIncomingEnvelope(
            P2pEnvelope(
                packetId = "beacon_bob_$ts",
                type = P2pPacketTypes.DISCOVERY_BEACON,
                senderUid = bobUid,
                senderName = bobCard.displayName,
                senderUsername = bobCard.username,
                senderPublicKey = bobCard.ecdhPublicKey,
                senderLanIp = bobCard.lanIp,
                senderLanPort = bobCard.lanPort,
                targetUid = aliceUid,
                payloadJson = bobCard.toJsonString()
            ),
            viaDirectLan = false
        )

        val publicProfile = com.example.model.PublicProfile(
            id = bobUid,
            userId = bobUid,
            username = bobCard.username,
            usernameLower = bobCard.username.lowercase(),
            displayName = bobCard.displayName,
            online = true
        )

        val savedContact = engine.addContactFromProfile(publicProfile)
        assertEquals(bobKeys.publicKeyBase64, savedContact.ecdhPublicKey)
        assertEquals("192.168.1.42", savedContact.peerIp)
        assertEquals(45678, savedContact.peerPort)

        val thread = engine.createOrOpenDirectChat(publicProfile)
        val expectedShared = KeystoreCryptoManager.deriveSharedSecretHex(
            aliceKeys.privateKeyBase64,
            bobKeys.publicKeyBase64
        )
        assertEquals(expectedShared, thread.sharedKeyHex)
        assertTrue(thread.e2eeEnabled)
    }

    @Test
    fun `CHAT_MESSAGE decrypts cleanly with shared ECDH key and DELIVERY_ACK promotes status`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TogetherDatabase.getInstance(context)
        val ts = System.currentTimeMillis()
        val aliceUid = "tg_alice_msg_$ts"
        val bobUid = "tg_bob_msg_$ts"
        val aliceKeys = KeystoreCryptoManager.generateEcdhKeyPair()
        val bobKeys = KeystoreCryptoManager.generateEcdhKeyPair()

        db.accountDao().upsert(
            LocalAccountEntity(
                uid = aliceUid,
                username = "alicem_$ts",
                usernameLower = "alicem_$ts",
                displayName = "Alice M",
                countryCode = "+1",
                phoneNumber = "555${(ts + 1) % 10000000}",
                e164Phone = "+1555${(ts + 1) % 10000000}",
                phoneHash = "ham_$ts",
                passwordSalt = "salt",
                passwordHash = "hash",
                ecdhPublicKey = aliceKeys.publicKeyBase64,
                ecdhPrivateKeyEnc = KeystoreCryptoManager.sealWithKeystore(aliceKeys.privateKeyBase64),
                authMode = "TESTING"
            )
        )

        val engine = TogetherP2pEngine(context)
        engine.setActiveUidForTest(aliceUid)

        val chatId = engine.buildDirectChatId(aliceUid, bobUid)
        val sharedKeyHex = KeystoreCryptoManager.deriveSharedSecretHex(
            aliceKeys.privateKeyBase64,
            bobKeys.publicKeyBase64
        )!!
        val fp = KeystoreCryptoManager.formatPublicKeyFingerprint(bobKeys.publicKeyBase64)
        val secretText = "Hello live from Phone B!"
        val encryptedBody = CryptoManager.encryptMessage(secretText, chatId, fp, sharedKeyHex)
        val msgId = "msg_in_$ts"

        val incomingEnv = P2pEnvelope(
            packetId = "chat_pkt_$ts",
            type = P2pPacketTypes.CHAT_MESSAGE,
            senderUid = bobUid,
            senderName = "Bob M",
            senderUsername = "bobm_$ts",
            senderPublicKey = bobKeys.publicKeyBase64,
            targetUid = aliceUid,
            chatId = chatId,
            payloadJson = JSONObject()
                .put("messageId", msgId)
                .put("chatId", chatId)
                .put("chatType", "DIRECT")
                .put("memberUids", JSONArray(listOf(aliceUid, bobUid)))
                .put("senderName", "Bob M")
                .put("messageType", "TEXT")
                .put("body", encryptedBody)
                .put("encrypted", true)
                .put("e2eeFingerprint", fp)
                .put("createdAtMs", ts)
                .toString()
        )

        engine.handleIncomingEnvelope(incomingEnv, viaDirectLan = true)

        val savedThread = db.chatDao().getChat(aliceUid, chatId)
        assertNotNull(savedThread)
        assertEquals(secretText, savedThread!!.lastMessageText)
        assertEquals(sharedKeyHex, savedThread.sharedKeyHex)

        // Now verify DELIVERY_ACK promotes SENT -> DELIVERED -> READ (and never downgrades READ -> DELIVERED)
        val outMsgId = "msg_out_$ts"
        db.chatDao().upsertMessage(
            com.example.data.local.MessageEntity(
                id = outMsgId,
                ownerUid = aliceUid,
                chatId = chatId,
                senderId = aliceUid,
                senderName = "Alice M",
                memberUidsCsv = "$aliceUid,$bobUid",
                messageType = "TEXT",
                body = "Hi Bob!",
                encrypted = false,
                deliveryStatus = "SENT",
                createdAtMs = ts,
                updatedAtMs = ts
            )
        )

        engine.handleIncomingEnvelope(
            P2pEnvelope(
                packetId = "ack_d_$ts",
                type = P2pPacketTypes.DELIVERY_ACK,
                senderUid = bobUid,
                senderName = "Bob M",
                targetUid = aliceUid,
                chatId = chatId,
                payloadJson = JSONObject().put("messageIds", JSONArray().put(outMsgId)).put("status", "DELIVERED").toString()
            ),
            viaDirectLan = true
        )
        assertEquals("DELIVERED", db.chatDao().getMessage(aliceUid, outMsgId)?.deliveryStatus)

        engine.handleIncomingEnvelope(
            P2pEnvelope(
                packetId = "ack_r_$ts",
                type = P2pPacketTypes.DELIVERY_ACK,
                senderUid = bobUid,
                senderName = "Bob M",
                targetUid = aliceUid,
                chatId = chatId,
                payloadJson = JSONObject().put("messageIds", JSONArray().put(outMsgId)).put("status", "READ").toString()
            ),
            viaDirectLan = true
        )
        assertEquals("READ", db.chatDao().getMessage(aliceUid, outMsgId)?.deliveryStatus)

        engine.handleIncomingEnvelope(
            P2pEnvelope(
                packetId = "ack_stale_d_$ts",
                type = P2pPacketTypes.DELIVERY_ACK,
                senderUid = bobUid,
                senderName = "Bob M",
                targetUid = aliceUid,
                chatId = chatId,
                payloadJson = JSONObject().put("messageIds", JSONArray().put(outMsgId)).put("status", "DELIVERED").toString()
            ),
            viaDirectLan = true
        )
        assertEquals("READ", db.chatDao().getMessage(aliceUid, outMsgId)?.deliveryStatus)
    }

    @Test
    fun `sendTypingIndicator deduplicates repeated false and throttles rapid true calls`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TogetherDatabase.getInstance(context)
        val ts = System.currentTimeMillis()
        val aliceUid = "tg_alice_typ_$ts"
        val bobUid = "tg_bob_typ_$ts"
        val aliceKeys = KeystoreCryptoManager.generateEcdhKeyPair()

        db.accountDao().upsert(
            LocalAccountEntity(
                uid = aliceUid,
                username = "alicet_$ts",
                usernameLower = "alicet_$ts",
                displayName = "Alice T",
                countryCode = "+1",
                phoneNumber = "555${(ts + 2) % 10000000}",
                e164Phone = "+1555${(ts + 2) % 10000000}",
                phoneHash = "hat_$ts",
                passwordSalt = "salt",
                passwordHash = "hash",
                ecdhPublicKey = aliceKeys.publicKeyBase64,
                ecdhPrivateKeyEnc = KeystoreCryptoManager.sealWithKeystore(aliceKeys.privateKeyBase64),
                authMode = "TESTING"
            )
        )

        val engine = TogetherP2pEngine(context)
        engine.setActiveUidForTest(aliceUid)
        val chat = com.example.data.local.ChatThreadEntity(
            id = engine.buildDirectChatId(aliceUid, bobUid),
            ownerUid = aliceUid,
            chatType = "DIRECT",
            title = "Bob T",
            createdBy = aliceUid,
            memberUidsCsv = "$aliceUid,$bobUid"
        )
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val beforeCount = db.usageMetricDao().getMetric(today)?.relayRequests ?: 0L

        // Initial false must be ignored completely (no relay request)
        engine.sendTypingIndicator(chat, typing = false)
        // Multiple rapid true calls should NOT flood the relay via dispatchEnvelope
        engine.sendTypingIndicator(chat, typing = true)
        engine.sendTypingIndicator(chat, typing = true)
        engine.sendTypingIndicator(chat, typing = true)

        val afterCount = db.usageMetricDao().getMetric(today)?.relayRequests ?: 0L
        assertTrue("Typing must not flood relay requests (delta=${afterCount - beforeCount})", (afterCount - beforeCount) <= 2L)
    }
}
