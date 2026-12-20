package com.example.core

import java.security.SecureRandom
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Deterministic 7-tier pattern-scoring classification hierarchy for 10-digit Together Numbers.
 *
 * Ascending rarity order:
 *   FREE -> SILVER -> GOLD -> PLATINUM -> DIAMOND -> SUPER_DIAMOND -> DIAMOND_PRO_MAX
 *
 * Exact classification priority (evaluated strictly from rarest down to FREE):
 *   1. DIAMOND_PRO_MAX : Exclusively ten zeros ("0000000000") — PKR 500,000. NEVER classified lower.
 *   2. SUPER_DIAMOND   : All 10 digits identical ("1111111111".."9999999999") — PKR 150,000.
 *   3. DIAMOND         : 9-of-a-kind, full 10-digit palindrome, 9-digit consecutive run,
 *                        full 2-digit alternating (e.g. 1212121212), full mirror half (1234512345),
 *                        or 8-of-a-kind ultra cluster.
 *   4. PLATINUM        : Strong multi-group patterns (e.g. 1112223345, 1113333987, 1122334455,
 *                        dual triples like 1112224567, 7-of-a-kind, or 7+ matched cluster).
 *   5. GOLD            : 5–6 matching digits or strong repeated combinations (e.g. quad+pair, triple+pair).
 *   6. SILVER          : 2–4 matching digits or simple repeats (single pair, triple, double pair).
 *   7. FREE            : Genuinely random / no repeating pattern (0 matched repeated digits) — PKR 0.
 *
 * Backward compatibility:
 *   - "NORMAL" / "FREE" -> FREE
 *   - "GOLDEN" / "DIAMOND" -> DIAMOND
 *   - "SUPER DIAMOND" / "SUPER_DIAMOND" -> SUPER_DIAMOND
 *   - "DIAMOND PRO MAX" / "DIAMOND_PRO_MAX" -> DIAMOND_PRO_MAX
 */
enum class TogetherNumberCategory(
    val displayName: String,
    val diffRangeLabel: String,
    val defaultPriceUsd: Double,
    val defaultPricePkr: Long,
    val badgeColorHex: String,
    val playProductId: String
) {
    FREE("Free", "Random", 0.00, 0L, "#64748B", ""),
    SILVER("Silver", "Simple Repeat (2–4)", 3.62, 1_000L, "#94A3B8", "together_num_silver"),
    GOLD("Gold", "Strong Repeat (5–6)", 14.46, 4_000L, "#F59E0B", "together_num_gold"),
    PLATINUM("Platinum", "Multi-Group (7–8)", 54.23, 15_000L, "#38BDF8", "together_num_platinum"),
    DIAMOND("Diamond", "Full Pattern (9 / Mirror)", 180.77, 50_000L, "#C084FC", "together_num_diamond"),
    SUPER_DIAMOND("SUPER DIAMOND", "All 10 Same (1–9)", 540.00, 150_000L, "#F472B6", "together_num_super_diamond"),
    DIAMOND_PRO_MAX("DIAMOND PRO MAX", "0000000000 Exclusive", 1_800.00, 500_000L, "#22D3EE", "together_num_diamond_pro_max");

    companion object {
        val paidTiers: List<TogetherNumberCategory> = entries.filter { it != FREE }

        fun fromNameOrNormal(raw: String?): TogetherNumberCategory {
            val normalized = raw?.trim()?.uppercase(Locale.US)?.replace('-', '_')?.replace(' ', '_').orEmpty()
            return when (normalized) {
                "FREE", "NORMAL" -> FREE
                "SILVER" -> SILVER
                "GOLD" -> GOLD
                "PLATINUM" -> PLATINUM
                "DIAMOND", "GOLDEN" -> DIAMOND
                "SUPER_DIAMOND", "SUPERDIAMOND" -> SUPER_DIAMOND
                "DIAMOND_PRO_MAX", "DIAMONDPROMAX" -> DIAMOND_PRO_MAX
                else -> FREE
            }
        }
    }
}

data class NumberClassification(
    val number: String,
    val maxDigitFrequency: Int,
    val matchedDigitCount: Int,
    val differenceCount: Int,
    val category: TogetherNumberCategory,
    val patternLabel: String,
    val defaultPriceUsd: Double,
    val defaultPricePkr: Long
)

enum class NumberTierFilter(val label: String) {
    ALL("All"),
    FREE("Free"),
    PAID("Paid")
}

