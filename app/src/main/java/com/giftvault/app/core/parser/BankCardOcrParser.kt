package com.giftvault.app.core.parser

import com.giftvault.app.core.nfc.EmvTlvParser
import com.giftvault.app.domain.model.CardNetwork

data class BankCardOcrResult(
    val cardNumber: String = "",
    val expiryMonth: String = "",
    val expiryYear: String = "",
    val bankName: String = "",
    val network: CardNetwork? = null,
    val cardholderName: String = "",
    val confidence: Float = 0f
) {
    val isMeaningful: Boolean
        get() = cardNumber.length >= 12 || (expiryMonth.isNotBlank() && expiryYear.isNotBlank()) || bankName.isNotBlank()
}

/**
 * Pure-Kotlin offline parser extracting physical Debit/Credit card metadata from OCR text blocks.
 * Handles spaced, embossed, horizontal, and vertical-stacked 4-digit PAN layouts with Luhn validation.
 */
object BankCardOcrParser {

    private val BANK_ALIASES: List<Pair<List<String>, String>> = listOf(
        listOf("punjab national", "pnb") to "PNB",
        listOf("hdfc") to "HDFC",
        listOf("state bank of india", "sbi card", "sbi ") to "SBI",
        listOf("icici") to "ICICI",
        listOf("axis bank", "axis") to "Axis",
        listOf("kotak") to "Kotak",
        listOf("bank of baroda", "bobcard", "bob ") to "Bank of Baroda",
        listOf("indusind") to "IndusInd",
        listOf("idfc") to "IDFC First",
        listOf("yes bank") to "Yes Bank",
        listOf("federal bank") to "Federal Bank",
        listOf("canara") to "Canara Bank",
        listOf("union bank") to "Union Bank"
    )

    private val NON_NAME_WORDS = setOf(
        "VALID", "THRU", "FROM", "UNTIL", "END", "EXP", "EXPIRES", "GOOD", "DATE", "MONTH", "YEAR",
        "DEBIT", "CREDIT", "CARD", "PLATINUM", "SELECT", "SIGNATURE", "EMPIRE", "IMPERIAL", "INFINIA",
        "REGALIA", "MILLENNIA", "CORAL", "RUBYX", "SAPPHIRO", "RUPAY", "VISA", "MASTERCARD", "AMEX",
        "AMERICAN", "EXPRESS", "DINERS", "CLUB", "GLOBAL", "INTERNATIONAL", "DOMESTIC", "BANK",
        "INDIA", "LIMITED", "LTD", "PREPAID", "CORPORATE", "BUSINESS", "CONTACTLESS", "CVV", "PIN",
        "CUSTOMER", "CARE", "HELPLINE", "TOLL", "FREE", "NOT", "FOR", "ONLINE", "ELECTRONIC", "USE",
        "ONLY", "AUTHORIZED", "SIGNATURE"
    )

    fun parse(rawText: String): BankCardOcrResult {
        if (rawText.isBlank()) return BankCardOcrResult()

        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val lowerFull = rawText.lowercase()

        // 1. Detect Bank Name
        val detectedBank = BANK_ALIASES.firstOrNull { (keys, _) ->
            keys.any { k -> lowerFull.contains(k) }
        }?.second ?: ""

        // 2. Extract Card Number (horizontal candidates first, then stacked 4-digit rows)
        val pan = extractBestPan(lines) ?: ""

        // 3. Extract Expiry (MM/YY or MM/YYYY)
        val (expMonth, expYear) = extractExpiry(lines)

        // 4. Detect Network from text + BIN
        val textNetwork = when {
            lowerFull.contains("rupay") -> CardNetwork.RUPAY
            lowerFull.contains("visa") -> CardNetwork.VISA
            lowerFull.contains("mastercard") || lowerFull.contains("master card") -> CardNetwork.MASTERCARD
            lowerFull.contains("amex") || lowerFull.contains("american express") -> CardNetwork.AMEX
            lowerFull.contains("diners") -> CardNetwork.DINERS
            else -> null
        }
        val detectedNetwork = if (pan.length >= 4) {
            EmvTlvParser.inferNetwork(pan, textNetwork?.displayName ?: "", textNetwork ?: CardNetwork.RUPAY)
        } else {
            textNetwork
        }

        // 5. Extract Cardholder Name
        val holderName = extractCardholderName(lines, pan)

        var score = 0f
        if (pan.length in 13..19) score += if (isValidLuhn(pan)) 0.65f else 0.45f
        if (expMonth.isNotBlank() && expYear.isNotBlank()) score += 0.2f
        if (detectedBank.isNotBlank() || detectedNetwork != null) score += 0.1f
        if (holderName.isNotBlank()) score += 0.05f

        return BankCardOcrResult(
            cardNumber = pan,
            expiryMonth = expMonth,
            expiryYear = expYear,
            bankName = detectedBank,
            network = detectedNetwork,
            cardholderName = holderName,
            confidence = score.coerceIn(0f, 1f)
        )
    }

