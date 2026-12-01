package com.giftvault.app.core.parser

import com.giftvault.app.domain.model.CardNetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BankCardOcrParserTest {

    @Test
    fun parse_horizontalVisaCardWithValidThru_extractsAllFields() {
        val sample = """
            HDFC BANK
            Regalia Gold
            4532 0150 9821 4411
            VALID THRU 09/29
            ASTHIK BANDARI
            VISA
        """.trimIndent()

        val res = BankCardOcrParser.parse(sample)
        assertEquals("4532015098214411", res.cardNumber)
        assertTrue(BankCardOcrParser.isValidLuhn(res.cardNumber))
        assertEquals("09", res.expiryMonth)
        assertEquals("2029", res.expiryYear)
        assertEquals("HDFC", res.bankName)
        assertEquals(CardNetwork.VISA, res.network)
        assertEquals("Asthik Bandari", res.cardholderName)
    }

    @Test
    fun parse_verticalStackedRuPayCardWithOcrNoise_extractsPanAndNetwork() {
        val sample = """
            Punjab National Bank
            6O7O
            9412
            3456
            7892
            EXP 11/28
            RuPay Select
        """.trimIndent()

        val res = BankCardOcrParser.parse(sample)
        assertEquals("6070941234567892", res.cardNumber)
        assertEquals("11", res.expiryMonth)
        assertEquals("2028", res.expiryYear)
        assertEquals("PNB", res.bankName)
        assertEquals(CardNetwork.RUPAY, res.network)
    }

    @Test
    fun isValidLuhn_rejectsCorruptCardNumber() {
        assertFalse(BankCardOcrParser.isValidLuhn("4532015098214415"))
    }
}
