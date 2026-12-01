package com.giftvault.app.core.nfc

import com.giftvault.app.domain.model.CardNetwork

/**
 * Pure-Kotlin EMV BER-TLV & APDU helper for contactless ISO-DEP (ISO 14443-4) bank cards.
 * Supports PPSE (2PAY.SYS.DDF01), PDOL construction for GET PROCESSING OPTIONS,
 * AFL (Tag 94) & Format 1 (Tag 80) record enumeration, and PAN / Expiry / Cardholder extraction.
 */
object EmvTlvParser {

    data class TlvNode(
        val tagHex: String,
        val value: ByteArray,
        val children: List<TlvNode> = emptyList()
    ) {
        val valueHex: String get() = bytesToHex(value)
    }

    data class AflEntry(
        val sfi: Int,
        val firstRecord: Int,
        val lastRecord: Int
    )

    data class PpseAppEntry(
        val aid: ByteArray,
        val label: String?,
        val priority: Int = 99
    )

    data class EmvExtractedCard(
        val pan: String,
        val lastFourDigits: String,
        val maskedPan: String,
        val expiryMonth: String,
        val expiryYear: String,
        val network: CardNetwork,
        val cardholderName: String = "",
        val applicationLabel: String = ""
    )

    // Standard Contactless AIDs sorted by regional prevalence (India: RuPay, Visa, Mastercard, Amex, Diners)
    val FALLBACK_AIDS: List<Pair<ByteArray, CardNetwork>> = listOf(
        hexToBytes("A0000005241010") to CardNetwork.RUPAY,      // RuPay Global / Credit / Debit
        hexToBytes("A0000005241011") to CardNetwork.RUPAY,      // RuPay Domestic / Classic
        hexToBytes("A0000000031010") to CardNetwork.VISA,       // Visa Credit / Debit (qVSDC)
        hexToBytes("A0000000032010") to CardNetwork.VISA,       // Visa Electron
        hexToBytes("A0000000033010") to CardNetwork.VISA,       // Visa Interlink
        hexToBytes("A0000000041010") to CardNetwork.MASTERCARD, // Mastercard Credit / Debit
        hexToBytes("A0000000043060") to CardNetwork.MASTERCARD, // Maestro
        hexToBytes("A00000002501") to CardNetwork.AMEX,         // American Express
        hexToBytes("A0000001523010") to CardNetwork.DINERS      // Diners / Discover
    )

    val PPSE_AID: ByteArray = "2PAY.SYS.DDF01".toByteArray(Charsets.US_ASCII)

    fun buildSelectApdu(aid: ByteArray): ByteArray {
        val apdu = ByteArray(6 + aid.size)
        apdu[0] = 0x00.toByte()
        apdu[1] = 0xA4.toByte()
        apdu[2] = 0x04.toByte()
        apdu[3] = 0x00.toByte()
        apdu[4] = aid.size.toByte()
        System.arraycopy(aid, 0, apdu, 5, aid.size)
        apdu[5 + aid.size] = 0x00.toByte()
        return apdu
    }

    fun buildReadRecordApdu(sfi: Int, record: Int): ByteArray {
        val p2 = ((sfi shl 3) or 4).toByte()
        return byteArrayOf(0x00.toByte(), 0xB2.toByte(), record.toByte(), p2, 0x00.toByte())
    }

    fun buildGetResponseApdu(length: Int): ByteArray {
        return byteArrayOf(0x00.toByte(), 0xC0.toByte(), 0x00.toByte(), 0x00.toByte(), length.toByte())
    }

    /**
     * Builds GET PROCESSING OPTIONS (`80 A8 00 00`) using the card's PDOL (`9F38`) if requested,
     * otherwise sends empty Tag 83 (`83 00`).
     */
    fun buildGpoApdu(selectFciBytes: ByteArray): ByteArray {
        val nodes = parseTlv(stripStatusWord(selectFciBytes))
        val pdolBytes = findTagValue(nodes, "9F38")
        val pdolPayload = if (pdolBytes != null && pdolBytes.isNotEmpty()) {
            buildPdolValues(pdolBytes)
        } else {
            ByteArray(0)
        }

        // Tag 83 + length + pdolPayload
        val cmdData = ByteArray(2 + pdolPayload.size)
        cmdData[0] = 0x83.toByte()
        cmdData[1] = pdolPayload.size.toByte()
        if (pdolPayload.isNotEmpty()) {
            System.arraycopy(pdolPayload, 0, cmdData, 2, pdolPayload.size)
        }

        val apdu = ByteArray(6 + cmdData.size)
        apdu[0] = 0x80.toByte()
        apdu[1] = 0xA8.toByte()
        apdu[2] = 0x00.toByte()
        apdu[3] = 0x00.toByte()
        apdu[4] = cmdData.size.toByte()
        System.arraycopy(cmdData, 0, apdu, 5, cmdData.size)
        apdu[5 + cmdData.size] = 0x00.toByte()
        return apdu
    }

