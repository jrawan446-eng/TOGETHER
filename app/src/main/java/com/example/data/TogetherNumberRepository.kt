package com.example.data

import com.example.core.NumberPriceRange
import com.example.core.NumberSortOption
import com.example.core.NumberTierFilter
import com.example.core.TogetherNumberCategory
import com.example.core.TogetherNumberEngine
import com.example.data.local.AccountDao
import com.example.data.local.NumberMarketplaceDao
import com.example.data.local.NumberMarketplaceEntity
import com.example.data.local.NumberOrderEntity
import com.example.data.local.PricingConfigEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Structured live availability result returned when checking an exact 10-digit Together Number.
 */
data class NumberAvailabilityResult(
    val number: String,
    val valid: Boolean,
    val available: Boolean,
    val category: TogetherNumberCategory,
    val differenceCount: Int,
    val patternLabel: String,
    val priceUsd: Double,
    val isFree: Boolean,
    val status: String, // AVAILABLE, RESERVED, SOLD, OWNED, UNLISTED, INVALID
    val message: String,
    val listing: NumberMarketplaceEntity? = null
)

/**
 * Unified backend-backed Together Number search, live availability checking, and atomic claiming.
 *
 * Queries the indexed Room `number_marketplace` table, cross-checks `local_accounts`, and syncs
 * with Firebase Firestore (`together_numbers` / `number_marketplace`) whenever signed in.
 */
