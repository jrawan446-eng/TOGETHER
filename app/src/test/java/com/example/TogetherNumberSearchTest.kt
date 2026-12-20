package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.NumberPriceRange
import com.example.core.NumberSortOption
import com.example.core.NumberTierFilter
import com.example.core.TogetherNumberCategory
import com.example.core.TogetherNumberEngine
import com.example.data.AuthRepository
import com.example.data.GoogleAuthIdentity
import com.example.data.NumberAvailabilityResult
import com.example.data.TogetherNumberRepository
import com.example.data.local.TogetherDatabase
import com.example.ui.screens.TogetherNumberMarketplaceScreen
import com.example.ui.theme.TogetherTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TogetherNumberSearchTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: TogetherDatabase
    private lateinit var numberRepo: TogetherNumberRepository
    private lateinit var authRepo: AuthRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TogetherDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        numberRepo = TogetherNumberRepository(db.accountDao(), db.numberMarketplaceDao())
        authRepo = AuthRepository(
            context = context,
            accountDao = db.accountDao(),
            settingsDao = db.settingsDao(),
            securityDao = db.securityDao(),
            marketplaceDao = db.numberMarketplaceDao()
        )
        runBlocking { numberRepo.ensureSeededCatalog() }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun seedCatalogContainsVerifiedFreeNormalAndAllPremiumTiers() {
        val normals = TogetherNumberEngine.generateSeedNormalCatalog()
        assertTrue(normals.isNotEmpty())
        assertTrue(normals.all { it.category == TogetherNumberCategory.FREE && it.defaultPriceUsd == 0.0 })
        assertTrue(normals.any { it.number == "1234567890" })

        val premiums = TogetherNumberEngine.generateSeedMarketplaceCatalog()
        val categories = premiums.map { it.category }.toSet()
        assertTrue(TogetherNumberCategory.SILVER in categories)
        assertTrue(TogetherNumberCategory.GOLD in categories)
        assertTrue(TogetherNumberCategory.PLATINUM in categories)
        assertTrue(TogetherNumberCategory.DIAMOND in categories)
        assertTrue(TogetherNumberCategory.SUPER_DIAMOND in categories)
        assertTrue(TogetherNumberCategory.DIAMOND_PRO_MAX in categories)
    }

    @Test
    fun roomSearchSupportsPartialMatchFiltersAndSorting() = runBlocking {
        // Middle substring match ("456") finds both Free and Paid Premium rows
        val middleMatches = numberRepo.searchNumbers(rawQuery = "456", tierFilter = NumberTierFilter.ALL).first()
        assertTrue(middleMatches.any { it.number == "1234567890" })
        assertTrue(middleMatches.any { it.number == "1123456789" })

        // Free-only filter returns only FREE numbers at $0.00
        val freeOnly = numberRepo.searchNumbers(
            rawQuery = "",
            tierFilter = NumberTierFilter.FREE,
            onlyAvailable = true,
            priceRange = NumberPriceRange.FREE_ONLY
        ).first()
        assertTrue(freeOnly.isNotEmpty())
        assertTrue(freeOnly.all { it.category == "FREE" && it.priceUsd == 0.0 && it.status == "AVAILABLE" })

        // Paid price-range filter UNDER_20 returns Silver & Gold only
        val under20 = numberRepo.searchNumbers(
            rawQuery = "",
            tierFilter = NumberTierFilter.PAID,
            priceRange = NumberPriceRange.UNDER_20,
            sortOption = NumberSortOption.PRICE_ASC
        ).first()
        assertTrue(under20.isNotEmpty())
        assertTrue(under20.all { it.priceUsd in 0.01..19.99 })
        assertTrue(under20.zipWithNext().all { (a, b) -> a.priceUsd <= b.priceUsd })

        // Sort highest price puts DIAMOND PRO MAX (0000000000) first
        val desc = numberRepo.searchNumbers(
            rawQuery = "",
            tierFilter = NumberTierFilter.PAID,
            sortOption = NumberSortOption.PRICE_DESC
        ).first()
        assertEquals("DIAMOND_PRO_MAX", desc.first().category)

        // Sort by pattern puts lowest differenceCount (rarest) first
        val pattern = numberRepo.searchNumbers(
            rawQuery = "",
            tierFilter = NumberTierFilter.PAID,
            sortOption = NumberSortOption.PATTERN
        ).first()
        assertTrue(pattern.zipWithNext().all { (a, b) -> a.differenceCount <= b.differenceCount })
    }

    @Test
    fun atomicClaimAndReservePreventDuplicateOwnership() = runBlocking {
        // Register user A claiming Free Normal number 1234567890
        val userA = authRepo.completeGoogleRegistration(
            googleIdentity = GoogleAuthIdentity("sub_a", "a@gmail.com", "Alice"),
            displayName = "Alice",
            username = "alice_one",
            password = "password123",
            selectedTogetherNumber = "1234567890",
            selectedCategory = TogetherNumberCategory.FREE
        ).getOrThrow()
        assertEquals("1234567890", userA.togetherNumber)

        // Free number must disappear from PK available-only search immediately while remaining available in UK (GB)
        val remainingPkFree = numberRepo.searchNumbers(
            rawQuery = "1234567890",
            tierFilter = NumberTierFilter.FREE,
            onlyAvailable = true
        ).first().filter { it.countryIso == "PK" }
        assertTrue(remainingPkFree.isEmpty())

        val ukStillAvailable = numberRepo.checkLiveAvailability("1234567890", countryIso = "GB")
        assertTrue(ukStillAvailable.available)

        // Register user B attempting to claim the same Free number must fail
        val dupFree = authRepo.completeGoogleRegistration(
            googleIdentity = GoogleAuthIdentity("sub_b", "b@gmail.com", "Bob"),
            displayName = "Bob",
            username = "bob_two",
            password = "password123",
            selectedTogetherNumber = "1234567890",
            selectedCategory = TogetherNumberCategory.FREE
        )
        assertTrue(dupFree.isFailure)

        // User B registers with another available Free number, then reserves a Premium number
        val userB = authRepo.completeGoogleRegistration(
            googleIdentity = GoogleAuthIdentity("sub_b", "b@gmail.com", "Bob"),
            displayName = "Bob",
            username = "bob_two",
            password = "password123",
            selectedTogetherNumber = "1029384756",
            selectedCategory = TogetherNumberCategory.FREE
        ).getOrThrow()

        val firstOrder = numberRepo.submitPremiumPurchaseOrder(userB.uid, "9999999999")
        assertTrue(firstOrder.isSuccess)
        assertEquals("PENDING_VERIFICATION", firstOrder.getOrThrow().status)

        // Second purchase attempt for the same Premium number by User A must fail
        val secondOrder = numberRepo.submitPremiumPurchaseOrder(userA.uid, "9999999999")
        assertTrue(secondOrder.isFailure)

        // Live availability check reports RESERVED
        val check = numberRepo.checkLiveAvailability("9999999999")
        assertFalse(check.available)
        assertEquals("RESERVED", check.status)
    }

    @Test
    fun marketplaceSearchUiFiltersByDigitsAndShowsFreeAndPaidPrices() {
        val listings = runBlocking { db.numberMarketplaceDao().observeAllListings().first() }
        val pricing = runBlocking { db.numberMarketplaceDao().observePricing().first() }
        assertNotNull(listings.firstOrNull { it.number == "1234567890" })

        composeRule.setContent {
            TogetherTheme(darkTheme = true) {
                TogetherNumberMarketplaceScreen(
                    myTogetherNumber = "9876543210",
                    myCategory = "FREE",
                    listings = listings,
                    pricingConfigs = pricing,
                    myOrders = emptyList(),
                    onBack = {},
                    onCheckAvailability = { raw, iso ->
                        NumberAvailabilityResult(
                            number = raw,
                            countryIso = iso,
                            countryDialCode = com.example.core.CountryCodes.findByIso(iso)?.dialCode ?: "+92",
                            valid = true,
                            available = true,
                            category = TogetherNumberCategory.SUPER_DIAMOND,
                            differenceCount = 1,
                            patternLabel = "Super Diamond (All 10 Identical)",
                            priceUsd = 540.00,
                            pricePkr = 150_000L,
                            isFree = false,
                            status = "AVAILABLE",
                            message = "Available"
                        )
                    },
                    onPlaceOrder = {}
                )
            }
        }

        composeRule.onNodeWithTag("marketplace_check_input").performTextInput("9999")
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("marketplace_buy_PK_9999999999"))
        composeRule.onNodeWithTag("marketplace_buy_PK_9999999999").assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        composeRule.onNodeWithTag("marketplace_search_clear").performClick()

        // Switch to Free tier and verify Free Normal number card is displayed
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("marketplace_tier_FREE"))
        composeRule.onNodeWithTag("marketplace_tier_FREE").performClick()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("marketplace_check_input"))
        composeRule.onNodeWithTag("marketplace_check_input").performTextInput("12345")
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("marketplace_buy_PK_1234567890"))
        composeRule.onNodeWithTag("marketplace_buy_PK_1234567890").assertIsDisplayed()
        composeRule.onAllNodesWithText("FREE", substring = false).onFirst().assertIsDisplayed()
    }

    @Test
    fun sameTenDigitsCoexistIndependentlyAcrossCountries() = runBlocking {
        val pkUser = authRepo.completeGoogleRegistration(
            googleIdentity = GoogleAuthIdentity("sub_pk", "pk@gmail.com", "PK User"),
            displayName = "PK User",
            username = "pk_user",
            password = "password123",
            selectedTogetherNumber = "1234567890",
            selectedCategory = TogetherNumberCategory.FREE,
            selectedCountryIso = "PK"
        ).getOrThrow()

        val ukUser = authRepo.completeGoogleRegistration(
            googleIdentity = GoogleAuthIdentity("sub_uk", "uk@gmail.com", "UK User"),
            displayName = "UK User",
            username = "uk_user",
            password = "password123",
            selectedTogetherNumber = "1234567890",
            selectedCategory = TogetherNumberCategory.FREE,
            selectedCountryIso = "GB"
        ).getOrThrow()

        assertEquals("PK_1234567890", pkUser.togetherQualifiedNumber)
        assertEquals("GB_1234567890", ukUser.togetherQualifiedNumber)
        assertFalse(numberRepo.checkLiveAvailability("1234567890", "PK").available)
        assertFalse(numberRepo.checkLiveAvailability("1234567890", "GB").available)
        assertTrue(numberRepo.checkLiveAvailability("1234567890", "US").available)
    }

    @Test
    fun reclassifyExistingCatalogUpgradesWronglyCategorizedNumbersAndPreservesOwnership() = runBlocking {
        // Seed a wrongly categorized row marked SOLD to owner "uid_test"
        db.numberMarketplaceDao().upsert(
            com.example.data.local.NumberMarketplaceEntity(
                qualifiedId = "PK_1112223345",
                number = "1112223345",
                countryIso = "PK",
                countryDialCode = "+92",
                qualifiedDisplay = "PK +92 | 1112223345",
                category = "SILVER",
                differenceCount = 7,
                patternLabel = "Old Wrong Label",
                priceUsd = 3.62,
                pricePkr = 1_000L,
                status = "SOLD",
                ownerUid = "uid_test"
            )
        )
        numberRepo.reclassifyExistingCatalog()
        val updated = db.numberMarketplaceDao().getListingByQualifiedId("PK_1112223345")
        assertNotNull(updated)
        assertEquals("PLATINUM", updated!!.category)
        assertEquals(54.23, updated.priceUsd, 0.001)
        assertEquals(15_000L, updated.pricePkr)
        assertEquals("SOLD", updated.status)
        assertEquals("uid_test", updated.ownerUid)
    }
}