    /**
     * Generates deterministic offline terminal values satisfying standard contactless PDOL tags
     * (TTQ `9F66`, Country `9F1A`, Currency `5F2A`, Amount `9F02`, Date `9A`, Unpredictable `9F37`).
     */
    fun buildPdolValues(pdolDescriptor: ByteArray): ByteArray {
        val out = ArrayList<Byte>()
        var idx = 0
        while (idx < pdolDescriptor.size) {
            val tagBytes = readTagBytes(pdolDescriptor, idx) ?: break
            idx += tagBytes.size
            if (idx >= pdolDescriptor.size) break
            val reqLen = pdolDescriptor[idx].toInt() and 0xFF
            idx++

            val tagHex = bytesToHex(tagBytes)
            val defaultVal: ByteArray = when (tagHex) {
                "9F66" -> hexToBytes("36004000") // qVSDC / Contactless EMV supported, offline capable
                "9F1A" -> hexToBytes("0356")     // India Country Code (0356)
                "5F2A" -> hexToBytes("0356")     // INR Currency Code (0356)
                "9F02" -> hexToBytes("000000000001")
                "9F03" -> hexToBytes("000000000000")
                "9A"   -> hexToBytes("260101")
                "9C"   -> hexToBytes("00")
                "9F37" -> hexToBytes("12345678")
                else -> ByteArray(reqLen)
            }
            for (i in 0 until reqLen) {
                out.add(if (i < defaultVal.size) defaultVal[i] else 0x00)
            }
        }
        return out.toByteArray()
    }

    fun parsePpseDirectory(ppseResponse: ByteArray): List<PpseAppEntry> {
        val nodes = parseTlv(stripStatusWord(ppseResponse))
        val apps = mutableListOf<PpseAppEntry>()

        fun visit(node: TlvNode) {
            if (node.tagHex == "61") {
                val aid = node.children.firstOrNull { it.tagHex == "4F" }?.value
                val labelBytes = node.children.firstOrNull { it.tagHex == "50" }?.value
                val prio = node.children.firstOrNull { it.tagHex == "87" }?.value?.firstOrNull()?.toInt()?.and(0x0F) ?: 99
                if (aid != null && aid.isNotEmpty()) {
                    apps.add(PpseAppEntry(aid, labelBytes?.toString(Charsets.US_ASCII)?.trim(), prio))
                }
            } else {
                node.children.forEach { visit(it) }
            }
        }
        nodes.forEach { visit(it) }
        return apps.sortedBy { it.priority }
    }

    fun parseAflFromGpo(gpoResponse: ByteArray): List<AflEntry> {
        val data = stripStatusWord(gpoResponse)
        val nodes = parseTlv(data)

        // Response Message Template Format 2 (Tag 77) contains Tag 94 (AFL)
        val aflBytes = findTagValue(nodes, "94")
            ?: run {
                // Response Message Template Format 1 (Tag 80): 2 bytes AIP + N*4 bytes AFL
                val fmt1 = findTagValue(nodes, "80")
                if (fmt1 != null && fmt1.size > 2) fmt1.copyOfRange(2, fmt1.size) else null
            }
            ?: return emptyList()

        val entries = mutableListOf<AflEntry>()
        var i = 0
        while (i + 3 < aflBytes.size) {
            val sfi = (aflBytes[i].toInt() and 0xFF) ushr 3
            val firstRec = aflBytes[i + 1].toInt() and 0xFF
            val lastRec = aflBytes[i + 2].toInt() and 0xFF
            if (sfi in 1..30 && firstRec >= 1 && lastRec >= firstRec) {
                entries.add(AflEntry(sfi = sfi, firstRecord = firstRec, lastRecord = lastRec))
            }
            i += 4
        }
        return entries
    }