class TogetherNumberRepository(
    private val accountDao: AccountDao,
    private val marketplaceDao: NumberMarketplaceDao
) {
    /**
     * Seeds default pricing config plus the verified Free Normal and Paid Premium catalog rows
     * using IGNORE conflict strategy so claimed/reserved/sold statuses are never overwritten.
     */
    suspend fun ensureSeededCatalog() {
        TogetherNumberCategory.entries
            .filter { it != TogetherNumberCategory.NORMAL }
            .forEach { cat ->
                if (marketplaceDao.getPricing(cat.name) == null) {
                    marketplaceDao.upsertPricing(
                        PricingConfigEntity(
                            category = cat.name,
                            priceUsd = cat.defaultPriceUsd,
                            updatedBy = "system"
                        )
                    )
                }
            }
        val priceCache = mutableMapOf<String, Double>()
        TogetherNumberCategory.entries.forEach { cat ->
            priceCache[cat.name] = if (cat == TogetherNumberCategory.NORMAL) {
                0.0
            } else {
                marketplaceDao.getPricing(cat.name)?.priceUsd ?: cat.defaultPriceUsd
            }
        }
        val entities = TogetherNumberEngine.generateAllSeedCatalog().map { c ->
            NumberMarketplaceEntity(
                number = c.number,
                category = c.category.name,
                differenceCount = c.differenceCount,
                patternLabel = c.patternLabel,
                priceUsd = priceCache[c.category.name] ?: c.defaultPriceUsd,
                status = "AVAILABLE"
            )
        }
        marketplaceDao.insertAllIgnore(entities)
    }

    /**
     * Streams matching Together Numbers using indexed SQL filtering, substring matching anywhere
     * inside the 10 digits, price range bounds, and sorting.
     */
    fun searchNumbers(
        rawQuery: String,
        tierFilter: NumberTierFilter = NumberTierFilter.ALL,
        category: String = "ALL",
        onlyAvailable: Boolean = false,
        priceRange: NumberPriceRange = NumberPriceRange.ANY,
        sortOption: NumberSortOption = NumberSortOption.PRICE_ASC
    ): Flow<List<NumberMarketplaceEntity>> {
        val cleanQuery = TogetherNumberEngine.normalizeDigits(rawQuery).take(10)
        return marketplaceDao.searchMarketplace(
            query = cleanQuery,
            tierFilter = tierFilter.name,
            category = category.uppercase(),
            onlyAvailable = onlyAvailable,
            minPriceUsd = priceRange.minUsd,
            maxPriceUsd = priceRange.maxUsd,
            sortBy = sortOption.dbKey
        )
    }

    /**
     * Filters and sorts an already-observed list of listings using the exact same rules
     * as [searchNumbers], also cross-checking [takenNumbers] so numbers assigned to any account
     * are immediately marked unavailable / excluded from available-only views.
     */
    fun filterAndSortListings(
        listings: List<NumberMarketplaceEntity>,
        takenNumbers: Set<String>,
        rawQuery: String,
        tierFilter: NumberTierFilter,
        categoryFilter: String,
        onlyAvailable: Boolean,
        priceRange: NumberPriceRange,
        sortOption: NumberSortOption,
        pricingMap: Map<String, PricingConfigEntity>
    ): List<NumberMarketplaceEntity> {
        val cleanQuery = TogetherNumberEngine.normalizeDigits(rawQuery).take(10)
        val filtered = listings.map { item ->
            val resolvedPrice = if (item.category == TogetherNumberCategory.NORMAL.name) {
                0.0
            } else {
                pricingMap[item.category]?.priceUsd ?: item.priceUsd
            }
            val effectiveStatus = if (item.number in takenNumbers && item.status == "AVAILABLE") {
                "SOLD"
            } else {
                item.status
            }
            item.copy(priceUsd = resolvedPrice, status = effectiveStatus)
        }.filter { item ->
            val isNormal = item.category.equals(TogetherNumberCategory.NORMAL.name, ignoreCase = true)
            val matchesTier = when (tierFilter) {
                NumberTierFilter.ALL -> true
                NumberTierFilter.FREE -> isNormal
                NumberTierFilter.PAID -> !isNormal
            }
            val matchesCategory = categoryFilter.equals("ALL", ignoreCase = true) ||
                item.category.equals(categoryFilter, ignoreCase = true)
            val matchesAvailability = !onlyAvailable || item.status == "AVAILABLE"
            val matchesQuery = cleanQuery.isEmpty() || item.number.contains(cleanQuery)
            val matchesPrice = item.priceUsd >= priceRange.minUsd && item.priceUsd <= priceRange.maxUsd
            matchesTier && matchesCategory && matchesAvailability && matchesQuery && matchesPrice
        }

        return when (sortOption) {
            NumberSortOption.PRICE_ASC -> filtered.sortedWith(compareBy<NumberMarketplaceEntity> { it.priceUsd }.thenBy { it.number })
            NumberSortOption.PRICE_DESC -> filtered.sortedWith(compareByDescending<NumberMarketplaceEntity> { it.priceUsd }.thenBy { it.number })
            NumberSortOption.PATTERN -> filtered.sortedWith(compareBy<NumberMarketplaceEntity> { it.differenceCount }.thenBy { it.number })
        }
    }

    /**
     * Checks live availability of an exact 10-digit Together Number against local accounts,
     * Room catalog, and Firestore (`together_numbers` + `number_marketplace`) when signed in.
     * Any remote status change is synced back into Room so search results update immediately.
     */
    suspend fun checkLiveAvailability(raw: String): NumberAvailabilityResult {
        val digits = TogetherNumberEngine.normalizeDigits(raw)
        if (!TogetherNumberEngine.isValidTenDigitNumber(digits)) {
            return NumberAvailabilityResult(
                number = digits,
                valid = false,
                available = false,
                category = TogetherNumberCategory.NORMAL,
                differenceCount = -1,
                patternLabel = "Invalid format",
                priceUsd = 0.0,
                isFree = true,
                status = "INVALID",
                message = "Enter a valid 10-digit number (cannot start with 0)."
            )
        }

        val classification = TogetherNumberEngine.classify(digits, forcePremiumTier = false)
        val configuredPrice = if (classification.category == TogetherNumberCategory.NORMAL) {
            0.0
        } else {
            marketplaceDao.getPricing(classification.category.name)?.priceUsd
                ?: classification.defaultPriceUsd
        }

        // 1. Check local account ownership
        val localOwner = accountDao.getByTogetherNumber(digits)
        if (localOwner != null) {
            marketplaceDao.syncRemoteStatus(digits, "SOLD", localOwner.uid, configuredPrice)
            return NumberAvailabilityResult(
                number = digits,
                valid = true,
                available = false,
                category = classification.category,
                differenceCount = classification.differenceCount,
                patternLabel = classification.patternLabel,
                priceUsd = configuredPrice,
                isFree = classification.category == TogetherNumberCategory.NORMAL,
                status = "OWNED",
                message = "Unavailable — already owned by @${localOwner.username} (${classification.category.displayName} • ${TogetherNumberEngine.formatUsdOrFree(configuredPrice, classification.category)})."
            )
        }

        // 2. Check remote Firestore when Firebase Auth session is active
        val remoteCheck = runCatching {
            if (Firebase.auth.currentUser == null) return@runCatching null
            val fs = Firebase.firestore
            val assignedSnap = fs.collection("together_numbers").document(digits).get().await()
            if (assignedSnap.exists()) {
                val remoteOwner = assignedSnap.getString("ownerUid").orEmpty()
                val remoteCat = TogetherNumberCategory.fromNameOrNormal(assignedSnap.getString("category"))
                marketplaceDao.syncRemoteStatus(digits, "SOLD", remoteOwner, configuredPrice)
                return@runCatching NumberAvailabilityResult(
                    number = digits,
                    valid = true,
                    available = false,
                    category = remoteCat,
                    differenceCount = classification.differenceCount,
                    patternLabel = classification.patternLabel,
                    priceUsd = configuredPrice,
                    isFree = remoteCat == TogetherNumberCategory.NORMAL,
                    status = "SOLD",
                    message = "Unavailable — already assigned on TOGETHER (${remoteCat.displayName})."
                )
            }
            val marketSnap = fs.collection("number_marketplace").document(digits).get().await()
            if (marketSnap.exists()) {
                val remoteStatus = marketSnap.getString("status") ?: "AVAILABLE"
                val remoteCat = TogetherNumberCategory.fromNameOrNormal(marketSnap.getString("category"))
                val remotePrice = marketSnap.getDouble("priceUsd") ?: configuredPrice
                val remoteOwner = marketSnap.getString("ownerUid").orEmpty()
                val updated = NumberMarketplaceEntity(
                    number = digits,
                    category = remoteCat.name,
                    differenceCount = classification.differenceCount,
                    patternLabel = marketSnap.getString("patternLabel") ?: classification.patternLabel,
                    priceUsd = if (remoteCat == TogetherNumberCategory.NORMAL) 0.0 else remotePrice,
                    status = remoteStatus,
                    ownerUid = remoteOwner
                )
                marketplaceDao.upsert(updated)
                val priceLabel = TogetherNumberEngine.formatUsdOrFree(updated.priceUsd, remoteCat)
                return@runCatching NumberAvailabilityResult(
                    number = digits,
                    valid = true,
                    available = remoteStatus == "AVAILABLE",
                    category = remoteCat,
                    differenceCount = updated.differenceCount,
                    patternLabel = updated.patternLabel,
                    priceUsd = updated.priceUsd,
                    isFree = remoteCat == TogetherNumberCategory.NORMAL,
                    status = remoteStatus,
                    message = if (remoteStatus == "AVAILABLE") {
                        "Available: ${remoteCat.displayName} • $priceLabel${if (remoteCat == TogetherNumberCategory.NORMAL) "" else " USD"}"
                    } else {
                        "Unavailable ($remoteStatus): ${remoteCat.displayName} • $priceLabel"
                    },
                    listing = updated
                )
            }
            null
        }.getOrNull()

        if (remoteCheck != null) return remoteCheck

        // 3. Check local Room catalog
        val listing = marketplaceDao.getListing(digits)
        if (listing != null) {
            val cat = TogetherNumberCategory.fromNameOrNormal(listing.category)
            val resolvedPrice = if (cat == TogetherNumberCategory.NORMAL) {
                0.0
            } else {
                marketplaceDao.getPricing(cat.name)?.priceUsd ?: listing.priceUsd
            }
            val priceText = TogetherNumberEngine.formatUsdOrFree(resolvedPrice, cat)
            val isAvail = listing.status == "AVAILABLE"
            return NumberAvailabilityResult(
                number = digits,
                valid = true,
                available = isAvail,
                category = cat,
                differenceCount = listing.differenceCount,
                patternLabel = listing.patternLabel,
                priceUsd = resolvedPrice,
                isFree = cat == TogetherNumberCategory.NORMAL,
                status = listing.status,
                message = if (isAvail) {
                    "Available: ${cat.displayName} • $priceText${if (cat == TogetherNumberCategory.NORMAL) "" else " USD"} (${listing.patternLabel})"
                } else {
                    "Status: ${listing.status} • ${cat.displayName} • $priceText"
                },
                listing = listing.copy(priceUsd = resolvedPrice)
            )
        }

        // Not in catalog — do NOT pretend it is listed inventory; report exact classification accurately.
        val isFree = classification.category == TogetherNumberCategory.NORMAL
        val priceText = TogetherNumberEngine.formatUsdOrFree(configuredPrice, classification.category)
        return NumberAvailabilityResult(
            number = digits,
            valid = true,
            available = false,
            category = classification.category,
            differenceCount = classification.differenceCount,
            patternLabel = classification.patternLabel,
            priceUsd = configuredPrice,
            isFree = isFree,
            status = "UNLISTED",
            message = "Not currently listed in catalog • Classified ${classification.category.displayName} (Diff ${classification.differenceCount}) • $priceText${if (isFree) "" else " USD"}"
        )
    }

    /**
     * Atomically reserves a Free Normal or Paid Premium listing before completing claim/order.
     * Returns `null` if the number is already owned, reserved, sold, or not available.
     */
    suspend fun atomicReserveOrClaim(
        number: String,
        targetStatus: String,
        ownerUid: String
    ): NumberMarketplaceEntity? {
        val clean = TogetherNumberEngine.normalizeDigits(number)
        if (!TogetherNumberEngine.isValidTenDigitNumber(clean)) return null
        if (accountDao.getByTogetherNumber(clean) != null) return null
        val existing = marketplaceDao.getListing(clean) ?: return null
        if (existing.status != "AVAILABLE") return null
        val rowsUpdated = marketplaceDao.claimIfAvailable(
            number = clean,
            newStatus = targetStatus,
            ownerUid = ownerUid
        )
        return if (rowsUpdated == 1) {
            marketplaceDao.getListing(clean)
        } else {
            null
        }
    }

    /**
     * Creates a PENDING_VERIFICATION purchase order after verifying live availability and
     * atomically marking the listing RESERVED so no second user can purchase the same number.
     */
    suspend fun submitPremiumPurchaseOrder(
        buyerUid: String,
        number: String
    ): Result<NumberOrderEntity> {
        val clean = TogetherNumberEngine.normalizeDigits(number)
        if (!TogetherNumberEngine.isValidTenDigitNumber(clean)) {
            return Result.failure(IllegalArgumentException("Invalid 10-digit Together Number."))
        }
        val account = accountDao.getAccount(buyerUid)
            ?: return Result.failure(IllegalStateException("Account not found."))

        // Re-check live availability (including Firestore if signed in) before reserving
        val check = checkLiveAvailability(clean)
        if (!check.available || check.listing == null) {
            return Result.failure(IllegalStateException(check.message.ifBlank { "This number is no longer available." }))
        }
        val listing = check.listing
        if (listing.category == TogetherNumberCategory.NORMAL.name) {
            return Result.failure(IllegalArgumentException("This is a Free Normal number — use Claim instead of Purchase."))
        }

        val reserved = atomicReserveOrClaim(
            number = clean,
            targetStatus = "RESERVED",
            ownerUid = buyerUid
        ) ?: return Result.failure(IllegalStateException("This number was just reserved or claimed by another user."))

        val resolvedPrice = marketplaceDao.getPricing(reserved.category)?.priceUsd ?: reserved.priceUsd
        val order = NumberOrderEntity(
            orderId = "ord_${UUID.randomUUID().toString().replace("-", "").take(12)}",
            number = reserved.number,
            category = reserved.category,
            priceUsd = resolvedPrice,
            buyerUid = buyerUid,
            buyerUsername = account.username,
            status = "PENDING_VERIFICATION",
            paymentMethod = "GOOGLE_PLAY_BILLING",
            verificationNote = "Order queued. Connect Google Play Billing + backend verifyPlayPurchaseAndAssignNumber Cloud Function to complete payment & transfer."
        )
        marketplaceDao.upsertOrder(order)
        return Result.success(order)
    }

    /**
     * Claims an available Free Normal number for an already-registered user (atomic status check).
     */
    suspend fun claimFreeNormalNumber(
        accountUid: String,
        number: String
    ): Result<NumberMarketplaceEntity> {
        val clean = TogetherNumberEngine.normalizeDigits(number)
        val check = checkLiveAvailability(clean)
        if (!check.available || check.listing == null) {
            return Result.failure(IllegalStateException(check.message.ifBlank { "Number is not available." }))
        }
        if (check.listing.category != TogetherNumberCategory.NORMAL.name) {
            return Result.failure(IllegalArgumentException("Paid numbers require purchase verification."))
        }
        val claimed = atomicReserveOrClaim(
            number = clean,
            targetStatus = "SOLD",
            ownerUid = accountUid
        ) ?: return Result.failure(IllegalStateException("This free number was just claimed by another user."))

        val account = accountDao.getAccount(accountUid)
        if (account != null) {
            val previousNumber = account.togetherNumber
            accountDao.upsert(
                account.copy(
                    togetherNumber = claimed.number,
                    togetherNumberCategory = TogetherNumberCategory.NORMAL.name,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            // Release previous normal catalog listing if it was a Free Normal number
            if (previousNumber.isNotBlank() && previousNumber != claimed.number) {
                val prev = marketplaceDao.getListing(previousNumber)
                if (prev != null && prev.category == TogetherNumberCategory.NORMAL.name && prev.ownerUid == accountUid) {
                    marketplaceDao.syncRemoteStatus(previousNumber, "AVAILABLE", "", 0.0)
                }
            }
        }
        return Result.success(claimed)
    }

    /**
     * Pulls latest available/sold statuses from Firestore `number_marketplace` when signed in.
     * Safe no-op when offline or before sign-in.
     */
    suspend fun refreshRemoteCatalogStatuses() {
        runCatching {
            if (Firebase.auth.currentUser == null) return
            val snap = Firebase.firestore.collection("number_marketplace")
                .limit(50)
                .get()
                .await()
            val updates = snap.documents.mapNotNull { doc ->
                val num = doc.id
                if (!TogetherNumberEngine.isValidTenDigitNumber(num)) return@mapNotNull null
                val cat = TogetherNumberCategory.fromNameOrNormal(doc.getString("category"))
                val status = doc.getString("status") ?: "AVAILABLE"
                val price = if (cat == TogetherNumberCategory.NORMAL) 0.0 else (doc.getDouble("priceUsd") ?: cat.defaultPriceUsd)
                val diff = (doc.getLong("differenceCount")?.toInt())
                    ?: TogetherNumberEngine.computeDifferenceCount(num)
                val pattern = doc.getString("patternLabel")
                    ?: TogetherNumberEngine.classify(num, forcePremiumTier = cat != TogetherNumberCategory.NORMAL).patternLabel
                val ownerUid = doc.getString("ownerUid").orEmpty()
                NumberMarketplaceEntity(
                    number = num,
                    category = cat.name,
                    differenceCount = diff,
                    patternLabel = pattern,
                    priceUsd = price,
                    status = status,
                    ownerUid = ownerUid
                )
            }
            updates.forEach { marketplaceDao.upsert(it) }
        }
    }
}
