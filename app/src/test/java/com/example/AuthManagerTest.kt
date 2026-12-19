package com.example

import android.app.Activity
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.CryptoManager
import com.example.core.KeystoreCryptoManager
import com.example.core.TogetherNumberCategory
import com.example.data.AuthRepository
import com.example.data.GoogleAuthIdentity
import com.example.data.LoginOutcome
import com.example.data.findActivity
import com.example.data.local.TogetherDatabase
import com.example.data.normalizeUsernameInput
import com.example.p2p.PeerIdentityCard
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthManagerTest {

    private lateinit var db: TogetherDatabase
    private lateinit var authRepo: AuthRepository
    private lateinit var context: android.content.Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TogetherDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        authRepo = AuthRepository(
            context = context,
            accountDao = db.accountDao(),
            settingsDao = db.settingsDao(),
            securityDao = db.securityDao(),
            marketplaceDao = db.numberMarketplaceDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `PBKDF2 password hashing verifies correct password and rejects wrong password`() {
        val salt = KeystoreCryptoManager.generateSaltBase64()
        val hash = KeystoreCryptoManager.hashPassword("SecretPass#1", salt)
        assertTrue(KeystoreCryptoManager.verifyPassword("SecretPass#1", salt, hash))
        assertFalse(KeystoreCryptoManager.verifyPassword("WrongPass", salt, hash))
    }

    @Test
    fun `ECDH key agreement produces identical shared AES key on two phones`() {
        val alice = KeystoreCryptoManager.generateEcdhKeyPair()
        val bob = KeystoreCryptoManager.generateEcdhKeyPair()

        val aliceShared = KeystoreCryptoManager.deriveSharedSecretHex(alice.privateKeyBase64, bob.publicKeyBase64)
        val bobShared = KeystoreCryptoManager.deriveSharedSecretHex(bob.privateKeyBase64, alice.publicKeyBase64)

        assertNotNull(aliceShared)
        assertEquals(aliceShared, bobShared)

        val encrypted = CryptoManager.encryptMessage("Hello P2P", "chat_1", "fp1", aliceShared!!)
        assertTrue(encrypted.startsWith("E2EE:"))
        assertEquals("Hello P2P", CryptoManager.decryptMessage(encrypted, "chat_1", "fp1", bobShared!!))
    }

    @Test
    fun `google registration login and session persistence work without mobile numbers`() = runBlocking {
        val google = GoogleAuthIdentity(
            googleSub = "google_ali_01",
            email = "ali.dev@gmail.com",
            displayName = "Ali Khan",
            firebaseUid = "uid_ali_01"
        )
        val regResult = authRepo.completeGoogleRegistration(
            googleIdentity = google,
            displayName = "Ali Khan",
            username = "@Ali_Dev",
            password = "password123",
            selectedTogetherNumber = "9300123456",
            selectedCategory = TogetherNumberCategory.NORMAL,
            bio = "Testing Phone A"
        )
        assertTrue(regResult.isSuccess)
        val account = regResult.getOrThrow()
        assertEquals("ali_dev", account.username)
        assertEquals("9300123456", account.togetherNumber)
        assertEquals("", account.e164Phone)

        // Session restores cleanly
        assertEquals(account.uid, authRepo.restoreActiveSessionUid())

        // Logout clears session
        authRepo.logout(account.uid)
        assertNull(authRepo.restoreActiveSessionUid())

        // Username & Together Number logins restore the exact same session
        val loginByUser = authRepo.authenticateWithUsername("ali_dev", "password123")
        assertTrue(loginByUser is LoginOutcome.Success)
        assertEquals(account.uid, authRepo.restoreActiveSessionUid())

        val wrongPw = authRepo.authenticateWithTogetherNumber("9300123456", "wrong_password")
        assertTrue(wrongPw is LoginOutcome.Failure)
    }

    @Test
    fun `PeerIdentityCard QR URI round-trip preserves Together Number identity and LAN coordinates`() {
        val card = PeerIdentityCard(
            uid = "tg_1234567890abcdef",
            username = "sara_99",
            displayName = "Sara Ahmed",
            phoneHash = "",
            phoneMasked = "9123456789",
            ecdhPublicKey = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtest",
            lanIp = "192.168.1.42",
            lanPort = 45678,
            togetherNumber = "9123456789",
            togetherNumberCategory = "NORMAL"
        )
        val parsed = PeerIdentityCard.fromQrString(card.toQrUri())
        assertNotNull(parsed)
        assertEquals(card.uid, parsed?.uid)
        assertEquals(card.username, parsed?.username)
        assertEquals(card.displayName, parsed?.displayName)
        assertEquals(card.togetherNumber, parsed?.togetherNumber)
        assertEquals(card.ecdhPublicKey, parsed?.ecdhPublicKey)
        assertEquals("192.168.1.42", parsed?.lanIp)
        assertEquals(45678, parsed?.lanPort)
    }

    @Test
    fun `normalizeUsernameInput and findActivity behave as expected`() {
        assertEquals("username1", normalizeUsernameInput(" @User Name 1! "))
        assertEquals("user_name_1", normalizeUsernameInput("@User_Name_1"))

        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val wrapped = ContextWrapper(ContextWrapper(activity))
        assertEquals(activity, wrapped.findActivity())
        assertNull(context.findActivity())
    }
}
