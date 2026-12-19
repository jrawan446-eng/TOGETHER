package com.example.core

import java.security.SecureRandom
import kotlin.math.roundToLong

/**
 * Deterministic pattern-scoring classification tiers for the 10-digit Together Number system.
 *
 * Strict priority order:
 *   GOLDEN -> PLATINUM -> GOLD -> SILVER -> FREE
 *
 * Classification rules (evaluated strictly in descending priority order):
 *   - GOLDEN   : 9–10 matching/repeated digits with full-number structure (solid digit, 9-of-a-kind,
 *                full 10-digit palindrome, or full 2-digit alternating pattern like 1212121212).
 *   - PLATINUM : 7–8 matching digits OR multiple strong repeated groups (e.g. 1112223345,
 *                1113333987, 1122334455, dual triples like 1112224567, 7–8 of one digit).
 *   - GOLD     : 5–6 matching digits OR strong repeated combinations (e.g. 5–6 of one digit,
 *                quad + pair, or triple + pair).
 *   - SILVER   : 2–4 matching digits OR simple repeats (e.g. single pair, triple, double pair).
 *   - FREE     : Random / no meaningful repeating pattern (0 matching repeated digits).
 *
 * Backward-compatibility: legacy category names "NORMAL" -> FREE and "DIAMOND" -> GOLDEN.
 */
