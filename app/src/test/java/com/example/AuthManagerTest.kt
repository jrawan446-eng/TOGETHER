package com.example

import android.app.Activity
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.CryptoManager
import com.example.core.KeystoreCryptoManager
import com.example.data.AuthRepository
import com.example.data.TogetherAuthMode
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
        authRepo = AuthRepository(context, db.accountDao(), db.settingsDao())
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
    fun `registerAccount login and session persistence work without Google Sign-In or OTP`() = runBlocking {
        val regResult = authRepo.registerAccount(
            displayName = "Ali Khan",
            username = "@Ali_Dev",
            countryCode = "+92",
            phoneNumber = "3001234567",
            password = "password123",
            bio = "Testing Phone A",
            photoUri = null,
            authMode = TogetherAuthMode.TESTING
        )
        assertTrue(regResult.isSuccess)
        val account = regResult.getOrThrow()
        assertEquals("ali_dev", account.username)
        assertEquals("+923001234567", account.e164Phone)

        // Session restores cleanly
        assertEquals(account.uid, authRepo.restoreActiveSessionUid())

        // Logout clears session, login with username or phone restores it
        authRepo.logout(account.uid)
        assertNull(authRepo.restoreActiveSessionUid())

        val loginByUser = authRepo.loginWithUsernameOrPhone(
            identifier = "ali_dev",
            countryCode = "+92",
            password = "password123",
            usePhoneMode = false,
            authMode = TogetherAuthMode.TESTING
        )
        assertTrue(loginByUser.isSuccess)
        assertEquals(account.uid, authRepo.restoreActiveSessionUid())

        val wrongPw = authRepo.loginWithUsernameOrPhone(
            identifier = "3001234567",
            countryCode = "+92",
            password = "wrong_password",
            usePhoneMode = true,
            authMode = TogetherAuthMode.TESTING
        )
        assertTrue(wrongPw.isFailure)
    }

    @Test
    fun `PeerIdentityCard QR URI round-trip preserves identity and LAN coordinates`() {
        val card = PeerIdentityCard(
            uid = "tg_1234567890abcdef",
            username = "sara_99",
            displayName = "Sara Ahmed",
            phoneHash = "abc123",
            phoneMasked = "+92****67",
            ecdhPublicKey = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtest",
            lanIp = "192.168.1.42",
            lanPort = 45678
        )
        val parsed = PeerIdentityCard.fromQrString(card.toQrUri())
        assertNotNull(parsed)
        assertEquals(card.uid, parsed?.uid)
        assertEquals(card.username, parsed?.username)
        assertEquals(card.displayName, parsed?.displayName)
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

    @Test
    fun `registerAccount succeeds without Firebase API key errors even if PRODUCTION mode is passed`() = runBlocking {
        val result = authRepo.registerAccount(
            displayName = "Jahangir Ahmed",
            username = "@jangi",
            countryCode = "+92",
            phoneNumber = "3404141454",
            password = "password123",
            bio = "Experiencing Together",
            photoUri = null,
            authMode = TogetherAuthMode.PRODUCTION
        )
        assertTrue(result.isSuccess)
        assertEquals("jangi", result.getOrThrow().username)
    }
}
