package com.portaloneagency.portaldrop.automation

object OtpExtractor {
    private val keywordRegex = Regex(
        """\b(code|otp|verification|verify|passcode|pin|login|sign[- ]?in|security|2fa|two[- ]?factor|one[- ]?time|authentication)\b""",
        RegexOption.IGNORE_CASE
    )
    private val currencyOrPhoneBefore = Regex("""(\$|€|£|\+\d|\(\d{3}\))""")
    private val codeRegex = Regex("""(?<![\d$€£+\-])(\d{3}[\s\-]\d{3}|\d{4,8})(?![\d\-])""")

    fun extract(title: String?, body: String?): String? {
        val combined = listOfNotNull(title, body).joinToString(" ").trim()
        if (combined.isEmpty()) return null
        if (!keywordRegex.containsMatchIn(combined)) return null

        val matches = codeRegex.findAll(combined).toList()
        for (match in matches) {
            val raw = match.groupValues[1]
            val digitsOnly = raw.filter { it.isDigit() }
            if (digitsOnly.length !in 4..8) continue
            // Reject likely calendar years (1990-2039)
            if (digitsOnly.length == 4 && digitsOnly.toIntOrNull() in 1990..2039) continue
            // Reject if immediately preceded by currency/phone prefix
            val startIdx = (match.range.first - 2).coerceAtLeast(0)
            val prefix = combined.substring(startIdx, match.range.first)
            if (currencyOrPhoneBefore.containsMatchIn(prefix)) continue
            return digitsOnly
        }
        return null
    }
}