enum class TogetherNumberCategory(
    val displayName: String,
    val diffRangeLabel: String,
    val defaultPriceUsd: Double,
    val badgeColorHex: String,
    val playProductId: String
) {
    FREE("Free", "Standard", 0.00, "#64748B", ""),
    SILVER("Silver", "2–4 Match", 3.62, "#94A3B8", "together_num_silver"),
    GOLD("Gold", "5–6 Match", 14.46, "#F59E0B", "together_num_gold"),
    PLATINUM("Platinum", "7–8 Match / Multi-Group", 54.23, "#38BDF8", "together_num_platinum"),
    GOLDEN("Golden", "9–10 Match / Full Pattern", 180.77, "#C084FC", "together_num_golden");

    companion object {
        fun fromNameOrNormal(raw: String?): TogetherNumberCategory {
            val normalized = raw?.trim()?.uppercase().orEmpty()
            return when (normalized) {
                "FREE", "NORMAL" -> FREE
                "SILVER" -> SILVER
                "GOLD" -> GOLD
                "PLATINUM" -> PLATINUM
                "GOLDEN", "DIAMOND" -> GOLDEN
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
    val defaultPriceUsd: Double
)

enum class NumberTierFilter(val label: String) {
    ALL("All"),
    FREE("Free"),
    PAID("Paid")
}

enum class NumberPriceRange(val label: String, val minUsd: Double, val maxUsd: Double) {
    ANY("Any Price", 0.0, 1_000_000.0),
    FREE_ONLY("Free ($0)", 0.0, 0.0),
    UNDER_20("Under $20", 0.01, 19.99),
    BETWEEN_20_100("$20 – $100", 20.0, 100.0),
    OVER_100("$100+", 100.01, 1_000_000.0)
}

enum class NumberSortOption(val label: String, val dbKey: String) {
    PRICE_ASC("Lowest Price", "PRICE_ASC"),
    PRICE_DESC("Highest Price", "PRICE_DESC"),
    PATTERN("Number Pattern", "PATTERN")
}

object TogetherNumberEngine {
    const val NUMBER_LENGTH = 10
    private val random = SecureRandom()

    fun normalizeDigits(raw: String): String = raw.filter(Char::isDigit)

    fun isValidTenDigitNumber(raw: String): Boolean {
        val digits = normalizeDigits(raw)
        return digits.length == NUMBER_LENGTH && digits.first() != '0'
    }

    fun formatDisplay(raw: String): String {
        val d = normalizeDigits(raw)
        return if (d.length == NUMBER_LENGTH) {
            "${d.substring(0, 3)} ${d.substring(3, 6)} ${d.substring(6, 10)}"
        } else raw
    }

    /**
     * Classifies any 10-digit Together Number using deterministic pattern scoring.
     * Priority order: GOLDEN -> PLATINUM -> GOLD -> SILVER -> FREE.
     *
     * Note: [forcePremiumTier] is kept for source compatibility with callers; classification is
     * strictly pattern-based regardless of flag.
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

        val isSolid = distinctCount == 1
        val isNineOfKind = maxFreq >= 9
        val isFullPalindrome = digits == digits.reversed()
        val isFullAlternating2 = digits.length == 10 &&
            digits[0] != digits[1] &&
            (0 until 10).all { idx -> digits[idx] == digits[idx % 2] }
        val isFullHalfRepeat = digits.substring(0, 5) == digits.substring(5, 10)
        val isNineDigitRun = longestRun >= 9

        // Strict priority: GOLDEN -> PLATINUM -> GOLD -> SILVER -> FREE
        val (tier, patternLabel, rarityRank) = when {
            // GOLDEN (highest tier: 9–10 matching / full-number patterns)
            isSolid -> Triple(TogetherNumberCategory.GOLDEN, "Royal Solid (All Same)", 0)
            isNineOfKind || isNineDigitRun -> Triple(TogetherNumberCategory.GOLDEN, "Golden Ultra (${maxFreq}x digit)", 0)
            isFullPalindrome -> Triple(TogetherNumberCategory.GOLDEN, "Golden Palindrome (10-digit mirror)", 1)
            isFullAlternating2 -> Triple(TogetherNumberCategory.GOLDEN, "Golden Alternating (${digits.take(2)}×5)", 1)
            isFullHalfRepeat -> Triple(TogetherNumberCategory.GOLDEN, "Golden Mirror Half (${digits.take(5)}×2)", 1)

            // PLATINUM (7–8 matching digits or multiple strong groups: 11122233, 111+222, 111+3333, 1122334455)
            maxFreq >= 7 -> Triple(TogetherNumberCategory.PLATINUM, "Platinum VIP (${maxFreq}x digit)", 2)
            tripleOrMoreGroups >= 2 -> Triple(TogetherNumberCategory.PLATINUM, "Platinum Multi-Group (${repeatedGroups.joinToString("+")})", 2)
            pairGroups >= 4 -> Triple(TogetherNumberCategory.PLATINUM, "Platinum Quint/Quad Pairs (${pairGroups} pairs)", 2)
            matchedCount in 7..10 -> Triple(TogetherNumberCategory.PLATINUM, "Platinum Cluster ($matchedCount matching digits)", 3)

            // GOLD (5–6 matching digits / strong repeated combinations)
            maxFreq in 5..6 -> Triple(TogetherNumberCategory.GOLD, "Gold Repeat (${maxFreq}x digit)", 4)
            matchedCount in 5..6 -> Triple(TogetherNumberCategory.GOLD, "Gold Combo ($matchedCount matching • ${repeatedGroups.joinToString("+")})", 5)

            // SILVER (2–4 matching digits / simple repeats)
            maxFreq == 4 -> Triple(TogetherNumberCategory.SILVER, "Silver Quad (4x digit)", 6)
            maxFreq == 3 -> Triple(TogetherNumberCategory.SILVER, "Silver Triple (3x digit)", 7)
            matchedCount in 2..4 -> Triple(TogetherNumberCategory.SILVER, "Silver Repeat ($matchedCount matching digits)", 8)
            forcePremiumTier -> Triple(TogetherNumberCategory.SILVER, "Silver Standard", 8)

            // FREE (random / no meaningful repeated pattern)
            else -> Triple(TogetherNumberCategory.FREE, "Free Standard (Random)", 9)
        }

        return NumberClassification(
            number = digits,
            maxDigitFrequency = maxFreq,
            matchedDigitCount = matchedCount,
            differenceCount = rarityRank,
            category = tier,
            patternLabel = patternLabel,
            defaultPriceUsd = tier.defaultPriceUsd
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
     * Lower rank = rarer/stronger pattern (0 = GOLDEN, 9 = FREE) for consistent SQL sorting.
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
            val firstIdx = pool.indexOfFirst { it != 0 }
            val firstCandidates = (1..9).shuffled(random)
            val first = firstCandidates.first()
            pool.remove(first)
            pool.shuffle(random)
            val candidate = "$first${pool.joinToString("")}"
            if (candidate !in existingNumbers && candidate.length == NUMBER_LENGTH) return candidate
        }
        return "1234567890"
    }

    /**
     * Generates curated Free 10-digit Together Numbers (all distinct random digits -> FREE tier).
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
     * Generates curated premium candidate numbers across SILVER, GOLD, PLATINUM, and GOLDEN tiers.
     */
    fun generateSeedMarketplaceCatalog(): List<NumberClassification> {
        val candidates = listOf(
            // GOLDEN (9–10 matching / full-number patterns)
            "9999999999",
            "7777777778",
            "8888888808",
            "1212121212",
            "1234554321",
            "5555555550",
            // PLATINUM (7–8 matching / multiple strong groups)
            "1112223345",
            "1113333987",
            "1122334455",
            "1111111123",
            "5555555567",
            "4444202644",
            "5555555123",
            "1112224567",
            // GOLD (5–6 matching digits / strong repeated combinations)
            "9999991234",
            "7777772026",
            "2222221984",
            "3333336789",
            "8888812345",
            "6666901236",
            "9999123450",
            // SILVER (2–4 matching digits / simple repeats)
            "1123456789",
            "9000123456",
            "3141592653",
            "8080765432",
            "5000246813",
            "2220193847",
            "7070135791",
            "6661239874"
        )
        return candidates
            .map { classify(it, forcePremiumTier = false) }
            .filter { it.category != TogetherNumberCategory.FREE }
            .distinctBy { it.number }
    }

    /**
     * Complete catalog (Free + Paid Premium) for database seeding.
     */
    fun generateAllSeedCatalog(): List<NumberClassification> =
        (generateSeedNormalCatalog() + generateSeedMarketplaceCatalog()).distinctBy { it.number }

    fun formatUsd(amount: Double): String {
        val rounded = (amount * 100.0).roundToLong() / 100.0
        return String.format(java.util.Locale.US, "$%.2f", rounded)
    }

    fun formatUsdOrFree(amount: Double, category: TogetherNumberCategory): String =
        if (category == TogetherNumberCategory.FREE || amount <= 0.0) "FREE"
        else formatUsd(amount)
}
