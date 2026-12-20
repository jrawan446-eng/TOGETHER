package com.example.data

import android.content.Context
import com.example.R
import com.example.core.CountryCodes
import com.example.core.NumberPriceRange
import com.example.core.NumberSortOption
import com.example.core.NumberTierFilter
import com.example.core.TogetherNumberCategory
import com.example.core.TogetherNumberEngine
import com.example.data.local.AccountDao
import com.example.data.local.NumberMarketplaceDao
import com.example.data.local.NumberMarketplaceEntity
import com.example.data.local.NumberOrderEntity
import com.example.data.local.NumberOwnershipHistoryEntity
import com.example.data.local.PricingConfigEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Structured live availability result returned when checking an exact 10-digit Together Number
 * under a specific country prefix (e.g. `PK +92 | 1112223333` vs `UK +44 | 1112223333`).
 */
data class NumberAvailabilityResult(
    val number: String,
    val countryIso: String = "PK",
    val countryDialCode: String = "+92",
    val qualifiedId: String = CountryCodes.buildRegistryKey(countryIso, number),
    val qualifiedDisplay: String = CountryCodes.formatQualified(countryIso, countryDialCode, number),
    val valid: Boolean,
    val available: Boolean,
    val category: TogetherNumberCategory,
    val differenceCount: Int,
    val patternLabel: String,
    val priceUsd: Double,
    val pricePkr: Long = category.defaultPricePkr,
    val isFree: Boolean,
    val status: String, // AVAILABLE, RESERVED, SOLD, OWNED, UNLISTED, INVALID
    val message: String,
    val listing: NumberMarketplaceEntity? = null
)

