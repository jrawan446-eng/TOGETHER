package com.example.data

import android.content.Context
import com.example.R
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
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.Flow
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
 * Unified backend-backed Together Number search, live availability checking, pattern
 * reclassification, and atomic claiming.
 *
 * Uses the provisioned named Firestore database (`R.string.firestore_database_id`) whenever
 * Firebase Auth is active — never parameterless `Firebase.firestore`.
 */
class TogetherNumberRepository(
    private val accountDao: AccountDao,
    private val marketplaceDao: NumberMarketplaceDao,
    private val context: Context? = null
) {
    private fun namedFirestore(): FirebaseFirestore? {
        val ctx = context ?: return null
        val dbId = runCatching { ctx.getString(R.string.firestore_database_id) }.getOrNull().orEmpty()
        if (dbId.isBlank()) return null
        return runCatching { FirebaseFirestore.getInstance(dbId) }.getOrNull()
    }

    /**
     * Seeds default pricing config plus the verified Free & Paid Premium catalog rows,
     * and migrates/reclassifies any existing inventory rows from legacy categories
     * (`NORMAL`/`DIAMOND` or old frequency-only tiers) into the new deterministic
     * `GOLDEN -> PLATINUM -> GOLD -> SILVER -> FREE` pattern hierarchy.
     */
    suspend fun ensureSeededCatalog() {
        // Migrate legacy DIAMOND pricing config into GOLDEN pricing config
        val legacyDiamondPrice = marketplaceDao.getPricing("DIAMOND")
        if (legacyDiamondPrice != null && marketplaceDao.getPricing(TogetherNumberCategory.GOLDEN.name) == null) {
            marketplaceDao.upsertPricing(
                PricingConfigEntity(
                    category = TogetherNumberCategory.GOLDEN.name,
                    priceUsd = legacyDiamondPrice.priceUsd,
                    updatedBy = legacyDiamondPrice.updatedBy
                )
            )
        }

        TogetherNumberCategory.entries
            .filter { it != TogetherNumberCategory.FREE }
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
            priceCache[cat.name] = if (cat == TogetherNumberCategory.FREE) {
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

        // Reclassify existing rows in place while preserving ownership status & ownerUid.
        reclassifyExistingCatalog(priceCache)
    }

    suspend fun reclassifyExistingCatalog(priceCache: Map<String, Double>? = null) {
        val resolvedPrices = priceCache ?: TogetherNumberCategory.entries.associate { cat ->
            cat.name to if (cat == TogetherNumberCategory.FREE) 0.0 else (marketplaceDao.getPricing(cat.name)?.priceUsd ?: cat.defaultPriceUsd)
        }
        val allExisting = marketplaceDao.getAllListingsSnapshot()
        for (row in allExisting) {
            if (!TogetherNumberEngine.isValidTenDigitNumber(row.number)) continue
            val classified = TogetherNumberEngine.classify(row.number, forcePremiumTier = false)
            val expectedPrice = resolvedPrices[classified.category.name] ?: classified.defaultPriceUsd
            val changed = row.category != classified.category.name ||
                row.differenceCount != classified.differenceCount ||
                row.patternLabel != classified.patternLabel ||
                (classified.category == TogetherNumberCategory.FREE && row.priceUsd != 0.0)
            if (changed) {
                marketplaceDao.upsert(
                    row.copy(
                        category = classified.category.name,
                        differenceCount = classified.differenceCount,
                        patternLabel = classified.patternLabel,
                        priceUsd = expectedPrice,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
        }

        // Also migrate any local account's stored category label cleanly (without changing number or owner)
        val accounts = accountDao.getAllAccounts()
        for (acc in accounts) {
            if (!TogetherNumberEngine.isValidTenDigitNumber(acc.togetherNumber)) continue
            val classified = TogetherNumberEngine.classify(acc.togetherNumber, forcePremiumTier = false)
            val mappedOld = TogetherNumberCategory.fromNameOrNormal(acc.togetherNumberCategory)
            if (acc.togetherNumberCategory != mappedOld.name || acc.togetherNumberCategory != classified.category.name) {
                accountDao.upsert(
                    acc.copy(
                        togetherNumberCategory = classified.category.name,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
        }
    }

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
            val cat = TogetherNumberCategory.fromNameOrNormal(item.category)
            val resolvedPrice = if (cat == TogetherNumberCategory.FREE) {
                0.0
            } else {
                pricingMap[cat.name]?.priceUsd ?: item.priceUsd
            }
            val effectiveStatus = if (item.number in takenNumbers && item.status == "AVAILABLE") {
                "SOLD"
            } else {
                item.status
            }
            item.copy(category = cat.name, priceUsd = resolvedPrice, status = effectiveStatus)
        }.filter { item ->
            val isFree = item.category == TogetherNumberCategory.FREE.name
            val matchesTier = when (tierFilter) {
                NumberTierFilter.ALL -> true
                NumberTierFilter.FREE -> isFree
                NumberTierFilter.PAID -> !isFree
            }
            val targetCat = if (categoryFilter.equals("ALL", ignoreCase = true)) {
                "ALL"
            } else {
                TogetherNumberCategory.fromNameOrNormal(categoryFilter).name
            }
            val matchesCategory = targetCat == "ALL" || item.category.equals(targetCat, ignoreCase = true)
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

    suspend fun checkLiveAvailability(raw: String): NumberAvailabilityResult {
        val digits = TogetherNumberEngine.normalizeDigits(raw)
        if (!TogetherNumberEngine.isValidTenDigitNumber(digits)) {
            return NumberAvailabilityResult(
                number = digits,
                valid = false,
                available = false,
                category = TogetherNumberCategory.FREE,
                differenceCount = -1,
                patternLabel = "Invalid format",
                priceUsd = 0.0,
                isFree = true,
                status = "INVALID",
                message = "Enter a valid 10-digit number (cannot start with 0)."
            )
        }

        val classification = TogetherNumberEngine.classify(digits, forcePremiumTier = false)
        val configuredPrice = if (classification.category == TogetherNumberCategory.FREE) {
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
                isFree = classification.category == TogetherNumberCategory.FREE,
                status = "OWNED",
                message = "Unavailable — already owned by @${localOwner.username} (${classification.category.displayName} • ${TogetherNumberEngine.formatUsdOrFree(configuredPrice, classification.category)})."
            )
        }

        // 2. Check remote named Firestore DB when Firebase Auth session is active
        val remoteCheck = runCatching {
            if (Firebase.auth.currentUser == null) return@runCatching null
            val fs = namedFirestore() ?: return@runCatching null
            val assignedSnap = fs.collection("together_numbers").document(digits).get().await()
            if (assignedSnap.exists()) {
                val remoteOwner = assignedSnap.getString("ownerUid").orEmpty()
                val remoteCat = classification.category
                marketplaceDao.syncRemoteStatus(digits, "SOLD", remoteOwner, configuredPrice)
                return@runCatching NumberAvailabilityResult(
                    number = digits,
                    valid = true,
                    available = false,
                    category = remoteCat,
                    differenceCount = classification.differenceCount,
                    patternLabel = classification.patternLabel,
                    priceUsd = configuredPrice,
                    isFree = remoteCat == TogetherNumberCategory.FREE,
                    status = "SOLD",
                    message = "Unavailable — already assigned on TOGETHER (${remoteCat.displayName})."
                )
            }
            val marketSnap = fs.collection("number_marketplace").document(digits).get().await()
            if (marketSnap.exists()) {
                val remoteStatus = marketSnap.getString("status") ?: "AVAILABLE"
                val remoteCat = classification.category
                val remotePrice = if (remoteCat == TogetherNumberCategory.FREE) {
                    0.0
                } else {
                    marketSnap.getDouble("priceUsd") ?: configuredPrice
                }
                val remoteOwner = marketSnap.getString("ownerUid").orEmpty()
                val updated = NumberMarketplaceEntity(
                    number = digits,
                    category = remoteCat.name,
                    differenceCount = classification.differenceCount,
                    patternLabel = classification.patternLabel,
                    priceUsd = remotePrice,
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
                    isFree = remoteCat == TogetherNumberCategory.FREE,
                    status = remoteStatus,
                    message = if (remoteStatus == "AVAILABLE") {
                        "Available: ${remoteCat.displayName} • $priceLabel${if (remoteCat == TogetherNumberCategory.FREE) "" else " USD"}"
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
            val cat = classification.category
            val resolvedPrice = if (cat == TogetherNumberCategory.FREE) {
                0.0
            } else {
                marketplaceDao.getPricing(cat.name)?.priceUsd ?: listing.priceUsd
            }
            val priceText = TogetherNumberEngine.formatUsdOrFree(resolvedPrice, cat)
            val isAvail = listing.status == "AVAILABLE"
            val updatedListing = listing.copy(
                category = cat.name,
                differenceCount = classification.differenceCount,
                patternLabel = classification.patternLabel,
                priceUsd = resolvedPrice
            )
            return NumberAvailabilityResult(
                number = digits,
                valid = true,
                available = isAvail,
                category = cat,
                differenceCount = classification.differenceCount,
                patternLabel = classification.patternLabel,
                priceUsd = resolvedPrice,
                isFree = cat == TogetherNumberCategory.FREE,
                status = listing.status,
                message = if (isAvail) {
                    "Available: ${cat.displayName} • $priceText${if (cat == TogetherNumberCategory.FREE) "" else " USD"} (${classification.patternLabel})"
                } else {
                    "Status: ${listing.status} • ${cat.displayName} • $priceText"
                },
                listing = updatedListing
            )
        }

        val isFree = classification.category == TogetherNumberCategory.FREE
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
            message = "Not currently listed in catalog • Classified ${classification.category.displayName} (${classification.patternLabel}) • $priceText${if (isFree) "" else " USD"}"
        )
    }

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

        val check = checkLiveAvailability(clean)
        if (!check.available || check.listing == null) {
            return Result.failure(IllegalStateException(check.message.ifBlank { "This number is no longer available." }))
        }
        val listing = check.listing
        if (TogetherNumberCategory.fromNameOrNormal(listing.category) == TogetherNumberCategory.FREE) {
            return Result.failure(IllegalArgumentException("This is a Free number — use Claim instead of Purchase."))
        }

        val reserved = atomicReserveOrClaim(
            number = clean,
            targetStatus = "RESERVED",
            ownerUid = buyerUid
        ) ?: return Result.failure(IllegalStateException("This number was just reserved or claimed by another user."))

        val cat = TogetherNumberCategory.fromNameOrNormal(reserved.category)
        val resolvedPrice = marketplaceDao.getPricing(cat.name)?.priceUsd ?: reserved.priceUsd
        val order = NumberOrderEntity(
            orderId = "ord_${UUID.randomUUID().toString().replace("-", "").take(12)}",
            number = reserved.number,
            category = cat.name,
            priceUsd = resolvedPrice,
            buyerUid = buyerUid,
            buyerUsername = account.username,
            status = "PENDING_VERIFICATION",
            paymentMethod = "GOOGLE_PLAY_BILLING",
            verificationNote = "Order queued. Connect Google Play Billing + backend verification to complete payment & ownership transfer."
        )
        marketplaceDao.upsertOrder(order)
        return Result.success(order)
    }

    suspend fun claimFreeNormalNumber(
        accountUid: String,
        number: String
    ): Result<NumberMarketplaceEntity> {
        val clean = TogetherNumberEngine.normalizeDigits(number)
        val check = checkLiveAvailability(clean)
        if (!check.available || check.listing == null) {
            return Result.failure(IllegalStateException(check.message.ifBlank { "Number is not available." }))
        }
        val cat = TogetherNumberCategory.fromNameOrNormal(check.listing.category)
        if (cat != TogetherNumberCategory.FREE) {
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
                    togetherNumberCategory = TogetherNumberCategory.FREE.name,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            // Release previous FREE catalog listing owned by this account
            if (previousNumber.isNotBlank() && previousNumber != claimed.number) {
                val prev = marketplaceDao.getListing(previousNumber)
                val prevCat = prev?.let { TogetherNumberCategory.fromNameOrNormal(it.category) }
                if (prev != null && prevCat == TogetherNumberCategory.FREE && prev.ownerUid == accountUid) {
                    marketplaceDao.syncRemoteStatus(previousNumber, "AVAILABLE", "", 0.0)
                }
            }
        }
        // Best-effort sync to named Firestore DB when authenticated
        runCatching {
            val fs = namedFirestore()
            val fbUid = Firebase.auth.currentUser?.uid
            if (fs != null && fbUid != null) {
                fs.collection("users").document(fbUid)
                    .update(
                        mapOf(
                            "togetherNumber" to claimed.number,
                            "togetherNumberCategory" to TogetherNumberCategory.FREE.name
                        )
                    )
                    .await()
            }
        }
        return Result.success(claimed)
    }

    suspend fun refreshRemoteCatalogStatuses() {
        runCatching {
            if (Firebase.auth.currentUser == null) return
            val fs = namedFirestore() ?: return
            val snap = fs.collection("number_marketplace")
                .limit(100)
                .get()
                .await()
            val updates = snap.documents.mapNotNull { doc ->
                val num = doc.id
                if (!TogetherNumberEngine.isValidTenDigitNumber(num)) return@mapNotNull null
                val classified = TogetherNumberEngine.classify(num, forcePremiumTier = false)
                val status = doc.getString("status") ?: "AVAILABLE"
                val price = if (classified.category == TogetherNumberCategory.FREE) {
                    0.0
                } else {
                    doc.getDouble("priceUsd") ?: classified.defaultPriceUsd
                }
                val ownerUid = doc.getString("ownerUid").orEmpty()
                NumberMarketplaceEntity(
                    number = num,
                    category = classified.category.name,
                    differenceCount = classified.differenceCount,
                    patternLabel = classified.patternLabel,
                    priceUsd = price,
                    status = status,
                    ownerUid = ownerUid
                )
            }
            updates.forEach { marketplaceDao.upsert(it) }
        }
    }
}