enum class NumberPriceRange(val label: String, val minUsd: Double, val maxUsd: Double) {
    ANY("Any Price", 0.0, 1_000_000.0),
    FREE_ONLY("Free (PKR 0)", 0.0, 0.0),
    UNDER_20("Under PKR 5,500", 0.01, 19.99),
    BETWEEN_20_200("PKR 5.5k – 55k", 20.0, 200.0),
    OVER_200("PKR 55k+", 200.01, 1_000_000.0)
}

enum class NumberSortOption(val label: String, val dbKey: String) {
    PRICE_ASC("Lowest Price", "PRICE_ASC"),
    PRICE_DESC("Highest Price", "PRICE_DESC"),
    PATTERN("Number Pattern", "PATTERN")
}

object TogetherNumberEngine {
    const val NUMBER_LENGTH = 10
    const val DIAMOND_PRO_MAX_NUMBER = "0000000000"
    val SUPER_DIAMOND_NUMBERS: List<String> = (1..9).map { d -> d.toString().repeat(NUMBER_LENGTH) }

    private val random = SecureRandom()

    fun normalizeDigits(raw: String): String = raw.filter(Char::isDigit)

    /**
     * Validates a 10-digit Together Number pattern.
     * Deliberately accepts "0000000000" exclusively for the DIAMOND PRO MAX tier while rejecting
     * other malformed leading-zero strings.
     */
    fun isValidTenDigitNumber(raw: String): Boolean {
        val digits = normalizeDigits(raw)
        if (digits.length != NUMBER_LENGTH) return false
        return digits == DIAMOND_PRO_MAX_NUMBER || digits.first() != '0'
    }

    fun formatDisplay(raw: String): String {
        val d = normalizeDigits(raw)
        return if (d.length == NUMBER_LENGTH) {
            "${d.substring(0, 3)} ${d.substring(3, 6)} ${d.substring(6, 10)}"
        } else raw
    }

    fun formatQualifiedDisplay(countryIso: String, dialCode: String, rawNumber: String, includeFlag: Boolean = false): String {
        return CountryCodes.formatQualified(countryIso, dialCode, rawNumber, includeFlag)
    }