/**
 * Unified backend-backed Together Number registry supporting:
 *   - International country-qualified identities (`PK_1112223333` vs `GB_1112223333`)
 *   - Complete 7-tier classification (`FREE`, `SILVER`, `GOLD`, `PLATINUM`, `DIAMOND`,
 *     `SUPER_DIAMOND` PKR 150,000, `DIAMOND_PRO_MAX` 0000000000 PKR 500,000)
 *   - Atomic Firestore transactions (`runTransaction`) preventing duplicate claims worldwide
 *   - Permanent ownership history audit records (`number_ownership_history`)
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

    private fun currentFirebaseUid(): String? = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()

    /**
     * Seeds default pricing for all 6 paid tiers plus the Free & Paid catalog for primary
     * international markets (PK, GB, US, SA), and migrates/reclassifies legacy rows in place
     * without losing ownership status or ownerUid.
     */
    suspend fun ensureSeededCatalog(primaryCountryIso: String = "PK") {
        // Migrate legacy GOLDEN pricing into DIAMOND pricing if present
        val legacyGolden = marketplaceDao.getPricing("GOLDEN")
        if (legacyGolden != null && marketplaceDao.getPricing(TogetherNumberCategory.DIAMOND.name) == null) {
            marketplaceDao.upsertPricing(
                PricingConfigEntity(
                    category = TogetherNumberCategory.DIAMOND.name,
                    priceUsd = legacyGolden.priceUsd,
                    pricePkr = TogetherNumberCategory.DIAMOND.defaultPricePkr,
                    updatedBy = legacyGolden.updatedBy
                )
            )
        }

        TogetherNumberCategory.paidTiers.forEach { cat ->
            val existing = marketplaceDao.getPricing(cat.name)
            if (existing == null || existing.pricePkr <= 0L) {
                marketplaceDao.upsertPricing(
                    PricingConfigEntity(
                        category = cat.name,
                        priceUsd = existing?.priceUsd ?: cat.defaultPriceUsd,
                        pricePkr = cat.defaultPricePkr,
                        updatedBy = existing?.updatedBy ?: "system"
                    )
                )
            }
        }

        val priceUsdCache = mutableMapOf<String, Double>()
        val pricePkrCache = mutableMapOf<String, Long>()
        TogetherNumberCategory.entries.forEach { cat ->
            if (cat == TogetherNumberCategory.FREE) {
                priceUsdCache[cat.name] = 0.0
                pricePkrCache[cat.name] = 0L
            } else {
                val cfg = marketplaceDao.getPricing(cat.name)
                priceUsdCache[cat.name] = cfg?.priceUsd ?: cat.defaultPriceUsd
                pricePkrCache[cat.name] = cfg?.pricePkr?.takeIf { it > 0L } ?: cat.defaultPricePkr
            }
        }

        // Seed primary country plus key international markets so PK/UK/US/SA coexist cleanly
        val seedCountries = (listOf(CountryCodes.normalizeIso(primaryCountryIso)) + listOf("PK", "GB", "US", "SA")).distinct()
        seedCountries.forEach { iso ->
            ensureCountryCatalog(iso, priceUsdCache, pricePkrCache)
        }

        reclassifyExistingCatalog(priceUsdCache, pricePkrCache)
    }

    /**
     * Ensures the curated 7-tier Free + Paid catalog exists for the requested country ISO.
     */
    suspend fun ensureCountryCatalog(
        rawCountryIso: String,
        priceUsdCache: Map<String, Double>? = null,
        pricePkrCache: Map<String, Long>? = null
    ) {
        val country = CountryCodes.findByIso(rawCountryIso) ?: CountryCodes.defaultCountry
        val resolvedUsd = priceUsdCache ?: TogetherNumberCategory.entries.associate { cat ->
            cat.name to if (cat == TogetherNumberCategory.FREE) 0.0 else (marketplaceDao.getPricing(cat.name)?.priceUsd ?: cat.defaultPriceUsd)
        }
        val resolvedPkr = pricePkrCache ?: TogetherNumberCategory.entries.associate { cat ->
            cat.name to if (cat == TogetherNumberCategory.FREE) 0L else (marketplaceDao.getPricing(cat.name)?.pricePkr?.takeIf { it > 0L } ?: cat.defaultPricePkr)
        }
        val existingCount = marketplaceDao.getListingsByCountry(country.iso).size
        if (existingCount >= 40) return

        val entities = TogetherNumberEngine.generateAllSeedCatalog().map { c ->
            val qId = CountryCodes.buildRegistryKey(country.iso, c.number)
            NumberMarketplaceEntity(
                qualifiedId = qId,
                number = c.number,
                countryIso = country.iso,
                countryDialCode = country.dialCode,
                qualifiedDisplay = CountryCodes.formatQualified(country.iso, country.dialCode, c.number),
                category = c.category.name,
                differenceCount = c.differenceCount,
                patternLabel = c.patternLabel,
                priceUsd = resolvedUsd[c.category.name] ?: c.defaultPriceUsd,
                pricePkr = resolvedPkr[c.category.name] ?: c.defaultPricePkr,
                status = "AVAILABLE"
            )
        }
        marketplaceDao.insertAllIgnore(entities)
    }

    /**
     * Reclassifies every existing marketplace row & account number into the 7-tier hierarchy
     * while preserving ownership, country prefix, and ownerUid.
     */
    suspend fun reclassifyExistingCatalog(
        priceUsdCache: Map<String, Double>? = null,
        pricePkrCache: Map<String, Long>? = null
    ) {
        val resolvedUsd = priceUsdCache ?: TogetherNumberCategory.entries.associate { cat ->
            cat.name to if (cat == TogetherNumberCategory.FREE) 0.0 else (marketplaceDao.getPricing(cat.name)?.priceUsd ?: cat.defaultPriceUsd)
        }
        val resolvedPkr = pricePkrCache ?: TogetherNumberCategory.entries.associate { cat ->
            cat.name to if (cat == TogetherNumberCategory.FREE) 0L else (marketplaceDao.getPricing(cat.name)?.pricePkr?.takeIf { it > 0L } ?: cat.defaultPricePkr)
        }

        val allExisting = marketplaceDao.getAllListingsSnapshot()
        for (row in allExisting) {
            if (!TogetherNumberEngine.isValidTenDigitNumber(row.number)) continue
            val country = CountryCodes.findByIsoOrDial(row.countryIso, row.countryDialCode)
            val classified = TogetherNumberEngine.classify(row.number, forcePremiumTier = false)
            val expectedUsd = resolvedUsd[classified.category.name] ?: classified.defaultPriceUsd
            val expectedPkr = resolvedPkr[classified.category.name] ?: classified.defaultPricePkr
            val formatted = CountryCodes.formatQualified(country.iso, country.dialCode, row.number)
            val changed = row.category != classified.category.name ||
                row.differenceCount != classified.differenceCount ||
                row.patternLabel != classified.patternLabel ||
                row.qualifiedDisplay != formatted ||
                row.pricePkr <= 0L && expectedPkr > 0L ||
                (classified.category == TogetherNumberCategory.FREE && (row.priceUsd != 0.0 || row.pricePkr != 0L))
            if (changed) {
                marketplaceDao.upsert(
                    row.copy(
                        countryIso = country.iso,
                        countryDialCode = country.dialCode,
                        qualifiedDisplay = formatted,
                        category = classified.category.name,
                        differenceCount = classified.differenceCount,
                        patternLabel = classified.patternLabel,
                        priceUsd = expectedUsd,
                        pricePkr = expectedPkr,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
        }

        // Safely migrate local account category labels and country-qualified keys
        val accounts = accountDao.getAllAccounts()
        for (acc in accounts) {
            if (!TogetherNumberEngine.isValidTenDigitNumber(acc.togetherNumber)) continue
            val country = CountryCodes.findByIsoOrDial(acc.togetherCountryIso, acc.togetherCountryDialCode)
            val classified = TogetherNumberEngine.classify(acc.togetherNumber, forcePremiumTier = false)
            val qualifiedKey = CountryCodes.buildRegistryKey(country.iso, acc.togetherNumber)
            if (acc.togetherNumberCategory != classified.category.name ||
                acc.togetherQualifiedNumber != qualifiedKey ||
                acc.togetherCountryIso != country.iso ||
                acc.togetherCountryDialCode != country.dialCode
            ) {
                accountDao.upsert(
                    acc.copy(
                        togetherNumberCategory = classified.category.name,
                        togetherCountryIso = country.iso,
                        togetherCountryDialCode = country.dialCode,
                        togetherQualifiedNumber = qualifiedKey,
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
        takenQualifiedIds: Set<String>,
        countryIsoFilter: String = "PK",
        rawQuery: String,
        tierFilter: NumberTierFilter,
        categoryFilter: String,
        onlyAvailable: Boolean,
        priceRange: NumberPriceRange,
        sortOption: NumberSortOption,
        pricingMap: Map<String, PricingConfigEntity>
    ): List<NumberMarketplaceEntity> {
        val normIso = CountryCodes.normalizeIso(countryIsoFilter)
        val cleanQuery = TogetherNumberEngine.normalizeDigits(rawQuery).take(10)
        val filtered = listings.map { item ->
            val cat = TogetherNumberCategory.fromNameOrNormal(item.category)
            val resolvedUsd = if (cat == TogetherNumberCategory.FREE) 0.0 else (pricingMap[cat.name]?.priceUsd ?: item.priceUsd)
            val resolvedPkr = if (cat == TogetherNumberCategory.FREE) 0L else (pricingMap[cat.name]?.pricePkr?.takeIf { it > 0L } ?: cat.defaultPricePkr)
            val effectiveStatus = if (item.qualifiedId in takenQualifiedIds && item.status == "AVAILABLE") "SOLD" else item.status
            item.copy(category = cat.name, priceUsd = resolvedUsd, pricePkr = resolvedPkr, status = effectiveStatus)
        }.filter { item ->
            val isFree = item.category == TogetherNumberCategory.FREE.name
            val matchesCountry = CountryCodes.normalizeIso(item.countryIso) == normIso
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
            matchesCountry && matchesTier && matchesCategory && matchesAvailability && matchesQuery && matchesPrice
        }

        return when (sortOption) {
            NumberSortOption.PRICE_ASC -> filtered.sortedWith(compareBy<NumberMarketplaceEntity> { it.pricePkr }.thenBy { it.priceUsd }.thenBy { it.number })
            NumberSortOption.PRICE_DESC -> filtered.sortedWith(compareByDescending<NumberMarketplaceEntity> { it.pricePkr }.thenByDescending { it.priceUsd }.thenBy { it.number })
            NumberSortOption.PATTERN -> filtered.sortedWith(compareBy<NumberMarketplaceEntity> { it.differenceCount }.thenBy { it.number })
        }
    }

    /**
     * Live backend availability check for a 10-digit Together Number under [countryIso].
     * Always classifies using the 7-tier engine (so `0000000000` is strictly DIAMOND PRO MAX
     * and `1111111111`..`9999999999` are strictly SUPER DIAMOND).
     */
    suspend fun checkLiveAvailability(
        raw: String,
        countryIso: String = "PK"
    ): NumberAvailabilityResult {
        val country = CountryCodes.findByIso(countryIso) ?: CountryCodes.defaultCountry
        val parsed = CountryCodes.parseQualifiedInput(raw)
        val effectiveCountry = if (parsed != null) {
            CountryCodes.findByIsoOrDial(parsed.countryIso, parsed.dialCode)
        } else {
            country
        }
        val digits = parsed?.digits ?: TogetherNumberEngine.normalizeDigits(raw)
        val qualifiedId = CountryCodes.buildRegistryKey(effectiveCountry.iso, digits)
        val formatted = CountryCodes.formatQualified(effectiveCountry.iso, effectiveCountry.dialCode, digits)

        if (!TogetherNumberEngine.isValidTenDigitNumber(digits)) {
            return NumberAvailabilityResult(
                number = digits,
                countryIso = effectiveCountry.iso,
                countryDialCode = effectiveCountry.dialCode,
                qualifiedId = qualifiedId,
                qualifiedDisplay = formatted,
                valid = false,
                available = false,
                category = TogetherNumberCategory.FREE,
                differenceCount = -1,
                patternLabel = "Invalid format",
                priceUsd = 0.0,
                pricePkr = 0L,
                isFree = true,
                status = "INVALID",
                message = "Enter a valid 10-digit number (0000000000 is reserved for DIAMOND PRO MAX; other numbers cannot start with 0)."
            )
        }

        val classification = TogetherNumberEngine.classify(digits, forcePremiumTier = false)
        val pricingCfg = if (classification.category == TogetherNumberCategory.FREE) null else marketplaceDao.getPricing(classification.category.name)
        val configuredUsd = if (classification.category == TogetherNumberCategory.FREE) 0.0 else (pricingCfg?.priceUsd ?: classification.defaultPriceUsd)
        val configuredPkr = if (classification.category == TogetherNumberCategory.FREE) 0L else (pricingCfg?.pricePkr?.takeIf { it > 0L } ?: classification.defaultPricePkr)
        val isFree = classification.category == TogetherNumberCategory.FREE
        val priceLabel = TogetherNumberEngine.formatPkrOrFree(configuredPkr, classification.category)

        // 1. Check local account ownership under THIS exact country-qualified ID
        val localOwner = accountDao.getByQualifiedTogetherNumber(qualifiedId)
        if (localOwner != null) {
            marketplaceDao.syncRemoteStatus(qualifiedId, "SOLD", localOwner.uid, configuredUsd, configuredPkr)
            return NumberAvailabilityResult(
                number = digits,
                countryIso = effectiveCountry.iso,
                countryDialCode = effectiveCountry.dialCode,
                qualifiedId = qualifiedId,
                qualifiedDisplay = formatted,
                valid = true,
                available = false,
                category = classification.category,
                differenceCount = classification.differenceCount,
                patternLabel = classification.patternLabel,
                priceUsd = configuredUsd,
                pricePkr = configuredPkr,
                isFree = isFree,
                status = "OWNED",
                message = "Unavailable — $formatted is already owned by @${localOwner.username} (${classification.category.displayName})."
            )
        }

        // 2. Check authoritative Firestore named database registry
        val remoteCheck = runCatching {
            if (Firebase.auth.currentUser == null) return@runCatching null
            val fs = namedFirestore() ?: return@runCatching null
            val assignedSnap = fs.collection("together_numbers").document(qualifiedId).get().await()
            if (assignedSnap.exists()) {
                val remoteOwner = assignedSnap.getString("ownerUid").orEmpty()
                val remoteStatus = assignedSnap.getString("status") ?: "SOLD"
                val myFbUid = Firebase.auth.currentUser?.uid.orEmpty()
                marketplaceDao.syncRemoteStatus(qualifiedId, remoteStatus, remoteOwner, configuredUsd, configuredPkr)
                return@runCatching NumberAvailabilityResult(
                    number = digits,
                    countryIso = effectiveCountry.iso,
                    countryDialCode = effectiveCountry.dialCode,
                    qualifiedId = qualifiedId,
                    qualifiedDisplay = formatted,
                    valid = true,
                    available = remoteStatus == "AVAILABLE",
                    category = classification.category,
                    differenceCount = classification.differenceCount,
                    patternLabel = classification.patternLabel,
                    priceUsd = configuredUsd,
                    pricePkr = configuredPkr,
                    isFree = isFree,
                    status = if (remoteOwner == myFbUid && remoteStatus != "AVAILABLE") "OWNED" else remoteStatus,
                    message = if (remoteStatus == "AVAILABLE") {
                        "Available: $formatted • ${classification.category.displayName} • $priceLabel"
                    } else {
                        "Unavailable ($remoteStatus): $formatted is permanently registered (${classification.category.displayName})."
                    }
                )
            }
            val marketSnap = fs.collection("number_marketplace").document(qualifiedId).get().await()
            if (marketSnap.exists()) {
                val remoteStatus = marketSnap.getString("status") ?: "AVAILABLE"
                val remoteUsd = if (isFree) 0.0 else (marketSnap.getDouble("priceUsd") ?: configuredUsd)
                val remotePkr = if (isFree) 0L else (marketSnap.getLong("pricePkr") ?: configuredPkr)
                val remoteOwner = marketSnap.getString("ownerUid").orEmpty()
                val updated = NumberMarketplaceEntity(
                    qualifiedId = qualifiedId,
                    number = digits,
                    countryIso = effectiveCountry.iso,
                    countryDialCode = effectiveCountry.dialCode,
                    qualifiedDisplay = formatted,
                    category = classification.category.name,
                    differenceCount = classification.differenceCount,
                    patternLabel = classification.patternLabel,
                    priceUsd = remoteUsd,
                    pricePkr = remotePkr,
                    status = remoteStatus,
                    ownerUid = remoteOwner
                )
                marketplaceDao.upsert(updated)
                val pText = TogetherNumberEngine.formatPkrOrFree(remotePkr, classification.category)
                return@runCatching NumberAvailabilityResult(
                    number = digits,
                    countryIso = effectiveCountry.iso,
                    countryDialCode = effectiveCountry.dialCode,
                    qualifiedId = qualifiedId,
                    qualifiedDisplay = formatted,
                    valid = true,
                    available = remoteStatus == "AVAILABLE",
                    category = classification.category,
                    differenceCount = updated.differenceCount,
                    patternLabel = updated.patternLabel,
                    priceUsd = updated.priceUsd,
                    pricePkr = updated.pricePkr,
                    isFree = isFree,
                    status = remoteStatus,
                    message = if (remoteStatus == "AVAILABLE") {
                        "Available: $formatted • ${classification.category.displayName} • $pText"
                    } else {
                        "Unavailable ($remoteStatus): $formatted • ${classification.category.displayName} • $pText"
                    },
                    listing = updated
                )
            }
            null
        }.getOrNull()

        if (remoteCheck != null) return remoteCheck

        // 3. Check local Room catalog under exact country-qualified ID
        val listing = marketplaceDao.getListingByQualifiedId(qualifiedId)
        if (listing != null) {
            val isAvail = listing.status == "AVAILABLE"
            val updatedListing = listing.copy(
                countryIso = effectiveCountry.iso,
                countryDialCode = effectiveCountry.dialCode,
                qualifiedDisplay = formatted,
                category = classification.category.name,
                differenceCount = classification.differenceCount,
                patternLabel = classification.patternLabel,
                priceUsd = configuredUsd,
                pricePkr = configuredPkr
            )
            return NumberAvailabilityResult(
                number = digits,
                countryIso = effectiveCountry.iso,
                countryDialCode = effectiveCountry.dialCode,
                qualifiedId = qualifiedId,
                qualifiedDisplay = formatted,
                valid = true,
                available = isAvail,
                category = classification.category,
                differenceCount = classification.differenceCount,
                patternLabel = classification.patternLabel,
                priceUsd = configuredUsd,
                pricePkr = configuredPkr,
                isFree = isFree,
                status = listing.status,
                message = if (isAvail) {
                    "Available: $formatted • ${classification.category.displayName} • $priceLabel (${classification.patternLabel})"
                } else {
                    "Status: ${listing.status} • $formatted • ${classification.category.displayName} • $priceLabel"
                },
                listing = updatedListing
            )
        }

        // Dynamic valid 10-digit pattern not yet seeded in local catalog — treat as available to list/select for FREE or premium quote
        val virtualListing = NumberMarketplaceEntity(
            qualifiedId = qualifiedId,
            number = digits,
            countryIso = effectiveCountry.iso,
            countryDialCode = effectiveCountry.dialCode,
            qualifiedDisplay = formatted,
            category = classification.category.name,
            differenceCount = classification.differenceCount,
            patternLabel = classification.patternLabel,
            priceUsd = configuredUsd,
            pricePkr = configuredPkr,
            status = "AVAILABLE"
        )
        return NumberAvailabilityResult(
            number = digits,
            countryIso = effectiveCountry.iso,
            countryDialCode = effectiveCountry.dialCode,
            qualifiedId = qualifiedId,
            qualifiedDisplay = formatted,
            valid = true,
            available = true,
            category = classification.category,
            differenceCount = classification.differenceCount,
            patternLabel = classification.patternLabel,
            priceUsd = configuredUsd,
            pricePkr = configuredPkr,
            isFree = isFree,
            status = "AVAILABLE",
            message = "Available: $formatted • ${classification.category.displayName} • $priceLabel (${classification.patternLabel})",
            listing = virtualListing
        )
    }

    suspend fun atomicReserveOrClaim(
        number: String,
        countryIso: String = "PK",
        targetStatus: String,
        ownerUid: String,
        assignmentType: String = "",
        paymentVerified: Boolean = false
    ): NumberMarketplaceEntity? {
        val country = CountryCodes.findByIso(countryIso) ?: CountryCodes.defaultCountry
        val clean = TogetherNumberEngine.normalizeDigits(number)
        if (!TogetherNumberEngine.isValidTenDigitNumber(clean)) return null
        val qualifiedId = CountryCodes.buildRegistryKey(country.iso, clean)
        if (accountDao.getByQualifiedTogetherNumber(qualifiedId) != null) return null

        // Ensure listing row exists for dynamic valid searches before atomic UPDATE
        var existing = marketplaceDao.getListingByQualifiedId(qualifiedId)
        if (existing == null) {
            val classified = TogetherNumberEngine.classify(clean, forcePremiumTier = false)
            val cfg = if (classified.category == TogetherNumberCategory.FREE) null else marketplaceDao.getPricing(classified.category.name)
            existing = NumberMarketplaceEntity(
                qualifiedId = qualifiedId,
                number = clean,
                countryIso = country.iso,
                countryDialCode = country.dialCode,
                qualifiedDisplay = CountryCodes.formatQualified(country.iso, country.dialCode, clean),
                category = classified.category.name,
                differenceCount = classified.differenceCount,
                patternLabel = classified.patternLabel,
                priceUsd = if (classified.category == TogetherNumberCategory.FREE) 0.0 else (cfg?.priceUsd ?: classified.defaultPriceUsd),
                pricePkr = if (classified.category == TogetherNumberCategory.FREE) 0L else (cfg?.pricePkr?.takeIf { it > 0L } ?: classified.defaultPricePkr),
                status = "AVAILABLE"
            )
            marketplaceDao.insertAllIgnore(listOf(existing))
        }
        if (existing.status != "AVAILABLE") return null

        val rowsUpdated = marketplaceDao.claimIfAvailable(
            qualifiedId = qualifiedId,
            newStatus = targetStatus,
            ownerUid = ownerUid,
            assignmentType = assignmentType,
            paymentVerified = paymentVerified
        )
        return if (rowsUpdated == 1) {
            marketplaceDao.getListingByQualifiedId(qualifiedId)
        } else {
            null
        }
    }

    /**
     * Reserves a Paid Premium Together Number (including SILVER, GOLD, PLATINUM, DIAMOND,
     * SUPER DIAMOND PKR 150,000, and DIAMOND PRO MAX 0000000000 PKR 500,000) via an atomic
     * check-and-reserve flow. Ownership transfers only after payment verification.
     */
    suspend fun submitPremiumPurchaseOrder(
        buyerUid: String,
        number: String,
        countryIso: String = "PK"
    ): Result<NumberOrderEntity> {
        val country = CountryCodes.findByIso(countryIso) ?: CountryCodes.defaultCountry
        val clean = TogetherNumberEngine.normalizeDigits(number)
        if (!TogetherNumberEngine.isValidTenDigitNumber(clean)) {
            return Result.failure(IllegalArgumentException("Invalid 10-digit Together Number."))
        }
        val account = accountDao.getAccount(buyerUid)
            ?: return Result.failure(IllegalStateException("Account not found."))

        val check = checkLiveAvailability(clean, country.iso)
        if (!check.available || check.listing == null) {
            return Result.failure(IllegalStateException(check.message.ifBlank { "This number is no longer available." }))
        }
        val cat = check.category
        if (cat == TogetherNumberCategory.FREE) {
            return Result.failure(IllegalArgumentException("This is a Free number — select Claim Free instead of Purchase."))
        }

        val qualifiedId = CountryCodes.buildRegistryKey(country.iso, clean)
        val orderId = "ord_${UUID.randomUUID().toString().replace("-", "").take(12)}"

        // Attempt authoritative Firestore transaction when signed into Firebase Auth
        val fbUid = currentFirebaseUid()
        val fs = namedFirestore()
        if (fs != null && !fbUid.isNullOrBlank()) {
            val txError = runCatching {
                fs.runTransaction { tx ->
                    val regRef = fs.collection("together_numbers").document(qualifiedId)
                    val regSnap = tx.get(regRef)
                    if (regSnap.exists()) {
                        val existingStatus = regSnap.getString("status") ?: "SOLD"
                        if (existingStatus != "AVAILABLE") {
                            throw IllegalStateException("This number was just reserved or claimed by another user.")
                        }
                    }
                    val orderRef = fs.collection("number_orders").document(orderId)
                    tx.set(
                        orderRef,
                        hashMapOf<String, Any>(
                            "orderId" to orderId,
                            "qualifiedId" to qualifiedId,
                            "countryIso" to country.iso,
                            "countryDialCode" to country.dialCode,
                            "number" to clean,
                            "category" to cat.name,
                            "priceUsd" to check.priceUsd,
                            "pricePkr" to check.pricePkr,
                            "buyerUid" to fbUid,
                            "status" to "PENDING_VERIFICATION",
                            "paymentMethod" to "GOOGLE_PLAY_BILLING",
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                    null
                }.await()
            }.exceptionOrNull()
            if (txError is IllegalStateException) {
                return Result.failure(txError)
            }
        }

        val reserved = atomicReserveOrClaim(
            number = clean,
            countryIso = country.iso,
            targetStatus = "RESERVED",
            ownerUid = buyerUid,
            assignmentType = "PURCHASE",
            paymentVerified = false
        ) ?: return Result.failure(IllegalStateException("This number was just reserved or claimed by another user."))

        val order = NumberOrderEntity(
            orderId = orderId,
            qualifiedId = reserved.qualifiedId,
            number = reserved.number,
            countryIso = country.iso,
            countryDialCode = country.dialCode,
            category = cat.name,
            priceUsd = check.priceUsd,
            pricePkr = check.pricePkr,
            buyerUid = buyerUid,
            buyerUsername = account.username,
            status = "PENDING_VERIFICATION",
            paymentMethod = "GOOGLE_PLAY_BILLING",
            verificationNote = "Reserved pending payment verification (${TogetherNumberEngine.formatPkr(check.pricePkr)} / ${TogetherNumberEngine.formatUsd(check.priceUsd)} USD)."
        )
        marketplaceDao.upsertOrder(order)
        recordOwnershipHistory(
            qualifiedId = reserved.qualifiedId,
            countryIso = country.iso,
            number = reserved.number,
            category = cat.name,
            previousOwnerUid = "",
            newOwnerUid = buyerUid,
            action = "RESERVED",
            assignmentType = "PURCHASE",
            paymentVerified = false,
            note = "Order $orderId created (${TogetherNumberEngine.formatPkr(check.pricePkr)})."
        )
        return Result.success(order)
    }

    /**
     * Atomically claims a FREE Together Number under [countryIso]:
     *   1. Re-checks live availability on Firestore + Room.
     *   2. Executes Firestore `runTransaction` on `together_numbers/{countryIso}_{digits}` +
     *      writes `number_ownership_history` audit entry + updates `users/{fbUid}`.
     *   3. Claims atomically in Room & updates local account identity immediately.
     */
    suspend fun claimFreeNormalNumber(
        accountUid: String,
        number: String,
        countryIso: String = "PK"
    ): Result<NumberMarketplaceEntity> {
        val country = CountryCodes.findByIso(countryIso) ?: CountryCodes.defaultCountry
        val clean = TogetherNumberEngine.normalizeDigits(number)
        val check = checkLiveAvailability(clean, country.iso)
        if (!check.available || check.listing == null) {
            return Result.failure(IllegalStateException(check.message.ifBlank { "Number is not available." }))
        }
        val cat = check.category
        if (cat != TogetherNumberCategory.FREE) {
            return Result.failure(IllegalArgumentException("Paid numbers (${cat.displayName} • ${TogetherNumberEngine.formatPkr(check.pricePkr)}) require purchase verification."))
        }

        val qualifiedId = CountryCodes.buildRegistryKey(country.iso, clean)
        val formatted = CountryCodes.formatQualified(country.iso, country.dialCode, clean)
        val fbUid = currentFirebaseUid()
        val fs = namedFirestore()

        // Authoritative global uniqueness lock in Firestore transaction
        if (fs != null && !fbUid.isNullOrBlank()) {
            val remoteTxErr = runCatching {
                fs.runTransaction { tx ->
                    val regRef = fs.collection("together_numbers").document(qualifiedId)
                    val regSnap = tx.get(regRef)
                    if (regSnap.exists()) {
                        val existingOwner = regSnap.getString("ownerUid").orEmpty()
                        val existingStatus = regSnap.getString("status") ?: "SOLD"
                        if (existingStatus != "AVAILABLE" && existingOwner != fbUid) {
                            throw IllegalStateException("Sorry, $formatted was just claimed by another user.")
                        }
                    }
                    val histId = "evt_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                    val histRef = fs.collection("number_ownership_history").document(histId)
                    val userRef = fs.collection("users").document(fbUid)
                    tx.set(
                        regRef,
                        hashMapOf<String, Any>(
                            "qualifiedId" to qualifiedId,
                            "countryIso" to country.iso,
                            "countryDialCode" to country.dialCode,
                            "qualifiedDisplay" to formatted,
                            "number" to clean,
                            "category" to TogetherNumberCategory.FREE.name,
                            "status" to "SOLD",
                            "ownerUid" to fbUid,
                            "assignmentType" to "FREE_CLAIM",
                            "paymentVerified" to true,
                            "assignedAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    tx.set(
                        histRef,
                        hashMapOf<String, Any>(
                            "eventId" to histId,
                            "qualifiedId" to qualifiedId,
                            "countryIso" to country.iso,
                            "number" to clean,
                            "category" to TogetherNumberCategory.FREE.name,
                            "previousOwnerUid" to "",
                            "newOwnerUid" to fbUid,
                            "action" to "CLAIMED_FREE",
                            "assignmentType" to "FREE_CLAIM",
                            "paymentVerified" to true,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                    tx.set(
                        userRef,
                        mapOf(
                            "togetherNumber" to clean,
                            "togetherNumberCategory" to TogetherNumberCategory.FREE.name,
                            "togetherCountryIso" to country.iso,
                            "togetherCountryDialCode" to country.dialCode,
                            "togetherQualifiedNumber" to qualifiedId,
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    )
                    null
                }.await()
            }.exceptionOrNull()
            if (remoteTxErr is IllegalStateException) {
                return Result.failure(remoteTxErr)
            }
        }

        val claimed = atomicReserveOrClaim(
            number = clean,
            countryIso = country.iso,
            targetStatus = "SOLD",
            ownerUid = accountUid,
            assignmentType = "FREE_CLAIM",
            paymentVerified = true
        ) ?: return Result.failure(IllegalStateException("This free number was just claimed by another user."))

        val account = accountDao.getAccount(accountUid)
        val previousQualified = account?.togetherQualifiedNumber.orEmpty()
        if (account != null) {
            accountDao.upsert(
                account.copy(
                    togetherNumber = claimed.number,
                    togetherNumberCategory = TogetherNumberCategory.FREE.name,
                    togetherCountryIso = country.iso,
                    togetherCountryDialCode = country.dialCode,
                    togetherQualifiedNumber = claimed.qualifiedId,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            // Release previous FREE catalog listing owned by this account
            if (previousQualified.isNotBlank() && previousQualified != claimed.qualifiedId) {
                val prev = marketplaceDao.getListingByQualifiedId(previousQualified)
                val prevCat = prev?.let { TogetherNumberCategory.fromNameOrNormal(it.category) }
                if (prev != null && prevCat == TogetherNumberCategory.FREE && prev.ownerUid == accountUid) {
                    marketplaceDao.syncRemoteStatus(previousQualified, "AVAILABLE", "", 0.0, 0L)
                }
            }
        }

        recordOwnershipHistory(
            qualifiedId = claimed.qualifiedId,
            countryIso = country.iso,
            number = claimed.number,
            category = TogetherNumberCategory.FREE.name,
            previousOwnerUid = "",
            newOwnerUid = accountUid,
            action = "CLAIMED_FREE",
            assignmentType = "FREE_CLAIM",
            paymentVerified = true,
            note = "Claimed $formatted (FREE)"
        )
        return Result.success(claimed)
    }

    private suspend fun recordOwnershipHistory(
        qualifiedId: String,
        countryIso: String,
        number: String,
        category: String,
        previousOwnerUid: String,
        newOwnerUid: String,
        action: String,
        assignmentType: String,
        paymentVerified: Boolean,
        note: String
    ) {
        marketplaceDao.insertOwnershipHistory(
            NumberOwnershipHistoryEntity(
                eventId = "evt_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                qualifiedId = qualifiedId,
                countryIso = countryIso,
                number = number,
                category = category,
                previousOwnerUid = previousOwnerUid,
                newOwnerUid = newOwnerUid,
                action = action,
                assignmentType = assignmentType,
                paymentVerified = paymentVerified,
                note = note
            )
        )
    }

    suspend fun refreshRemoteCatalogStatuses(countryIso: String? = null) {
        runCatching {
            if (Firebase.auth.currentUser == null) return
            val fs = namedFirestore() ?: return
            val baseQuery = if (!countryIso.isNullOrBlank()) {
                fs.collection("number_marketplace")
                    .whereEqualTo("countryIso", CountryCodes.normalizeIso(countryIso))
                    .limit(100)
            } else {
                fs.collection("number_marketplace").limit(100)
            }
            val snap = baseQuery.get().await()
            val updates = snap.documents.mapNotNull { doc ->
                val rawNum = doc.getString("number") ?: doc.id.substringAfter('_', doc.id)
                if (!TogetherNumberEngine.isValidTenDigitNumber(rawNum)) return@mapNotNull null
                val iso = doc.getString("countryIso")
                    ?: doc.id.substringBefore('_', "PK").takeIf { it.length == 2 }
                    ?: "PK"
                val country = CountryCodes.findByIso(iso) ?: CountryCodes.defaultCountry
                val qId = CountryCodes.buildRegistryKey(country.iso, rawNum)
                val classified = TogetherNumberEngine.classify(rawNum, forcePremiumTier = false)
                val status = doc.getString("status") ?: "AVAILABLE"
                val priceUsd = if (classified.category == TogetherNumberCategory.FREE) 0.0 else (doc.getDouble("priceUsd") ?: classified.defaultPriceUsd)
                val pricePkr = if (classified.category == TogetherNumberCategory.FREE) 0L else (doc.getLong("pricePkr") ?: classified.defaultPricePkr)
                val ownerUid = doc.getString("ownerUid").orEmpty()
                NumberMarketplaceEntity(
                    qualifiedId = qId,
                    number = rawNum,
                    countryIso = country.iso,
                    countryDialCode = country.dialCode,
                    qualifiedDisplay = CountryCodes.formatQualified(country.iso, country.dialCode, rawNum),
                    category = classified.category.name,
                    differenceCount = classified.differenceCount,
                    patternLabel = classified.patternLabel,
                    priceUsd = priceUsd,
                    pricePkr = pricePkr,
                    status = status,
                    ownerUid = ownerUid
                )
            }
            updates.forEach { marketplaceDao.upsert(it) }
        }
    }
}