    fun extractCardDetails(
        tlvBlobs: List<ByteArray>,
        fallbackNetwork: CardNetwork,
        appLabelHint: String = ""
    ): EmvExtractedCard? {
        var foundPan: String? = null
        var expiryMonth: String? = null
        var expiryYear: String? = null
        var cardholder = ""
        var appLabel = appLabelHint

        for (blob in tlvBlobs) {
            val nodes = parseTlv(stripStatusWord(blob))
            // Tag 5A: Application PAN (BCD digits, padded with trailing F)
            if (foundPan == null) {
                findTagValue(nodes, "5A")?.let { rawPan ->
                    val candidate = bytesToHex(rawPan).trimEnd('F')
                    if (candidate.length in 13..19 && candidate.all { it.isDigit() }) {
                        foundPan = candidate
                    }
                }
            }
            // Tag 57: Track 2 Equivalent Data (<PAN> 'D' <YYMM> ...)
            findTagValue(nodes, "57")?.let { track2Bytes ->
                val track2Hex = bytesToHex(track2Bytes)
                val dIdx = track2Hex.indexOf('D')
                if (dIdx >= 13) {
                    val panCandidate = track2Hex.substring(0, dIdx)
                    if (foundPan == null && panCandidate.all { it.isDigit() }) {
                        foundPan = panCandidate
                    }
                    if (expiryYear == null && dIdx + 4 < track2Hex.length) {
                        val yymm = track2Hex.substring(dIdx + 1, dIdx + 5)
                        if (yymm.all { it.isDigit() }) {
                            val yy = yymm.substring(0, 2)
                            val mm = yymm.substring(2, 4)
                            if (mm.toIntOrNull() in 1..12) {
                                expiryYear = "20$yy"
                                expiryMonth = mm
                            }
                        }
                    }
                }
            }
            // Tag 5F24: Application Expiration Date (YYMMDD BCD)
            if (expiryYear == null) {
                findTagValue(nodes, "5F24")?.let { expBytes ->
                    val expHex = bytesToHex(expBytes)
                    if (expHex.length >= 4 && expHex.substring(0, 4).all { it.isDigit() }) {
                        val yy = expHex.substring(0, 2)
                        val mm = expHex.substring(2, 4)
                        if (mm.toIntOrNull() in 1..12) {
                            expiryYear = "20$yy"
                            expiryMonth = mm
                        }
                    }
                }
            }
            // Tag 5F20: Cardholder Name
            if (cardholder.isBlank()) {
                findTagValue(nodes, "5F20")?.let { nameBytes ->
                    val raw = nameBytes.toString(Charsets.US_ASCII).replace("/", " ").trim()
                    if (raw.isNotBlank() && !raw.equals("VALUED CARDHOLDER", true)) {
                        cardholder = raw.replace(Regex("\\s+"), " ")
                    }
                }
            }
            // Tag 50 / 9F12: Application Label
            if (appLabel.isBlank()) {
                val lbl = findTagValue(nodes, "9F12") ?: findTagValue(nodes, "50")
                lbl?.toString(Charsets.US_ASCII)?.trim()?.takeIf { it.isNotBlank() }?.let { appLabel = it }
            }
        }

        val pan = foundPan ?: return null
        val network = inferNetwork(pan, appLabel, fallbackNetwork)
        val last4 = pan.takeLast(4)
        return EmvExtractedCard(
            pan = pan,
            lastFourDigits = last4,
            maskedPan = "•••• •••• •••• $last4",
            expiryMonth = expiryMonth ?: "",
            expiryYear = expiryYear ?: "",
            network = network,
            cardholderName = cardholder,
            applicationLabel = appLabel
        )
    }

    fun inferNetwork(pan: String, label: String, fallback: CardNetwork): CardNetwork {
        val lower = label.lowercase()
        return when {
            lower.contains("rupay") -> CardNetwork.RUPAY
            lower.contains("visa") -> CardNetwork.VISA
            lower.contains("master") || lower.contains("maestro") -> CardNetwork.MASTERCARD
            lower.contains("amex") || lower.contains("american") -> CardNetwork.AMEX
            lower.contains("diners") || lower.contains("discover") -> CardNetwork.DINERS
            pan.startsWith("4") -> CardNetwork.VISA
            pan.startsWith("51") || pan.startsWith("52") || pan.startsWith("53") ||
                pan.startsWith("54") || pan.startsWith("55") -> CardNetwork.MASTERCARD
            pan.take(4).toIntOrNull() in 2221..2720 -> CardNetwork.MASTERCARD
            pan.startsWith("34") || pan.startsWith("37") -> CardNetwork.AMEX
            pan.startsWith("60") || pan.startsWith("6521") || pan.startsWith("6522") ||
                pan.startsWith("81") || pan.startsWith("82") -> CardNetwork.RUPAY
            pan.startsWith("30") || pan.startsWith("36") || pan.startsWith("38") -> CardNetwork.DINERS
            else -> fallback
        }
    }

