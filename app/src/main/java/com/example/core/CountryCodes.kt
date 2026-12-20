package com.example.core

import java.util.Locale

data class CountryDialCode(
    val name: String,
    val iso: String,
    val dialCode: String,
    val flag: String,
    val displayCode: String = iso
)

data class ParsedQualifiedTogetherNumber(
    val countryIso: String,
    val dialCode: String,
    val digits: String,
    val registryKey: String,
    val formattedDisplay: String
)

object CountryCodes {
    val all: List<CountryDialCode> = listOf(
        CountryDialCode("Pakistan", "PK", "+92", "🇵🇰", "PK"),
        CountryDialCode("United Kingdom", "GB", "+44", "🇬🇧", "UK"),
        CountryDialCode("United States / Canada", "US", "+1", "🇺🇸", "US"),
        CountryDialCode("Saudi Arabia", "SA", "+966", "🇸🇦", "SA"),
        CountryDialCode("United Arab Emirates", "AE", "+971", "🇦🇪", "AE"),
        CountryDialCode("India", "IN", "+91", "🇮🇳", "IN"),
        CountryDialCode("Turkey", "TR", "+90", "🇹🇷", "TR"),
        CountryDialCode("Germany", "DE", "+49", "🇩🇪", "DE"),
        CountryDialCode("France", "FR", "+33", "🇫🇷", "FR"),
        CountryDialCode("Australia", "AU", "+61", "🇦🇺", "AU"),
        CountryDialCode("Qatar", "QA", "+974", "🇶🇦", "QA"),
        CountryDialCode("Kuwait", "KW", "+965", "🇰🇼", "KW"),
        CountryDialCode("Oman", "OM", "+968", "🇴🇲", "OM"),
        CountryDialCode("Bahrain", "BH", "+973", "🇧🇭", "BH"),
        CountryDialCode("Malaysia", "MY", "+60", "🇲🇾", "MY"),
        CountryDialCode("Singapore", "SG", "+65", "🇸🇬", "SG"),
        CountryDialCode("Indonesia", "ID", "+62", "🇮🇩", "ID"),
        CountryDialCode("Bangladesh", "BD", "+880", "🇧🇩", "BD"),
        CountryDialCode("China", "CN", "+86", "🇨🇳", "CN"),
        CountryDialCode("Japan", "JP", "+81", "🇯🇵", "JP"),
        CountryDialCode("South Korea", "KR", "+82", "🇰🇷", "KR"),
        CountryDialCode("Italy", "IT", "+39", "🇮🇹", "IT"),
        CountryDialCode("Spain", "ES", "+34", "🇪🇸", "ES"),
        CountryDialCode("Netherlands", "NL", "+31", "🇳🇱", "NL"),
        CountryDialCode("Sweden", "SE", "+46", "🇸🇪", "SE"),
        CountryDialCode("Norway", "NO", "+47", "🇳🇴", "NO"),
        CountryDialCode("Switzerland", "CH", "+41", "🇨🇭", "CH"),
        CountryDialCode("Ireland", "IE", "+353", "🇮🇪", "IE"),
        CountryDialCode("Belgium", "BE", "+32", "🇧🇪", "BE"),
        CountryDialCode("Austria", "AT", "+43", "🇦🇹", "AT"),
        CountryDialCode("Poland", "PL", "+48", "🇵🇱", "PL"),
        CountryDialCode("Russia", "RU", "+7", "🇷🇺", "RU"),
        CountryDialCode("Brazil", "BR", "+55", "🇧🇷", "BR"),
        CountryDialCode("Mexico", "MX", "+52", "🇲🇽", "MX"),
        CountryDialCode("Argentina", "AR", "+54", "🇦🇷", "AR"),
        CountryDialCode("South Africa", "ZA", "+27", "🇿🇦", "ZA"),
        CountryDialCode("Nigeria", "NG", "+234", "🇳🇬", "NG"),
        CountryDialCode("Egypt", "EG", "+20", "🇪🇬", "EG"),
        CountryDialCode("Morocco", "MA", "+212", "🇲🇦", "MA"),
        CountryDialCode("Kenya", "KE", "+254", "🇰🇪", "KE"),
        CountryDialCode("Philippines", "PH", "+63", "🇵🇭", "PH"),
        CountryDialCode("Thailand", "TH", "+66", "🇹🇭", "TH"),
        CountryDialCode("Vietnam", "VN", "+84", "🇻🇳", "VN"),
        CountryDialCode("New Zealand", "NZ", "+64", "🇳🇿", "NZ"),
        CountryDialCode("Afghanistan", "AF", "+93", "🇦🇫", "AF"),
        CountryDialCode("Iran", "IR", "+98", "🇮🇷", "IR"),
        CountryDialCode("Iraq", "IQ", "+964", "🇮🇶", "IQ"),
        CountryDialCode("Jordan", "JO", "+962", "🇯🇴", "JO"),
        CountryDialCode("Lebanon", "LB", "+961", "🇱🇧", "LB"),
        CountryDialCode("Sri Lanka", "LK", "+94", "🇱🇰", "LK"),
        CountryDialCode("Nepal", "NP", "+977", "🇳🇵", "NP")
    )

