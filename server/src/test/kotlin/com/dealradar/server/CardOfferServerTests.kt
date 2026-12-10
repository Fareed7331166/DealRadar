package com.dealradar.server

import com.dealradar.data.remote.ApiException
import com.dealradar.domain.logic.SearchFilters
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.model.CardKind
import com.dealradar.domain.model.CardOffer
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.ReviewDecision
import io.ktor.server.testing.testApplication
import kotlinx.datetime.Clock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

/** Bank-card discounts, through the real HTTP routes, the real review step and a restart. */
class CardOfferServerTests {
    private val hbl = CardOffer("HBL", CardKind.Credit, 10, Money.rupees(1_000), Money.rupees(3_000))

    private fun input(cards: List<CardOffer>, cardOnly: Boolean = false): OfferDraftInput {
        val now = Clock.System.now()
        return OfferDraftInput(
            title = "Family karahi with a bank card", category = Category.Food, kind = DiscountKind.Percent, percent = 15,
            conditions = listOf("Dine-in only"), steps = listOf("Show your code and pay with the card"),
            startsAt = now, expiresAt = now + 10.days, branchIds = listOf("b_karahi_g3"), cardOffers = cards, cardOnly = cardOnly,
        )
    }

    @Test fun aMerchantsCardDiscountsGoThroughReviewIntoTheFeedAndSearchAndSurviveARestart() = testApplication {
        val store = InMemoryDocStore()
        val first = Harness(store).also { it.start() }
        application { dealRadarModule(first.deps) }
        val merchant = client.api(MERCHANT); val admin = client.api(ADMIN); val shopper = client.api(null)

        // an unknown bank is refused at submit, with the rule's own message
        val bad = merchant.saveDraft(input(listOf(hbl.copy(bank = "Fake Bank"))))
        val refused = assertFailsWith<ApiException.Http> { merchant.submitOffer(bad.id) }
        assertEquals(422, refused.status)

        val draft = merchant.saveDraft(input(listOf(hbl), cardOnly = true))
        merchant.submitOffer(draft.id)
        admin.adminReview(draft.id, ReviewDecision.Approve, "")

        val live = shopper.allLiveOffers().first { it.id == draft.id }
        assertEquals(listOf(hbl), live.cardOffers, "shoppers get the card discounts with the offer")
        assertTrue(live.cardOnly)

        val byBank = shopper.search(SearchRequest(filters = SearchFilters(banks = setOf("HBL")), pageSize = 50))
        assertTrue(byBank.hits.any { it.offer.id == draft.id }, "found by its bank")
        assertTrue(byBank.hits.all { h -> h.offer.cardOffers.any { it.bank == "HBL" } }, "and only offers for that bank")
        assertTrue(shopper.search(SearchRequest(text = "hbl", pageSize = 50)).hits.any { it.offer.id == draft.id }, "typing the bank finds it too")
        assertTrue(shopper.search(SearchRequest(filters = SearchFilters(banks = setOf("JS Bank")), pageSize = 50)).hits.none { it.offer.id == draft.id })

        // a restart over the same database keeps them
        val second = Harness(store).also { it.start() }
        val back = second.persistent.read { e -> e.search(SearchRequest(filters = SearchFilters(banks = setOf("HBL")), pageSize = 50)) }.hits.first { it.offer.id == draft.id }.offer
        assertEquals(listOf(hbl), back.cardOffers); assertTrue(back.cardOnly)
        first.stop(); second.stop()
    }
}