    /**
     * Classifies any 10-digit Together Number using deterministic pattern scoring.
     * Priority order:
     *   DIAMOND_PRO_MAX -> SUPER_DIAMOND -> DIAMOND -> PLATINUM -> GOLD -> SILVER -> FREE
     */
    fun classify(rawNumber: String, forcePremiumTier: Boolean = false): NumberClassification {
        val digits = normalizeDigits(rawNumber)
        require(digits.length == NUMBER_LENGTH) {
            "Together Number must contain exactly $NUMBER_LENGTH digits."
        }

        val freq = IntArray(10)
        for (ch in digits) {
            freq[ch - '0']++
        }

        val maxFreq = freq.maxOrNull() ?: 1
        val distinctCount = freq.count { it > 0 }
        // All digit positions belonging to any repeated digit (freq >= 2)
        val matchedCount = freq.filter { it >= 2 }.sum()
        val repeatedGroups = freq.filter { it >= 2 }.sortedDescending()
        val tripleOrMoreGroups = repeatedGroups.count { it >= 3 }
        val pairGroups = repeatedGroups.count { it == 2 }
        val longestRun = computeLongestConsecutiveRun(digits)

        val isAllZeros = digits == DIAMOND_PRO_MAX_NUMBER
        val isSolidNonZero = distinctCount == 1 && !isAllZeros
        val isNineOfKind = maxFreq >= 9
        val isEightOfKind = maxFreq == 8
        val isFullPalindrome = digits == digits.reversed()
        val isFullAlternating2 = digits.length == 10 &&
            digits[0] != digits[1] &&
            (0 until 10).all { idx -> digits[idx] == digits[idx % 2] }
        val isFullHalfRepeat = digits.substring(0, 5) == digits.substring(5, 10)
        val isNineDigitRun = longestRun >= 9
        val hasTripleTripleOrMore = tripleOrMoreGroups >= 2
        val hasRepeatedPrefixGroup = digits.length == 10 &&
            digits.substring(0, 3).all { it == digits[0] } &&
            digits.substring(3, 6).all { it == digits[3] } &&
            digits[6] == digits[7]

        // Strict priority: DIAMOND_PRO_MAX -> SUPER_DIAMOND -> DIAMOND -> PLATINUM -> GOLD -> SILVER -> FREE
        val (tier, patternLabel, rarityRank) = when {
            // 7. DIAMOND PRO MAX (0000000000 exclusive — PKR 500,000)
            isAllZeros -> Triple(TogetherNumberCategory.DIAMOND_PRO_MAX, "Diamond Pro Max (Ten Zeros)", 0)

            // 6. SUPER DIAMOND (1111111111..9999999999 — PKR 150,000)
            isSolidNonZero -> Triple(TogetherNumberCategory.SUPER_DIAMOND, "Super Diamond (All 10 Identical)", 1)

            // 5. DIAMOND (9-of-a-kind, full palindrome, alternating 2-digit, mirror half, 8-of-a-kind)
            isNineOfKind || isNineDigitRun -> Triple(TogetherNumberCategory.DIAMOND, "Diamond Ultra (${maxFreq}x digit)", 2)
            isFullPalindrome -> Triple(TogetherNumberCategory.DIAMOND, "Diamond Palindrome (10-digit mirror)", 2)
            isFullAlternating2 -> Triple(TogetherNumberCategory.DIAMOND, "Diamond Alternating (${digits.take(2)}×5)", 2)
            isFullHalfRepeat -> Triple(TogetherNumberCategory.DIAMOND, "Diamond Mirror Half (${digits.take(5)}×2)", 3)
            isEightOfKind -> Triple(TogetherNumberCategory.DIAMOND, "Diamond Elite (8x digit)", 3)

            // 4. PLATINUM (multi-group / strong patterns e.g. 1112223345, 1113333987, 1122334455)
            maxFreq >= 7 -> Triple(TogetherNumberCategory.PLATINUM, "Platinum VIP (${maxFreq}x digit)", 4)
            hasRepeatedPrefixGroup -> Triple(TogetherNumberCategory.PLATINUM, "Platinum Triple-Triple-Pair (${digits.take(8)})", 4)
            hasTripleTripleOrMore -> Triple(TogetherNumberCategory.PLATINUM, "Platinum Multi-Group (${repeatedGroups.joinToString("+")})", 4)
            pairGroups >= 4 -> Triple(TogetherNumberCategory.PLATINUM, "Platinum Multi-Pairs (${pairGroups} pairs)", 5)
            matchedCount in 7..10 -> Triple(TogetherNumberCategory.PLATINUM, "Platinum Cluster ($matchedCount matching digits)", 5)

            // 3. GOLD (5–6 matching digits / strong repeated combinations)
            maxFreq in 5..6 -> Triple(TogetherNumberCategory.GOLD, "Gold Repeat (${maxFreq}x digit)", 6)
            matchedCount in 5..6 -> Triple(TogetherNumberCategory.GOLD, "Gold Combo ($matchedCount matching • ${repeatedGroups.joinToString("+")})", 7)

            // 2. SILVER (2–4 matching digits / simple repeats)
            maxFreq == 4 -> Triple(TogetherNumberCategory.SILVER, "Silver Quad (4x digit)", 8)
            maxFreq == 3 -> Triple(TogetherNumberCategory.SILVER, "Silver Triple (3x digit)", 9)
            matchedCount in 2..4 -> Triple(TogetherNumberCategory.SILVER, "Silver Repeat ($matchedCount matching digits)", 10)
            forcePremiumTier -> Triple(TogetherNumberCategory.SILVER, "Silver Standard", 10)

            // 1. FREE (genuinely random / no meaningful repeated pattern)
            else -> Triple(TogetherNumberCategory.FREE, "Free Standard (Random)", 11)
        }

        return NumberClassification(
            number = digits,
            maxDigitFrequency = maxFreq,
            matchedDigitCount = matchedCount,
            differenceCount = rarityRank,
            category = tier,
            patternLabel = patternLabel,
            defaultPriceUsd = tier.defaultPriceUsd,
            defaultPricePkr = tier.defaultPricePkr
        )
    }

    private fun computeLongestConsecutiveRun(digits: String): Int {
        if (digits.isEmpty()) return 0
        var best = 1
        var cur = 1
        for (i in 1 until digits.length) {
            if (digits[i] == digits[i - 1]) {
                cur++
                if (cur > best) best = cur
            } else {
                cur = 1
            }
        }
        return best
    }

    /**
     * Lower rank = rarer/stronger pattern (0 = DIAMOND_PRO_MAX, 11 = FREE) for SQL sorting.
     */
    fun computeDifferenceCount(rawNumber: String): Int {
        val digits = normalizeDigits(rawNumber)
        if (digits.length != NUMBER_LENGTH) return -1
        return classify(digits, forcePremiumTier = false).differenceCount
    }

