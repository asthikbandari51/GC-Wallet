package com.giftvault.app.core.rupay

import com.giftvault.app.core.database.dao.PerkQuotaDao
import com.giftvault.app.core.database.entity.PerkQuotaEntity
import com.giftvault.app.core.database.entity.PerkType
import com.giftvault.app.data.repository.BankCardRepository
import com.giftvault.app.data.repository.CardRepository
import com.giftvault.app.domain.model.BankCard
import com.giftvault.app.domain.model.CardStatus
import com.giftvault.app.domain.model.GiftCard
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

data class TripLegPlan(
    val city: String,
    val assignedCard: BankCard?,
    val perkLabel: String,
    val estimatedRupeeValue: Double,
    val notes: String
)

data class ShoppingStackPlan(
    val categoryLabel: String,
    val recommendedVouchers: List<GiftCard>,
    val totalVoucherValue: Double,
    val backupBankCard: BankCard?
)

data class TripMaximizationResult(
    val routeSummary: String,
    val legPlans: List<TripLegPlan>,
    val shoppingPlans: List<ShoppingStackPlan>,
    val totalExtractedValue: Double
)

@Singleton
class TripPerkSolver @Inject constructor(
    private val bankCardRepository: BankCardRepository,
    private val cardRepository: CardRepository,
    private val perkQuotaDao: PerkQuotaDao
) {
    /**
     * Pure offline constraint solver that maps a multi-city itinerary + planned shopping categories
     * against the user's real card quotas and active vouchers.
     */
    suspend fun solveItinerary(
        cities: List<String>,
        plannedCategories: List<RupayBenefitCategory>,
        includeAirportSpa: Boolean = true,
        includeGolf: Boolean = false
    ): TripMaximizationResult {
        val bankCards = bankCardRepository.getAllBankCards().first()
        val quotas = perkQuotaDao.getAllQuotas().first()
        val giftCards = cardRepository.getAllCards().first()
            .filter { it.status != CardStatus.ARCHIVED && it.balance > 0.0 }

        return solveFromInputs(
            cities = cities,
            plannedCategories = plannedCategories,
            includeAirportSpa = includeAirportSpa,
            includeGolf = includeGolf,
            bankCards = bankCards,
            quotas = quotas,
            activeVouchers = giftCards
        )
    }

    fun solveFromInputs(
        cities: List<String>,
        plannedCategories: List<RupayBenefitCategory>,
        includeAirportSpa: Boolean,
        includeGolf: Boolean,
        bankCards: List<BankCard>,
        quotas: List<PerkQuotaEntity>,
        activeVouchers: List<GiftCard>
    ): TripMaximizationResult = Companion.solveFromInputs(
        cities, plannedCategories, includeAirportSpa, includeGolf, bankCards, quotas, activeVouchers
    )

    companion object {
        /**
         * Deterministic pure-Kotlin solver entrypoint (also directly testable in JVM unit tests).
         */
        fun solveFromInputs(
            cities: List<String>,
            plannedCategories: List<RupayBenefitCategory>,
            includeAirportSpa: Boolean,
            includeGolf: Boolean,
            bankCards: List<BankCard>,
            quotas: List<PerkQuotaEntity>,
            activeVouchers: List<GiftCard>
        ): TripMaximizationResult {
        val cleanCities = cities.map { it.trim() }.filter { it.isNotBlank() }

        // Track remaining lounge & spa/golf quotas per card ID in mutable working map
        val loungeRemaining = mutableMapOf<Long, Int>()
        val spaRemaining = mutableMapOf<Long, Int>()
        val golfRemaining = mutableMapOf<Long, Int>()

        for (card in bankCards) {
            val cardQuotas = quotas.filter { it.cardId == card.id }
            val domLounge = cardQuotas.filter { it.perkType == PerkType.LOUNGE_DOMESTIC.name }
                .sumOf { (it.totalEntitlement - it.usedCount).coerceAtLeast(0) }
            // Default assumption if RuPay Select hasn't seeded quotas yet: 2 domestic lounges
            val effectiveLounge = if (cardQuotas.isEmpty() && card.tier.name.contains("SELECT", true)) 2 else domLounge
            loungeRemaining[card.id] = effectiveLounge

            val spaCount = cardQuotas.filter { it.perkType == PerkType.SPA.name }
                .sumOf { (it.totalEntitlement - it.usedCount).coerceAtLeast(0) }
            spaRemaining[card.id] = if (cardQuotas.isEmpty() && card.tier.name.contains("SELECT", true)) 1 else spaCount

            val golfCount = cardQuotas.filter { it.perkType == PerkType.GOLF.name }
                .sumOf { (it.totalEntitlement - it.usedCount).coerceAtLeast(0) }
            golfRemaining[card.id] = if (cardQuotas.isEmpty() && card.tier.name.contains("SELECT", true)) 1 else golfCount
        }

        // Prioritize cards closest to completing a spend milestone (without exhausting primary card unnecessarily)
        val sortedCards = bankCards.sortedWith(
            compareByDescending<BankCard> { if (it.hasSpendTarget && it.quarterlyPercentage < 100f) it.quarterlyPercentage else -1f }
                .thenByDescending { it.isPrimary }
        )

        val legPlans = mutableListOf<TripLegPlan>()
        val usedCardOnLeg = HashSet<Long>()

        for (city in cleanCities) {
            // Find a card with lounge quota not yet used in an immediately overlapping leg if alternatives exist
            val bestCard = sortedCards.firstOrNull { (loungeRemaining[it.id] ?: 0) > 0 && !usedCardOnLeg.contains(it.id) }
                ?: sortedCards.firstOrNull { (loungeRemaining[it.id] ?: 0) > 0 }

            if (bestCard != null) {
                loungeRemaining[bestCard.id] = (loungeRemaining[bestCard.id] ?: 1) - 1
                usedCardOnLeg.add(bestCard.id)
                legPlans.add(
                    TripLegPlan(
                        city = "$city Airport Lounge",
                        assignedCard = bestCard,
                        perkLabel = "Complimentary Lounge Access",
                        estimatedRupeeValue = 1200.0,
                        notes = "Present ${bestCard.cardNickname} (••${bestCard.lastFourDigits}) • ${loungeRemaining[bestCard.id]} left after visit"
                    )
                )
            } else {
                legPlans.add(
                    TripLegPlan(
                        city = "$city Airport Lounge",
                        assignedCard = null,
                        perkLabel = "No Lounge Quota Available",
                        estimatedRupeeValue = 0.0,
                        notes = "Consider using a paid lounge pass or check unlinked RuPay cards"
                    )
                )
            }
        }

        if (includeAirportSpa) {
            val spaCard = sortedCards.firstOrNull { (spaRemaining[it.id] ?: 0) > 0 }
            if (spaCard != null) {
                legPlans.add(
                    TripLegPlan(
                        city = cleanCities.lastOrNull()?.let { "$it Spa / Wellness" } ?: "Airport Spa Session",
                        assignedCard = spaCard,
                        perkLabel = "RuPay Select Complimentary Spa",
                        estimatedRupeeValue = 1500.0,
                        notes = "Book via Truztee portal on ${spaCard.cardNickname}"
                    )
                )
            }
        }

        if (includeGolf) {
            val golfCard = sortedCards.firstOrNull { (golfRemaining[it.id] ?: 0) > 0 }
            if (golfCard != null) {
                legPlans.add(
                    TripLegPlan(
                        city = cleanCities.lastOrNull()?.let { "$it Golf Club" } ?: "Golf Session / Lesson",
                        assignedCard = golfCard,
                        perkLabel = "Complimentary Golf Round",
                        estimatedRupeeValue = 2000.0,
                        notes = "Reserve 4 days ahead via Concierge on ${golfCard.cardNickname}"
                    )
                )
            }
        }

        // Stack matching vouchers for planned shopping categories (expiring soonest first)
        val usedVoucherIds = HashSet<String>()
        val milestoneCard = sortedCards.firstOrNull { it.hasSpendTarget && it.quarterlyPercentage < 100f } ?: sortedCards.firstOrNull()

        val shoppingPlans = plannedCategories.map { cat ->
            val matchedVouchers = activeVouchers
                .filter { !usedVoucherIds.contains(it.id) && cat.matchesVoucher(it) }
                .sortedWith(compareBy<GiftCard> { it.expiryDate ?: LocalDate.MAX }.thenBy { it.balance })

            matchedVouchers.forEach { usedVoucherIds.add(it.id) }
            ShoppingStackPlan(
                categoryLabel = cat.title,
                recommendedVouchers = matchedVouchers,
                totalVoucherValue = matchedVouchers.sumOf { it.balance },
                backupBankCard = milestoneCard
            )
        }

        val totalVal = legPlans.sumOf { it.estimatedRupeeValue } + shoppingPlans.sumOf { it.totalVoucherValue }

        return TripMaximizationResult(
            routeSummary = if (cleanCities.isNotEmpty()) cleanCities.joinToString(" → ") else "Weekend Shopping Plan",
            legPlans = legPlans,
            shoppingPlans = shoppingPlans,
            totalExtractedValue = totalVal
        )
        }
    }
}
