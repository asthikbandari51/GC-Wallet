package com.giftvault.app.core.nfc

import com.giftvault.app.domain.model.CardNetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmvTlvParserTest {

    private fun tlv(tagHex: String, valueHex: String): String {
        val byteLen = valueHex.length / 2
        val lenHex = byteLen.toString(16).padStart(2, '0').uppercase()
        return tagHex + lenHex + valueHex
    }

    @Test
    fun parsePpseDirectory_extractsRuPayAndVisaAids() {
        val rupayDir = tlv("61", tlv("4F", "A0000005241010") + tlv("50", EmvTlvParser.bytesToHex("RuPay".toByteArray(Charsets.US_ASCII))) + tlv("87", "01"))
        val visaDir = tlv("61", tlv("4F", "A0000000031010") + tlv("50", EmvTlvParser.bytesToHex("VISA".toByteArray(Charsets.US_ASCII))) + tlv("87", "02"))
        val fci = tlv("6F", tlv("84", "325041592E5359532E4444463031") + tlv("A5", tlv("BF0C", rupayDir + visaDir)))
        val ppse = EmvTlvParser.hexToBytes(fci + "9000")

        val apps = EmvTlvParser.parsePpseDirectory(ppse)
        assertEquals(2, apps.size)
        assertEquals("A0000005241010", EmvTlvParser.bytesToHex(apps[0].aid))
        assertEquals("RuPay", apps[0].label)
        assertEquals("A0000000031010", EmvTlvParser.bytesToHex(apps[1].aid))
        assertEquals("VISA", apps[1].label)
    }

    @Test
    fun buildGpoApdu_populatesRequestedPdolTags() {
        // PDOL (9F38): 9F66 len 4, 9F1A len 2
        val pdol = tlv("9F38", "9F66049F1A02")
        val selectHex = tlv("6F", tlv("84", "A0000005241010") + tlv("A5", pdol)) + "9000"
        val gpo = EmvTlvParser.buildGpoApdu(EmvTlvParser.hexToBytes(selectHex))

        assertEquals(0x80.toByte(), gpo[0])
        assertEquals(0xA8.toByte(), gpo[1])
        // Data field starts with Tag 83 len 06 (4 + 2 bytes of PDOL values)
        assertEquals(0x83.toByte(), gpo[5])
        assertEquals(6, gpo[6].toInt())
        assertTrue(gpo.size == 14)
    }

    @Test
    fun parseAflAndExtractCardDetails_handlesTag5AAnd5F24And5F20() {
        // GPO Format 2 (Tag 77) with AFL (Tag 94): SFI 2, Rec 1..2 -> 0x10 0x01 0x02 0x00
        val gpo = EmvTlvParser.hexToBytes(tlv("77", tlv("94", "10010200")) + "9000")
        val afl = EmvTlvParser.parseAflFromGpo(gpo)
        assertEquals(1, afl.size)
        assertEquals(2, afl[0].sfi)
        assertEquals(1, afl[0].firstRecord)
        assertEquals(2, afl[0].lastRecord)

        // Record containing Tag 70 -> 5A (RuPay 6070941234567890), 5F24 (281231), 5F20 ("ASTHIK BANDARI")
        val nameHex = EmvTlvParser.bytesToHex("ASTHIK BANDARI".toByteArray(Charsets.US_ASCII))
        val recHex = tlv("70", tlv("5A", "6070941234567890") + tlv("5F24", "281231") + tlv("5F20", nameHex)) + "9000"
        val extracted = EmvTlvParser.extractCardDetails(
            tlvBlobs = listOf(EmvTlvParser.hexToBytes(recHex)),
            fallbackNetwork = CardNetwork.VISA,
            appLabelHint = "RuPay Platinum"
        )
        assertNotNull(extracted)
        assertEquals("6070941234567890", extracted!!.pan)
        assertEquals("7890", extracted.lastFourDigits)
        assertEquals("12", extracted.expiryMonth)
        assertEquals("2028", extracted.expiryYear)
        assertEquals(CardNetwork.RUPAY, extracted.network)
        assertEquals("ASTHIK BANDARI", extracted.cardholderName)
    }

    @Test
    fun extractCardDetails_handlesTrack2Tag57() {
        // Track 2: 4532123456789012 D 2905 ...
        val recHex = tlv("70", tlv("57", "4532123456789012D2905201123456789F")) + "9000"
        val extracted = EmvTlvParser.extractCardDetails(listOf(EmvTlvParser.hexToBytes(recHex)), CardNetwork.RUPAY)
        assertNotNull(extracted)
        assertEquals("4532123456789012", extracted!!.pan)
        assertEquals("05", extracted.expiryMonth)
        assertEquals("2029", extracted.expiryYear)
        assertEquals(CardNetwork.VISA, extracted.network)
    }
}