    /**
     * Deterministically generates a valid 10-digit FREE Together Number while avoiding collisions.
     */
    fun generateUniqueNormalNumber(seed: String = "", existingNumbers: Set<String> = emptySet()): String {
        if (seed.isNotBlank()) {
            val hash = CryptoManager.sha256Hex("together_num:$seed")
            val candidate = buildString {
                val first = ((hash[0].digitToIntOrNull(16) ?: 5) % 9) + 1
                append(first)
                for (i in 1 until NUMBER_LENGTH) {
                    val v = (hash[i].digitToIntOrNull(16) ?: i) % 10
                    append(v)
                }
            }
            if (candidate !in existingNumbers && classify(candidate).category == TogetherNumberCategory.FREE) {
                return candidate
            }
        }
        repeat(80) {
            val pool = (0..9).toMutableList()
            val first = (1..9).shuffled(random).first()
            pool.remove(first)
            pool.shuffle(random)
            val candidate = "$first${pool.joinToString("")}"
            if (candidate !in existingNumbers && candidate.length == NUMBER_LENGTH) return candidate
        }
        return "1234567890"
    }

    /**
     * Curated genuinely random FREE 10-digit Together Numbers (all 10 digits distinct).
     */
    fun generateSeedNormalCatalog(): List<NumberClassification> {
        val candidates = listOf(
            "1234567890",
            "1029384756",
            "2143658709",
            "2468135790",
            "3049586712",
            "3152637489",
            "3489120657",
            "3692581470",
            "4128937506",
            "4268139570",
            "4581920367",
            "5019283746",
            "5284910367",
            "5391827460",
            "5612948307",
            "5820419376",
            "6142857093",
            "6293847150",
            "6472918305",
            "6831592470",
            "7192836450",
            "7351948206",
            "7418529630",
            "7823019456",
            "8135792460",
            "8391046257",
            "8642097531",
            "9128374650",
            "9357182460",
            "9482016375",
            "9615283740",
            "9876543210"
        )
        return candidates
            .map { classify(it, forcePremiumTier = false) }
            .filter { it.category == TogetherNumberCategory.FREE }
            .distinctBy { it.number }
    }

    /**
     * Curated premium candidate numbers across ALL paid tiers:
     *   SILVER, GOLD, PLATINUM, DIAMOND, SUPER_DIAMOND (1111111111..9999999999),
     *   and DIAMOND_PRO_MAX (0000000000).
     */
    fun generateSeedMarketplaceCatalog(): List<NumberClassification> {
        val candidates = buildList {
            // DIAMOND PRO MAX (PKR 500,000)
            add(DIAMOND_PRO_MAX_NUMBER)
            // SUPER DIAMOND (PKR 150,000)
            addAll(SUPER_DIAMOND_NUMBERS)
            // DIAMOND (PKR 50,000)
            addAll(
                listOf(
                    "7777777778",
                    "8888888808",
                    "1212121212",
                    "1234554321",
                    "5555555550",
                    "1111111123",
                    "5555555567"
                )
            )
            // PLATINUM (PKR 15,000)
            addAll(
                listOf(
                    "1112223345",
                    "1112223333",
                    "1113333987",
                    "1122334455",
                    "4444202644",
                    "5555555123",
                    "1112224567"
                )
            )
            // GOLD (PKR 4,000)
            addAll(
                listOf(
                    "9999991234",
                    "7777772026",
                    "2222221984",
                    "3333336789",
                    "8888812345",
                    "6666901236",
                    "9999123450"
                )
            )
            // SILVER (PKR 1,000)
            addAll(
                listOf(
                    "1123456789",
                    "9000123456",
                    "3141592653",
                    "8080765432",
                    "5000246813",
                    "2220193847",
                    "7070135791",
                    "6661239874"
                )
            )
        }
        return candidates
            .map { classify(it, forcePremiumTier = false) }
            .filter { it.category != TogetherNumberCategory.FREE }
            .distinctBy { it.number }
    }

    /**
     * Complete catalog (Free + all Paid Premium tiers) for database seeding.
     */
    fun generateAllSeedCatalog(): List<NumberClassification> =
        (generateSeedNormalCatalog() + generateSeedMarketplaceCatalog()).distinctBy { it.number }

    fun formatUsd(amount: Double): String {
        val rounded = (amount * 100.0).roundToLong() / 100.0
        return String.format(Locale.US, "$%.2f", rounded)
    }

    fun formatPkr(amountPkr: Long): String {
        val nf = NumberFormat.getIntegerInstance(Locale.US)
        return "PKR ${nf.format(amountPkr)}"
    }

    fun formatUsdOrFree(amount: Double, category: TogetherNumberCategory): String =
        if (category == TogetherNumberCategory.FREE || amount <= 0.0) "FREE"
        else formatUsd(amount)

    fun formatPkrOrFree(amountPkr: Long, category: TogetherNumberCategory): String =
        if (category == TogetherNumberCategory.FREE || amountPkr <= 0L) "FREE"
        else formatPkr(amountPkr)
}