    fun healNumericLine(line: String): String {
        val sb = StringBuilder(line.length)
        for (ch in line) {
            val mapped = when (ch) {
                'O', 'o', 'Q', 'D' -> '0'
                'I', 'l', '|', '!' -> '1'
                'Z' -> '2'
                'S' -> '5'
                'G' -> '6'
                'B' -> '8'
                in '0'..'9' -> ch
                else -> ' '
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    private fun extractBestPan(lines: List<String>): String? {
        val candidates = mutableListOf<String>()

        // Pass A: Single line containing 13..19 digits (once spaces/hyphens/emboss-noise stripped)
        for (line in lines) {
            val digitRatio = line.count { it.isDigit() || it == ' ' || it == '-' }.toFloat() / line.length.coerceAtLeast(1)
            val source = if (digitRatio >= 0.65f) healNumericLine(line) else line
            val pureDigits = source.filter { it.isDigit() }
            if (pureDigits.length in 13..19 && !looksLikeDateOrPhone(line)) {
                candidates.add(pureDigits)
            }
            // Also check regex chunks like "4532 1234 5678 9012" inside mixed lines
            Regex("(?:\\d[\\s\\-]?){13,19}").findAll(source).forEach { m ->
                val d = m.value.filter { it.isDigit() }
                if (d.length in 13..19) candidates.add(d)
            }
        }

        // Pass B: Vertical / 2x8 or 4x4 stacked 4-digit groups across adjacent lines
        val fourDigitGroups = mutableListOf<String>()
        for (line in lines) {
            val healed = healNumericLine(line).trim()
            val tokens = healed.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.all { it.length == 4 && it.all { c -> c.isDigit() } }) {
                fourDigitGroups.addAll(tokens)
            } else {
                val digitsOnly = healed.filter { it.isDigit() }
                if (digitsOnly.length == 4 && line.length <= 6 && !digitsOnly.startsWith("20")) {
                    fourDigitGroups.add(digitsOnly)
                }
            }
        }
        if (fourDigitGroups.size >= 4) {
            for (i in 0..(fourDigitGroups.size - 4)) {
                val joined = fourDigitGroups.subList(i, i + 4).joinToString("")
                if (joined.length == 16) candidates.add(joined)
            }
        }

        // Prefer Luhn-valid 16/15-digit PANs first
        val unique = candidates.distinct()
        return unique.firstOrNull { it.length in 15..16 && isValidLuhn(it) }
            ?: unique.firstOrNull { isValidLuhn(it) }
            ?: unique.firstOrNull { it.length == 16 }
            ?: unique.firstOrNull()
    }

    private fun looksLikeDateOrPhone(line: String): Boolean {
        val lower = line.lowercase()
        return lower.contains("toll") || lower.contains("1800") || lower.contains("+91")
    }

    private fun extractExpiry(lines: List<String>): Pair<String, String> {
        val expiryRegex = Regex("\\b(0[1-9]|1[0-2])\\s*[/\\-]\\s*(?:20)?(\\d{2})\\b")
        // Prioritize lines explicitly mentioning VALID / THRU / EXP
        val prioritized = lines.sortedByDescending { line ->
            val l = line.lowercase()
            when {
                l.contains("valid") || l.contains("thru") || l.contains("exp") -> 2
                else -> 0
            }
        }
        val matches = mutableListOf<Pair<String, String>>()
        for (line in prioritized) {
            for (m in expiryRegex.findAll(line)) {
                val mm = m.groupValues[1]
                val yy = m.groupValues[2]
                val yrInt = yy.toIntOrNull() ?: continue
                if (yrInt in 20..49) {
                    val lower = line.lowercase()
                    val pair = mm to "20$yy"
                    if (lower.contains("thru") || lower.contains("exp")) {
                        return pair
                    }
                    matches.add(pair)
                }
            }
        }
        // If both VALID FROM and VALID THRU appeared on one line (e.g. 05/24 05/29), pick the latest year
        return matches.maxByOrNull { it.second.toIntOrNull() ?: 0 } ?: ("" to "")
    }

    private fun extractCardholderName(lines: List<String>, pan: String): String {
        val last4 = pan.takeLast(4)
        for (line in lines.reversed()) {
            if (line.length !in 5..32) continue
            if (line.any { it.isDigit() }) continue
            if (last4.isNotBlank() && line.contains(last4)) continue

            val words = line.split(Regex("\\s+")).filter { it.length >= 2 && it.all { c -> c.isLetter() || c == '.' } }
            if (words.size in 2..4) {
                val upperWords = words.map { it.uppercase().trimEnd('.') }
                if (upperWords.none { it in NON_NAME_WORDS }) {
                    return upperWords.joinToString(" ") { w ->
                        w.lowercase().replaceFirstChar { it.uppercase() }
                    }
                }
            }
        }
        return ""
    }

    fun isValidLuhn(number: String): Boolean {
        if (number.length < 13 || !number.all { it.isDigit() }) return false
        var sum = 0
        var alternate = false
        for (i in number.length - 1 downTo 0) {
            var n = number[i] - '0'
            if (alternate) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            alternate = !alternate
        }
        return sum % 10 == 0
    }
}
