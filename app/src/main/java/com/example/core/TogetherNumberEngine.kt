package com.example.core

import java.security.SecureRandom
import kotlin.math.roundToLong

/**
 * Classification tiers for the 10-digit Together Number identity system.
 *
 * Difference Count formula:
 *   diffCount = 10 - maxDigitFrequency
 *   - 0..2 -> DIAMOND
 *   - 3..4 -> PLATINUM
 *   - 5..6 -> GOLD
 *   - 7..9 -> SILVER
 * Ordinary assigned numbers without a premium listing/upgrade stay NORMAL.
 */
enum class TogetherNumberCategory(
    val displayName: String,
    val diffRangeLabel: String,
    val defaultPriceUsd: Double,
    val badgeColorHex: String,
    val playProductId: String
) {
    NORMAL("Normal", "Standard", 0.00, "#64748B", ""),
    SILVER("Silver", "Diff 7–9", 3.62, "#94A3B8", "together_num_silver"),
    GOLD("Gold", "Diff 5–6", 14.46, "#F59E0B", "together_num_gold"),
    PLATINUM("Platinum", "Diff 3–4", 54.23, "#38BDF8", "together_num_platinum"),
    DIAMOND("Diamond", "Diff 0–2", 180.77, "#C084FC", "together_num_diamond");

    companion object {
        fun fromNameOrNormal(raw: String?): TogetherNumberCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NORMAL
    }
}

data class NumberClassification(
    val number: String,
    val maxDigitFrequency: Int,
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
     * Evaluates the exact difference count:
     *   diffCount = 10 - max frequency of any single digit (0..9)
     *
     * When [asMarketplaceListing] is false and the number has no standout pattern
     * (all digits nearly unique, diffCount >= 8 and no sequence/palindrome), it can
     * be tagged NORMAL for standard free registration.
     */
    fun classify(rawNumber: String, forcePremiumTier: Boolean = true): NumberClassification {
        val digits = normalizeDigits(rawNumber)
        require(digits.length == NUMBER_LENGTH) {
            "Together Number must contain exactly $NUMBER_LENGTH digits."
        }
        val freq = IntArray(10)
        for (ch in digits) {
            freq[ch - '0']++
        }
        val maxFreq = freq.maxOrNull() ?: 1
        val diffCount = (NUMBER_LENGTH - maxFreq).coerceIn(0, 9)

        val tier = when (diffCount) {
            in 0..2 -> TogetherNumberCategory.DIAMOND
            in 3..4 -> TogetherNumberCategory.PLATINUM
            in 5..6 -> TogetherNumberCategory.GOLD
            in 7..9 -> if (forcePremiumTier || hasMemorablePattern(digits)) {
                TogetherNumberCategory.SILVER
            } else {
                TogetherNumberCategory.NORMAL
            }
            else -> TogetherNumberCategory.NORMAL
        }

        val pattern = describePattern(digits, maxFreq, diffCount)
        return NumberClassification(
            number = digits,
            maxDigitFrequency = maxFreq,
            differenceCount = diffCount,
            category = tier,
            patternLabel = pattern,
            defaultPriceUsd = tier.defaultPriceUsd
        )
    }

    fun computeDifferenceCount(rawNumber: String): Int {
        val digits = normalizeDigits(rawNumber)
        if (digits.length != NUMBER_LENGTH) return -1
        val freq = IntArray(10)
        digits.forEach { freq[it - '0']++ }
        return NUMBER_LENGTH - (freq.maxOrNull() ?: 1)
    }

    private fun hasMemorablePattern(digits: String): Boolean {
        if (digits == digits.reversed()) return true
        val repeatingRun = Regex("(\\d)\\1{2,}").containsMatchIn(digits)
        if (repeatingRun) return true
        val pairEnding = digits.takeLast(4).let { it[0] == it[2] && it[1] == it[3] }
        if (pairEnding) return true
        return false
    }

    private fun describePattern(digits: String, maxFreq: Int, diffCount: Int): String = when {
        digits.toSet().size == 1 -> "Royal Solid (All Same)"
        digits == digits.reversed() -> "Palindrome • Diff $diffCount"
        diffCount <= 2 -> "Ultra Rare (${maxFreq}x digit)"
        diffCount <= 4 -> "VIP Repeat (${maxFreq}x digit)"
        diffCount <= 6 -> "Lucky Repeat (${maxFreq}x digit)"
        Regex("(\\d)\\1{2,}").containsMatchIn(digits) -> "Triple Run • Diff $diffCount"
        else -> "Standard • Diff $diffCount"
    }

    /**
     * Deterministically generates a valid 10-digit NORMAL Together Number for registration
     * while avoiding collisions with [existingNumbers].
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
            if (candidate !in existingNumbers && computeDifferenceCount(candidate) >= 6) {
                return candidate
            }
        }
        repeat(50) {
            val first = random.nextInt(9) + 1
            val rest = buildString {
                repeat(NUMBER_LENGTH - 1) { append(random.nextInt(10)) }
            }
            val candidate = "$first$rest"
            if (candidate !in existingNumbers) return candidate
        }
        return "${random.nextInt(9) + 1}${System.currentTimeMillis().toString().takeLast(9)}"
    }

    /**
     * Generates curated Free NORMAL 10-digit Together Numbers for initial backend catalog seeding.
     * Every number is verified via [classify] with forcePremiumTier = false so only true NORMAL
     * numbers (diffCount >= 7, no standout premium pattern) enter the Free pool.
     */
    fun generateSeedNormalCatalog(): List<NumberClassification> {
        val candidates = listOf(
            "1234567890",
            "1029384756",
            "2143658709",
            "2468135790",
            "2718281828",
            "3049586712",
            "3152637489",
            "3489120657",
            "3692581470",
            "4128937506",
            "4268139570",
            "4581920367",
            "4815162342",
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
            .filter { it.category == TogetherNumberCategory.NORMAL }
            .distinctBy { it.number }
    }

    /**
     * Generates curated premium candidate numbers across tiers strictly for backend/admin
     * catalog seeding (real purchases are ALWAYS verified server-side via Cloud Functions).
     */
    fun generateSeedMarketplaceCatalog(): List<NumberClassification> {
        val candidates = listOf(
            // Diamond (diff 0..2)
            "9999999999",
            "7777777778",
            "8888888808",
            "1111111123",
            "5555555567",
            "4444202644",
            // Platinum (diff 3..4)
            "5555555123",
            "9999991234",
            "7777772026",
            "2222221984",
            "3333336789",
            "6666664509",
            // Gold (diff 5..6)
            "8888812345",
            "6666901236",
            "1111234567",
            "7777024689",
            "9999123450",
            "5555192837",
            "4444135790",
            // Silver (diff 7..9)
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
            .map { classify(it, forcePremiumTier = true) }
            .distinctBy { it.number }
    }

    /**
     * Complete catalog (Free Normal + Paid Premium) for database seeding.
     */
    fun generateAllSeedCatalog(): List<NumberClassification> =
        (generateSeedNormalCatalog() + generateSeedMarketplaceCatalog()).distinctBy { it.number }

    fun formatUsd(amount: Double): String {
        val rounded = (amount * 100.0).roundToLong() / 100.0
        return String.format(java.util.Locale.US, "$%.2f", rounded)
    }

    fun formatUsdOrFree(amount: Double, category: TogetherNumberCategory): String =
        if (category == TogetherNumberCategory.NORMAL || amount <= 0.0) "FREE"
        else formatUsd(amount)
}
