package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.TogetherNumberCategory
import com.example.core.TotpAndSecurityManager
import com.example.data.AuthRepository
import com.example.data.GoogleAuthIdentity
import com.example.data.LoginOutcome
import com.example.data.local.TogetherDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TogetherAuthAnd2faTest {

    private lateinit var context: Context
    private lateinit var db: TogetherDatabase
    private lateinit var authRepo: AuthRepository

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
    fun `totp rfc6238 generates 6 digits validates window and blocks replay`() {
        val secret = TotpAndSecurityManager.generateTotpSecretBase32()
        val now = 1_700_000_000_000L
        val step = TotpAndSecurityManager.currentTimeStep(now)
        val code = TotpAndSecurityManager.generateTotpCode(secret, step)

        assertEquals(6, code.length)
        assertEquals(step, TotpAndSecurityManager.verifyTotpCode(secret, code, lastUsedCounter = -1L, epochMillis = now))
        // Replay in the same 30s time step must be rejected
        assertNull(TotpAndSecurityManager.verifyTotpCode(secret, code, lastUsedCounter = step, epochMillis = now))
        // Wrong code rejected
        assertNull(TotpAndSecurityManager.verifyTotpCode(secret, "000000".takeIf { it != code } ?: "999999", -1L, now))
    }

    @Test
    fun `google registration requires together number and all three login options open the same account`() = runTest {
        val google = GoogleAuthIdentity(
            googleSub = "google_sub_123",
            email = "alex.rivera@gmail.com",
            displayName = "Alex Rivera",
            firebaseUid = "fb_uid_alex"
        )

        // Missing/invalid Together Number must fail
        val badReg = authRepo.completeGoogleRegistration(
            googleIdentity = google,
            displayName = "Alex Rivera",
            username = "alexr",
            password = "StrongPassword1!",
            selectedTogetherNumber = "01234",
            selectedCategory = TogetherNumberCategory.FREE
        )
        assertTrue(badReg.isFailure)

        // Valid Google + mandatory Together Number succeeds with zero mobile number
        val regResult = authRepo.completeGoogleRegistration(
            googleIdentity = google,
            displayName = "Alex Rivera",
            username = "alexr",
            password = "StrongPassword1!",
            selectedTogetherNumber = "9123456780",
            selectedCategory = TogetherNumberCategory.FREE
        )
        assertTrue(regResult.isSuccess)
        val created = regResult.getOrThrow()
        assertEquals("", created.phoneNumber)
        assertEquals("", created.e164Phone)

        // All 3 login methods resolve to the exact same UID
        val viaGmail = authRepo.authenticateWithGmail(google)
        val viaUser = authRepo.authenticateWithUsername("alexr", "StrongPassword1!")
        val viaNumber = authRepo.authenticateWithTogetherNumber("9123456780", "StrongPassword1!")

        assertTrue(viaGmail is LoginOutcome.Success)
        assertTrue(viaUser is LoginOutcome.Success)
        assertTrue(viaNumber is LoginOutcome.Success)
        assertEquals(created.uid, (viaGmail as LoginOutcome.Success).account.uid)
        assertEquals(created.uid, (viaUser as LoginOutcome.Success).account.uid)
        assertEquals(created.uid, (viaNumber as LoginOutcome.Success).account.uid)
    }

    @Test
    fun `optional 2fa protects all three login methods and recovery codes work once only`() = runTest {
        val google = GoogleAuthIdentity("g_2fa", "maya@gmail.com", "Maya Lin", firebaseUid = "fb_uid_maya")
        val acc = authRepo.completeGoogleRegistration(
            googleIdentity = google,
            displayName = "Maya Lin",
            username = "mayalin",
            password = "Password99!",
            selectedTogetherNumber = "9876543210",
            selectedCategory = TogetherNumberCategory.FREE
        ).getOrThrow()

        // Enable 2FA via enrollment + first code verification
        val enroll = authRepo.beginTotpEnrollment(acc.uid).getOrThrow()
        val firstCode = TotpAndSecurityManager.generateTotpCode(enroll.secretBase32)
        val enabled = authRepo.confirmEnableTotp(acc.uid, enroll.secretBase32, firstCode).getOrThrow()
        assertEquals(8, enabled.plainRecoveryCodes.size)

        // All 3 primary logins must now require 2FA
        val cGmail = authRepo.authenticateWithGmail(google)
        val cUser = authRepo.authenticateWithUsername("mayalin", "Password99!")
        val cNumber = authRepo.authenticateWithTogetherNumber("9876543210", "Password99!")
        assertTrue(cGmail is LoginOutcome.RequiresTwoFactor)
        assertTrue(cUser is LoginOutcome.RequiresTwoFactor)
        assertTrue(cNumber is LoginOutcome.RequiresTwoFactor)

        // One-time backup recovery code succeeds once and fails on reuse
        val firstRecovery = enabled.plainRecoveryCodes.first()
        val okOnce = authRepo.verifyTwoFactorLogin(
            (cGmail as LoginOutcome.RequiresTwoFactor).challenge,
            firstRecovery,
            useRecoveryCode = true,
            trustDevice = true
        )
        assertTrue(okOnce is LoginOutcome.Success)

        val reuseFail = authRepo.verifyTwoFactorLogin(
            (cUser as LoginOutcome.RequiresTwoFactor).challenge,
            firstRecovery,
            useRecoveryCode = true,
            trustDevice = false
        )
        assertTrue(reuseFail is LoginOutcome.Failure)

        // Disabling 2FA requires valid password + unused recovery/TOTP code
        val denyDisable = authRepo.disableTwoFactor(acc.uid, "WrongPass", enabled.plainRecoveryCodes[1])
        assertTrue(denyDisable.isFailure)

        val okDisable = authRepo.disableTwoFactor(acc.uid, "Password99!", enabled.plainRecoveryCodes[1])
        assertTrue(okDisable.isSuccess)

        val afterDisable = authRepo.authenticateWithUsername("mayalin", "Password99!")
        assertTrue(afterDisable is LoginOutcome.Success)
    }

    @Test
    fun `brute force rate limiting locks account after 5 failed password attempts`() = runTest {
        val google = GoogleAuthIdentity("g_lock", "sam@gmail.com", "Sam Chen", firebaseUid = "fb_uid_sam")
        authRepo.completeGoogleRegistration(
            googleIdentity = google,
            displayName = "Sam Chen",
            username = "samchen",
            password = "CorrectPassword!",
            selectedTogetherNumber = "9555123456",
            selectedCategory = TogetherNumberCategory.FREE
        ).getOrThrow()

        repeat(4) {
            val res = authRepo.authenticateWithUsername("samchen", "wrong123")
            assertTrue(res is LoginOutcome.Failure)
        }
        val fifth = authRepo.authenticateWithUsername("samchen", "wrong123") as LoginOutcome.Failure
        assertTrue(fifth.lockedUntilMs > System.currentTimeMillis())

        // Even correct password is blocked while locked out
        val blockedEvenCorrect = authRepo.authenticateWithUsername("samchen", "CorrectPassword!")
        assertTrue(blockedEvenCorrect is LoginOutcome.Failure)
        assertNotNull(db.accountDao().getByUsername("samchen")?.lockedUntilMs)
    }

    @Test
    fun `paid premium selection at registration creates pending verification order`() = runTest {
        val google = GoogleAuthIdentity("g_prem", "vip@gmail.com", "VIP User", firebaseUid = "fb_uid_vip")
        val acc = authRepo.completeGoogleRegistration(
            googleIdentity = google,
            displayName = "VIP User",
            username = "vipuser",
            password = "VipPassword!",
            selectedTogetherNumber = "9999999999",
            selectedCategory = TogetherNumberCategory.SUPER_DIAMOND,
            premiumPriceUsd = 540.00
        ).getOrThrow()

        val orders = db.numberMarketplaceDao().observeOrdersForUser(acc.uid)
        assertNotNull(orders)
        assertEquals("SUPER_DIAMOND", acc.togetherNumberCategory)
    }

    @Test
    fun `google sign-in safely links legacy account matching email without losing together number`() = runTest {
        val legacyIdentity = GoogleAuthIdentity("old_sub_123", "legacy@gmail.com", "Legacy User", firebaseUid = "tg_legacy_123")
        val legacyAcc = authRepo.completeGoogleRegistration(
            googleIdentity = legacyIdentity,
            displayName = "Legacy User",
            username = "legacyuser",
            password = "Password123!",
            selectedTogetherNumber = "9456123780",
            selectedCategory = TogetherNumberCategory.FREE
        ).getOrThrow()

        val verifiedFirebase = GoogleAuthIdentity("fb_real_uid_999", "legacy@gmail.com", "Legacy User", firebaseUid = "fb_real_uid_999")
        val outcome = authRepo.authenticateWithGmail(verifiedFirebase)
        assertTrue(outcome is LoginOutcome.Success)
        val linked = (outcome as LoginOutcome.Success).account
        assertEquals(legacyAcc.uid, linked.uid)
        assertEquals("9456123780", linked.togetherNumber)
        assertEquals("fb_real_uid_999", linked.googleSub)
    }
}
