package com.giftvault.app.core.nfc

import android.app.Activity
import android.content.Context
import android.nfc.NfcAdapter
import android.nfc.tech.IsoDep
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.giftvault.app.domain.model.CardNetwork

data class NfcReadCardResult(
    val pan: String,
    val lastFourDigits: String,
    val maskedPan: String,
    val expiryMonth: String,
    val expiryYear: String,
    val network: CardNetwork,
    val cardholderName: String = "",
    val applicationLabel: String = ""
)

class NfcCardReader(private val context: Context) {

    private val nfcAdapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(context)
    private val mainHandler = Handler(Looper.getMainLooper())

    val isNfcSupported: Boolean
        get() = nfcAdapter != null

    val isNfcEnabled: Boolean
        get() = nfcAdapter?.isEnabled == true

    private fun postError(onError: (String) -> Unit, message: String) {
        mainHandler.post { onError(message) }
    }

    private fun postSuccess(onCardRead: (NfcReadCardResult) -> Unit, result: NfcReadCardResult) {
        mainHandler.post { onCardRead(result) }
    }

    fun startReaderMode(
        activity: Activity,
        onCardRead: (NfcReadCardResult) -> Unit,
        onError: (String) -> Unit
    ) {
        val adapter = nfcAdapter
        if (adapter == null) {
            postError(onError, "NFC is not supported on this device.")
            return
        }
        if (!adapter.isEnabled) {
            postError(onError, "NFC is turned off. Please enable NFC in system settings.")
            return
        }

        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
            NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS

        val options = Bundle().apply {
            putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 300)
        }

        adapter.enableReaderMode(activity, { tag ->
            var isoDep: IsoDep? = null
            try {
                isoDep = IsoDep.get(tag)
                if (isoDep != null) {
                    isoDep.connect()
                    isoDep.timeout = 5000
                    val result = parseEmvCard(isoDep)
                    if (result != null) {
                        postSuccess(onCardRead, result)
                    } else {
                        postError(
                            onError,
                            "Card detected, but contactless EMV records were locked or unread. Hold flat against the NFC antenna for 2 seconds."
                        )
                    }
                } else {
                    postError(onError, "Unsupported contactless tag. Ensure it is an EMV chip card.")
                }
            } catch (e: Exception) {
                postError(onError, "Contactless read interrupted (${e.localizedMessage ?: "moved too fast"}). Keep card still and tap again.")
            } finally {
                try {
                    isoDep?.close()
                } catch (_: Exception) {
                }
            }
        }, flags, options)
    }

    fun stopReaderMode(activity: Activity) {
        try {
            nfcAdapter?.disableReaderMode(activity)
        } catch (_: Exception) {
        }
    }

    private fun transceiveRobust(isoDep: IsoDep, command: ByteArray): ByteArray? {
        return try {
            val resp = isoDep.transceive(command)
            if (resp.size >= 2) {
                val sw1 = resp[resp.size - 2].toInt() and 0xFF
                val sw2 = resp[resp.size - 1].toInt() and 0xFF
                when {
                    // Case: 61 XX -> GET RESPONSE
                    sw1 == 0x61 -> isoDep.transceive(EmvTlvParser.buildGetResponseApdu(sw2))
                    // Case: 6C XX -> Wrong Le length, resend with exact XX
                    sw1 == 0x6C && command.size >= 5 -> {
                        val fixed = command.copyOf()
                        fixed[fixed.size - 1] = sw2.toByte()
                        isoDep.transceive(fixed)
                    }
                    else -> resp
                }
            } else resp
        } catch (_: Exception) {
            null
        }
    }

    private fun parseEmvCard(isoDep: IsoDep): NfcReadCardResult? {
        // Step 1: Discover AIDs dynamically via PPSE (2PAY.SYS.DDF01)
        val candidates = mutableListOf<Triple<ByteArray, CardNetwork, String>>()
        val seenAids = HashSet<String>()

        val ppseResp = transceiveRobust(isoDep, EmvTlvParser.buildSelectApdu(EmvTlvParser.PPSE_AID))
        if (ppseResp != null && EmvTlvParser.isSuccessSw(ppseResp)) {
            EmvTlvParser.parsePpseDirectory(ppseResp).forEach { entry ->
                val hex = EmvTlvParser.bytesToHex(entry.aid)
                if (seenAids.add(hex)) {
                    val net = EmvTlvParser.inferNetworkFromAid(entry.aid, entry.label)
                    candidates.add(Triple(entry.aid, net, entry.label.orEmpty()))
                }
            }
        }

        // Append fallback regional AIDs (RuPay, Visa, Mastercard, Amex, Diners)
        EmvTlvParser.FALLBACK_AIDS.forEach { (aid, net) ->
            val hex = EmvTlvParser.bytesToHex(aid)
            if (seenAids.add(hex)) {
                candidates.add(Triple(aid, net, ""))
            }
        }

        // Step 2: Select each candidate AID, issue GPO (with PDOL), and scan AFL + fallback SFIs
        for ((aid, network, labelHint) in candidates) {
            val selectResp = transceiveRobust(isoDep, EmvTlvParser.buildSelectApdu(aid))
                ?: continue
            if (!EmvTlvParser.isSuccessSw(selectResp)) continue

            val collectedBlobs = mutableListOf<ByteArray>(selectResp)
            val gpoResp = transceiveRobust(isoDep, EmvTlvParser.buildGpoApdu(selectResp))
            val aflEntries = if (gpoResp != null && EmvTlvParser.isSuccessSw(gpoResp)) {
                collectedBlobs.add(gpoResp)
                EmvTlvParser.parseAflFromGpo(gpoResp)
            } else {
                emptyList()
            }

            // Read exact AFL records first
            for (afl in aflEntries) {
                for (rec in afl.firstRecord..afl.lastRecord) {
                    val recResp = transceiveRobust(isoDep, EmvTlvParser.buildReadRecordApdu(afl.sfi, rec))
                    if (recResp != null && EmvTlvParser.isSuccessSw(recResp)) {
                        collectedBlobs.add(recResp)
                        EmvTlvParser.extractCardDetails(collectedBlobs, network, labelHint)?.let {
                            return it.toPublicResult()
                        }
                    }
                }
            }

            // Fallback brute-read SFI 1..6, Records 1..5 if AFL was absent or obscured
            for (sfi in 1..6) {
                for (rec in 1..5) {
                    val recResp = transceiveRobust(isoDep, EmvTlvParser.buildReadRecordApdu(sfi, rec))
                    if (recResp != null && EmvTlvParser.isSuccessSw(recResp)) {
                        collectedBlobs.add(recResp)
                        EmvTlvParser.extractCardDetails(collectedBlobs, network, labelHint)?.let {
                            return it.toPublicResult()
                        }
                    }
                }
            }

            // Final pass across accumulated TLV blobs from this AID
            EmvTlvParser.extractCardDetails(collectedBlobs, network, labelHint)?.let {
                return it.toPublicResult()
            }
        }
        return null
    }

    private fun EmvTlvParser.EmvExtractedCard.toPublicResult(): NfcReadCardResult {
        return NfcReadCardResult(
            pan = pan,
            lastFourDigits = lastFourDigits,
            maskedPan = maskedPan,
            expiryMonth = expiryMonth,
            expiryYear = expiryYear,
            network = network,
            cardholderName = cardholderName,
            applicationLabel = applicationLabel
        )
    }
}