    val defaultCountry: CountryDialCode = all.first() // Pakistan PK +92

    fun normalizeIso(raw: String?): String {
        val clean = raw?.trim()?.uppercase(Locale.US).orEmpty()
        return when (clean) {
            "UK" -> "GB"
            "" -> defaultCountry.iso
            else -> clean
        }
    }

    fun displayCodeForIso(iso: String?): String {
        val norm = normalizeIso(iso)
        return findByIso(norm)?.displayCode ?: norm
    }

    fun findByIso(iso: String?): CountryDialCode? {
        val norm = normalizeIso(iso)
        return all.firstOrNull { it.iso.equals(norm, ignoreCase = true) || it.displayCode.equals(norm, ignoreCase = true) }
    }

    fun findByDialCode(dialCode: String?): CountryDialCode? {
        val raw = dialCode?.trim().orEmpty()
        if (raw.isBlank()) return null
        val normalized = if (raw.startsWith("+")) raw else "+$raw"
        return all.firstOrNull { it.dialCode == normalized }
    }

    fun findByIsoOrDial(iso: String?, dialCode: String?): CountryDialCode {
        if (!iso.isNullOrBlank()) {
            findByIso(iso)?.let { return it }
        }
        if (!dialCode.isNullOrBlank()) {
            findByDialCode(dialCode)?.let { return it }
        }
        return defaultCountry
    }

    /**
     * Canonical Firestore / Room composite registry key ensuring PK +92 | 1112223333 and
     * UK +44 | 1112223333 are distinct, collision-free global identities.
     */
    fun buildRegistryKey(countryIso: String, rawNumber: String): String {
        val iso = normalizeIso(countryIso)
        val digits = normalizeDigits(rawNumber)
        return "${iso}_$digits"
    }

    /**
     * Formats a country-qualified Together Number, e.g. `PK +92 | 1112223333` or `UK +44 | 1112223333`.
     */
    fun formatQualified(
        countryIso: String,
        dialCode: String,
        rawNumber: String,
        includeFlag: Boolean = false
    ): String {
        val country = findByIsoOrDial(countryIso, dialCode)
        val digits = normalizeDigits(rawNumber)
        val prefix = if (includeFlag) {
            "${country.flag} ${country.displayCode} ${country.dialCode}"
        } else {
            "${country.displayCode} ${country.dialCode}"
        }
        return "$prefix | $digits"
    }

    /**
     * Parses a user-entered country-qualified Together Number like:
     *  - `PK +92 | 1112223333`
     *  - `UK +44 | 1112223333`
     *  - `PK_1112223333`
     *  - `GB_1112223333`
     */
    fun parseQualifiedInput(raw: String): ParsedQualifiedTogetherNumber? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null

        // Pattern: PK_1112223333 or GB_0000000000
        val underscoreMatch = Regex("^([A-Za-z]{2})_([0-9]{10})$").matchEntire(trimmed)
        if (underscoreMatch != null) {
            val country = findByIso(underscoreMatch.groupValues[1]) ?: return null
            val digits = underscoreMatch.groupValues[2]
            return ParsedQualifiedTogetherNumber(
                countryIso = country.iso,
                dialCode = country.dialCode,
                digits = digits,
                registryKey = buildRegistryKey(country.iso, digits),
                formattedDisplay = formatQualified(country.iso, country.dialCode, digits)
            )
        }

        // Pattern: PK +92 | 1112223333 or UK +44 1112223333
        val pipeMatch = Regex("^([A-Za-z]{2})\\s*(\\+[0-9]{1,4})\\s*[|\\s]\\s*([0-9\\s\\-]{10,14})$").matchEntire(trimmed)
        if (pipeMatch != null) {
            val country = findByIsoOrDial(pipeMatch.groupValues[1], pipeMatch.groupValues[2])
            val digits = normalizeDigits(pipeMatch.groupValues[3])
            if (digits.length == 10) {
                return ParsedQualifiedTogetherNumber(
                    countryIso = country.iso,
                    dialCode = country.dialCode,
                    digits = digits,
                    registryKey = buildRegistryKey(country.iso, digits),
                    formattedDisplay = formatQualified(country.iso, country.dialCode, digits)
                )
            }
        }
        return null
    }

    fun normalizeDigits(raw: String): String = raw.filter { it.isDigit() }

    fun toE164(countryCode: String, nationalNumber: String): String {
        val cc = if (countryCode.startsWith("+")) countryCode else "+$countryCode"
        val digits = normalizeDigits(nationalNumber).trimStart('0')
        return if (digits.isBlank()) "" else "$cc$digits"
    }

    fun maskE164(e164: String, countryCode: String): String {
        if (e164.length < 6) return e164
        val tail = e164.takeLast(4)
        return "$countryCode ••• $tail"
    }
}
