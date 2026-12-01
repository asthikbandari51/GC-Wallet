package com.giftvault.app.core.rupay

import com.giftvault.app.core.database.entity.PerkQuotaEntity
import com.giftvault.app.core.database.entity.PerkType
import com.giftvault.app.core.database.entity.QuotaFrequency
import com.giftvault.app.domain.model.BankCard
import com.giftvault.app.domain.model.BankCardType
import com.giftvault.app.domain.model.CardCategory
import com.giftvault.app.domain.model.CardNetwork
import com.giftvault.app.domain.model.CardStatus
import com.giftvault.app.domain.model.CardTier
import com.giftvault.app.domain.model.GiftCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class TripPerkSolverTest {

    @Test
    fun `multi-city itinerary assigns distinct cards per lounge leg and stacks expiring vouchers`() {
        val card1 = BankCard(
            id = 1L, cardNickname = "Imperial 1", bankName = "PNB", cardType = BankCardType.CREDIT,
            network = CardNetwork.RUPAY, tier = CardTier.RUPAY_SELECT, cardNumber = "6000111122223381",
            cvv = "123", expiryMonth = "12", expiryYear = "2028", cardholderName = "User", isPrimary = true,
            quarterlySpendTarget = 50000.0, currentQuarterSpend = 40000.0
        )
        val card2 = BankCard(
            id = 2L, cardNickname = "Imperial 2", bankName = "PNB", cardType = BankCardType.CREDIT,
            network = CardNetwork.RUPAY, tier = CardTier.RUPAY_SELECT, cardNumber = "6000111122229983",
            cvv = "456", expiryMonth = "10", expiryYear = "2028", cardholderName = "User", isPrimary = false
        )

        val quotas = listOf(
            PerkQuotaEntity(1L, 1L, PerkType.LOUNGE_DOMESTIC.name, QuotaFrequency.QUARTERLY.name, 2, 1, 0L, Long.MAX_VALUE),
            PerkQuotaEntity(2L, 2L, PerkType.LOUNGE_DOMESTIC.name, QuotaFrequency.QUARTERLY.name, 2, 0, 0L, Long.MAX_VALUE),
            PerkQuotaEntity(3L, 2L, PerkType.SPA.name, QuotaFrequency.QUARTERLY.name, 1, 0, 0L, Long.MAX_VALUE)
        )

        val voucherLater = GiftCard(
            id = "v2", merchantName = "Myntra", templateKey = "myntra", cardNumber = "2222",
            pin = null, balance = 1000.0, initialValue = 1000.0, currency = "INR",
            expiryDate = LocalDate.now().plusDays(30), category = CardCategory.SHOPPING,
            notes = null, status = CardStatus.ACTIVE, isFavorite = false, linkedCardId = 1L,
            createdAt = Instant.now(), updatedAt = Instant.now()
        )
        val voucherSoon = GiftCard(
            id = "v1", merchantName = "Myntra", templateKey = "myntra", cardNumber = "1111",
            pin = null, balance = 500.0, initialValue = 500.0, currency = "INR",
            expiryDate = LocalDate.now().plusDays(3), category = CardCategory.SHOPPING,
            notes = null, status = CardStatus.ACTIVE, isFavorite = false, linkedCardId = 1L,
            createdAt = Instant.now(), updatedAt = Instant.now()
        )

        val res = TripPerkSolver.solveFromInputs(
            cities = listOf("Hyderabad", "Bengaluru"),
            plannedCategories = listOf(RupayBenefitCategory.SHOPPING),
            includeAirportSpa = true,
            includeGolf = false,
            bankCards = listOf(card1, card2),
            quotas = quotas,
            activeVouchers = listOf(voucherLater, voucherSoon)
        )

        assertEquals(3, res.legPlans.size) // 2 lounges + 1 spa
        assertNotNull(res.legPlans[0].assignedCard)
        assertNotNull(res.legPlans[1].assignedCard)
        assertTrue(res.legPlans[0].assignedCard!!.id != res.legPlans[1].assignedCard!!.id)

        assertEquals(1, res.shoppingPlans.size)
        assertEquals("v1", res.shoppingPlans[0].recommendedVouchers.first().id) // Expiring soonest prioritized
        assertEquals(1500.0, res.shoppingPlans[0].totalVoucherValue, 0.01)
    }
}
