package com.example.core

data class CountryDialCode(
    val name: String,
    val iso: String,
    val dialCode: String,
    val flag: String
)

object CountryCodes {
    val all: List<CountryDialCode> = listOf(
        CountryDialCode("United States / Canada", "US", "+1", "🇺🇸"),
        CountryDialCode("United Kingdom", "GB", "+44", "🇬🇧"),
        CountryDialCode("Pakistan", "PK", "+92", "🇵🇰"),
        CountryDialCode("India", "IN", "+91", "🇮🇳"),
        CountryDialCode("Japan", "JP", "+81", "🇯🇵"),
        CountryDialCode("Germany", "DE", "+49", "🇩🇪"),
        CountryDialCode("France", "FR", "+33", "🇫🇷"),
        CountryDialCode("Australia", "AU", "+61", "🇦🇺"),
        CountryDialCode("Brazil", "BR", "+55", "🇧🇷"),
        CountryDialCode("South Korea", "KR", "+82", "🇰🇷"),
        CountryDialCode("United Arab Emirates", "AE", "+971", "🇦🇪"),
        CountryDialCode("Singapore", "SG", "+65", "🇸🇬"),
        CountryDialCode("Nigeria", "NG", "+234", "🇳🇬"),
        CountryDialCode("Mexico", "MX", "+52", "🇲🇽"),
        CountryDialCode("Spain", "ES", "+34", "🇪🇸"),
        CountryDialCode("Italy", "IT", "+39", "🇮🇹"),
        CountryDialCode("Netherlands", "NL", "+31", "🇳🇱"),
        CountryDialCode("Sweden", "SE", "+46", "🇸🇪"),
        CountryDialCode("Switzerland", "CH", "+41", "🇨🇭"),
        CountryDialCode("Turkey", "TR", "+90", "🇹🇷"),
        CountryDialCode("Indonesia", "ID", "+62", "🇮🇩"),
        CountryDialCode("Philippines", "PH", "+63", "🇵🇭"),
        CountryDialCode("South Africa", "ZA", "+27", "🇿🇦"),
        CountryDialCode("Saudi Arabia", "SA", "+966", "🇸🇦"),
        CountryDialCode("Egypt", "EG", "+20", "🇪🇬")
    )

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
