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
        assertTrue(TogetherNumberCategory.GOLDEN in categories)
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

        // Sort highest price puts Golden first
        val desc = numberRepo.searchNumbers(
            rawQuery = "",
            tierFilter = NumberTierFilter.PAID,
            sortOption = NumberSortOption.PRICE_DESC
        ).first()
        assertEquals("GOLDEN", desc.first().category)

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

        // Free number must disappear from available-only search immediately
        val remainingFree = numberRepo.searchNumbers(
            rawQuery = "1234567890",
            tierFilter = NumberTierFilter.FREE,
            onlyAvailable = true
        ).first()
        assertTrue(remainingFree.isEmpty())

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
                    onCheckAvailability = { raw ->
                        NumberAvailabilityResult(
                            number = raw,
                            valid = true,
                            available = true,
                            category = TogetherNumberCategory.GOLDEN,
                            differenceCount = 0,
                            patternLabel = "Royal Solid",
                            priceUsd = 180.77,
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
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("marketplace_buy_9999999999"))
        composeRule.onNodeWithTag("marketplace_buy_9999999999").assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        composeRule.onNodeWithTag("marketplace_search_clear").performClick()

        // Switch to Free tier and verify Free Normal number card is displayed
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("marketplace_tier_FREE"))
        composeRule.onNodeWithTag("marketplace_tier_FREE").performClick()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("marketplace_check_input"))
        composeRule.onNodeWithTag("marketplace_check_input").performTextInput("12345")
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("marketplace_buy_1234567890"))
        composeRule.onNodeWithTag("marketplace_buy_1234567890").assertIsDisplayed()
        composeRule.onAllNodesWithText("FREE", substring = false).onFirst().assertIsDisplayed()
    }

    @Test
    fun reclassifyExistingCatalogUpgradesWronglyCategorizedNumbersAndPreservesOwnership() = runBlocking {
        // Seed a wrongly categorized row marked SOLD to owner "uid_test"
        db.numberMarketplaceDao().upsert(
            com.example.data.local.NumberMarketplaceEntity(
                number = "1112223345",
                category = "SILVER",
                differenceCount = 7,
                patternLabel = "Old Wrong Label",
                priceUsd = 3.62,
                status = "SOLD",
                ownerUid = "uid_test"
            )
        )
        numberRepo.reclassifyExistingCatalog()
        val updated = db.numberMarketplaceDao().getListing("1112223345")
        assertNotNull(updated)
        assertEquals("PLATINUM", updated!!.category)
        assertEquals(54.23, updated.priceUsd, 0.001)
        assertEquals("SOLD", updated.status)
        assertEquals("uid_test", updated.ownerUid)
    }
}