    fun inferNetworkFromAid(aid: ByteArray, label: String?): CardNetwork {
        val aidHex = bytesToHex(aid)
        val lbl = label.orEmpty().lowercase()
        return when {
            aidHex.startsWith("A000000524") || lbl.contains("rupay") -> CardNetwork.RUPAY
            aidHex.startsWith("A000000003") || lbl.contains("visa") -> CardNetwork.VISA
            aidHex.startsWith("A000000004") || lbl.contains("master") || lbl.contains("maestro") -> CardNetwork.MASTERCARD
            aidHex.startsWith("A000000025") || lbl.contains("amex") -> CardNetwork.AMEX
            aidHex.startsWith("A000000152") || lbl.contains("diners") -> CardNetwork.DINERS
            else -> CardNetwork.RUPAY
        }
    }

    fun isSuccessSw(apduResponse: ByteArray): Boolean {
        if (apduResponse.size < 2) return false
        val sw1 = apduResponse[apduResponse.size - 2].toInt() and 0xFF
        val sw2 = apduResponse[apduResponse.size - 1].toInt() and 0xFF
        return (sw1 == 0x90 && sw2 == 0x00) || sw1 == 0x62 || sw1 == 0x63
    }

    fun stripStatusWord(apduResponse: ByteArray): ByteArray {
        return if (apduResponse.size >= 2) {
            val sw1 = apduResponse[apduResponse.size - 2].toInt() and 0xFF
            if (sw1 == 0x90 || sw1 == 0x61 || sw1 == 0x62 || sw1 == 0x63 || sw1 == 0x6A || sw1 == 0x69 || sw1 == 0x67 || sw1 == 0x6C) {
                apduResponse.copyOfRange(0, apduResponse.size - 2)
            } else apduResponse
        } else apduResponse
    }

    fun parseTlv(data: ByteArray, offsetStart: Int = 0, limitEnd: Int = data.size): List<TlvNode> {
        val result = mutableListOf<TlvNode>()
        var idx = offsetStart
        while (idx < limitEnd) {
            // Skip padding bytes (0x00 or 0xFF)
            val b = data[idx].toInt() and 0xFF
            if (b == 0x00 || b == 0xFF) {
                idx++
                continue
            }

            val tagBytes = readTagBytes(data, idx, limitEnd) ?: break
            val isConstructed = (tagBytes[0].toInt() and 0x20) != 0
            idx += tagBytes.size
            if (idx >= limitEnd) break

            val lenByte = data[idx].toInt() and 0xFF
            idx++
            val length: Int = if ((lenByte and 0x80) == 0) {
                lenByte
            } else {
                val numLenBytes = lenByte and 0x7F
                if (numLenBytes == 0 || numLenBytes > 3 || idx + numLenBytes > limitEnd) break
                var acc = 0
                for (k in 0 until numLenBytes) {
                    acc = (acc shl 8) or (data[idx + k].toInt() and 0xFF)
                }
                idx += numLenBytes
                acc
            }

            if (length < 0 || idx + length > limitEnd) break
            val value = data.copyOfRange(idx, idx + length)
            val children = if (isConstructed) parseTlv(value) else emptyList()
            result.add(TlvNode(bytesToHex(tagBytes), value, children))
            idx += length
        }
        return result
    }

    private fun readTagBytes(data: ByteArray, offset: Int, limit: Int = data.size): ByteArray? {
        if (offset >= limit) return null
        val first = data[offset].toInt() and 0xFF
        if ((first and 0x1F) != 0x1F) {
            return byteArrayOf(data[offset])
        }
        val bytes = mutableListOf(data[offset])
        var i = offset + 1
        while (i < limit && bytes.size < 4) {
            val next = data[i]
            bytes.add(next)
            i++
            if ((next.toInt() and 0x80) == 0) break
        }
        return bytes.toByteArray()
    }

    fun findTagValue(nodes: List<TlvNode>, targetTagHex: String): ByteArray? {
        for (node in nodes) {
            if (node.tagHex == targetTagHex) return node.value
            if (node.children.isNotEmpty()) {
                val nested = findTagValue(node.children, targetTagHex)
                if (nested != null) return nested
            }
        }
        return null
    }

    fun bytesToHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = "0123456789ABCDEF"[v ushr 4]
            chars[i * 2 + 1] = "0123456789ABCDEF"[v and 0x0F]
        }
        return String(chars)
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "")
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            out[i] = ((Character.digit(clean[i * 2], 16) shl 4) + Character.digit(clean[i * 2 + 1], 16)).toByte()
        }
        return out
    }
}
