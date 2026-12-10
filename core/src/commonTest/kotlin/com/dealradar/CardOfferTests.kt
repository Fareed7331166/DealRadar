package com.dealradar

import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.BackendError
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.EngineDocs
import com.dealradar.data.remote.Principal
import com.dealradar.data.remote.SeedData
import com.dealradar.domain.logic.CardOffers
import com.dealradar.domain.logic.DraftField
import com.dealradar.domain.logic.OfferValidator
import com.dealradar.domain.logic.SearchDoc
import com.dealradar.domain.logic.SearchEngine
import com.dealradar.domain.logic.SearchFilters
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.model.Banks
import com.dealradar.domain.model.CardKind
import com.dealradar.domain.model.CardOffer
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.ReviewDecision
import com.dealradar.domain.model.UserPrefs
import com.dealradar.domain.model.toDraftInput
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

class CardOfferTests {
    private val seed = SeedData.build(NOW)
    private val hbl = CardOffer("HBL", CardKind.Credit, 10, maxOff = Money.rupees(1_000), minSpend = Money.rupees(5_000))
    /** The sample offer for a phone, with its sample card discounts taken off so each test starts from none. */
    private val nova get() = seed.offers.first { it.id == "o_tech_nova" }.copy(cardOffers = emptyList(), cardOnly = false)
    private fun priced(price: Long?, vararg cards: CardOffer, cardOnly: Boolean = false) =
        nova.copy(offerPrice = price?.let(Money::rupees), cardOffers = cards.toList(), cardOnly = cardOnly)

    // ---- the maths

    @Test fun aCardDiscountComesOffTheOfferPriceAndIsCappedAtTheCardsMaximum() {
        assertEquals(Money.rupees(9_000), CardOffers.priceWith(priced(10_000, hbl), hbl), "10% of 10,000 is 1,000, which is the cap")
        val big = hbl.copy(percent = 30, maxOff = Money.rupees(1_500))
        assertEquals(Money.rupees(8_500), CardOffers.priceWith(priced(10_000, big), big), "30% would be 3,000, so the cap of 1,500 applies")
        val uncapped = hbl.copy(percent = 20, maxOff = null)
        assertEquals(Money.rupees(8_000), CardOffers.priceWith(priced(10_000, uncapped), uncapped))
    }

    @Test fun aBillBelowTheMinimumSpendGetsNoCardDiscount() {
        assertNull(CardOffers.priceWith(priced(4_999, hbl), hbl))
        assertEquals(Money.rupees(4_500), CardOffers.priceWith(priced(5_000, hbl.copy(maxOff = null)), hbl.copy(maxOff = null)), "exactly the minimum counts")
        assertNull(CardOffers.savingOn(Money.rupees(4_000), hbl))
    }

    @Test fun thereIsNoCardPriceWhenTheOfferHasNoPriceOrTheCardIsTheWholeOffer() {
        assertNull(CardOffers.priceWith(priced(null, hbl), hbl), "nothing to take a percentage of")
        assertNull(CardOffers.priceWith(priced(10_000, hbl, cardOnly = true), hbl), "a card-only offer's own price already is the card price")
    }

    @Test fun theSavingNeverExceedsTheBillAndRoundsDownToAWholePaisa() {
        assertEquals(Money(100), CardOffers.savingOn(Money(1001), CardOffer("HBL", percent = 10)), "10% of 10.01 is 1.001: rounded down")
        assertEquals(Money(25), CardOffers.savingOn(Money(50), CardOffer("HBL", percent = 50, maxOff = Money(999))), "a cap above the saving changes nothing")
        assertEquals(Money(50), CardOffers.savingOn(Money(50), CardOffer("HBL", percent = 150)), "even corrupt data can't make a price negative")
    }

    @Test fun cardsTheShopperHoldAreFoundAndTheBestPercentIsReported() {
        val o = priced(10_000, hbl, CardOffer("Meezan Bank", percent = 20))
        assertEquals(listOf("Meezan Bank"), CardOffers.matching(o, setOf("Meezan Bank", "UBL")).map { it.bank })
        assertTrue(CardOffers.matching(o, emptySet()).isEmpty())
        assertEquals(20, CardOffers.bestPercent(o)); assertNull(CardOffers.bestPercent(nova))
        assertTrue(CardOffers.hasCard(o)); assertFalse(CardOffers.hasCard(nova))
    }

    // ---- what a merchant may enter

    private fun draft(cards: List<CardOffer>, cardOnly: Boolean = false): OfferDraftInput =
        nova.toDraftInput().copy(startsAt = NOW, expiresAt = NOW + 10.days, cardOffers = cards, cardOnly = cardOnly)
    private fun cardErrors(d: OfferDraftInput) = OfferValidator.validate(d, NOW).filter { it.field == DraftField.Cards }.map { it.message }

    @Test fun aSensibleCardDiscountPassesAndNoCardsIsFine() {
        assertEquals(emptyList(), OfferValidator.validate(draft(listOf(hbl, CardOffer("Meezan Bank", CardKind.Debit, 15))), NOW).map { it.message }, "the rest of the form is valid too")
        assertEquals(emptyList(), cardErrors(draft(emptyList())))
    }

    @Test fun cardDiscountsAreCheckedLikeTheRestOfTheOffer() {
        assertTrue(cardErrors(draft(listOf(hbl.copy(bank = "Fake Bank")))).single().contains("from the list"))
        assertTrue(cardErrors(draft(listOf(hbl.copy(percent = 4)))).single().contains("between"))
        assertTrue(cardErrors(draft(listOf(hbl.copy(percent = 51)))).single().contains("between"))
        assertTrue(cardErrors(draft(listOf(hbl, hbl))).single().contains("only once"), "the same bank and card type twice")
        assertEquals(emptyList(), cardErrors(draft(listOf(hbl, hbl.copy(kind = CardKind.Debit)))), "credit and debit of one bank are different cards")
        assertTrue(cardErrors(draft(Banks.all.take(5).map { CardOffer(it, percent = 10) })).any { it.contains("at most") })
        assertTrue(cardErrors(draft(listOf(hbl.copy(maxOff = Money.rupees(0))))).single().contains("above zero"))
        assertTrue(cardErrors(draft(emptyList(), cardOnly = true)).single().contains("at least one bank card"), "“only with a card” needs a card")
    }

    // ---- search

    private fun docs(): List<SearchDoc> = seed.offers.map { sample ->
        val o = sample.copy(cardOffers = emptyList(), cardOnly = false)   // ignore the sample's own card discounts
        val withCards = when (o.id) {
            "o_tech_nova" -> o.copy(cardOffers = listOf(hbl))
            "o_karahi_family" -> o.copy(cardOffers = listOf(CardOffer("Meezan Bank", percent = 20)), cardOnly = true)
            else -> o
        }
        SearchDoc(withCards, seed.merchants.firstOrNull { it.id == o.merchantId }, seed.branches.filter { it.id in o.branchIds })
    }
    private fun ids(f: SearchFilters = SearchFilters(), text: String = "") =
        SearchEngine.search(docs(), SearchRequest(text = text, filters = f, pageSize = 50), NOW).hits.map { it.offer.id }.toSet()

    @Test fun theCardFilterKeepsOnlyOffersThatTakeABankCard() {
        assertEquals(setOf("o_tech_nova", "o_karahi_family"), ids(SearchFilters(cardOffersOnly = true)))
        assertEquals(setOf("o_tech_nova"), ids(SearchFilters(banks = setOf("HBL"))), "naming a bank implies card offers")
        assertEquals(setOf("o_tech_nova", "o_karahi_family"), ids(SearchFilters(banks = setOf("HBL", "Meezan Bank"))))
        assertEquals(emptySet(), ids(SearchFilters(banks = setOf("UBL"))))
        assertTrue(ids().size > 2, "without the filter everything is there")
        assertEquals(1, SearchFilters(cardOffersOnly = true, banks = setOf("HBL")).activeCount, "one filter, not two")
    }

    @Test fun typingABankNameFindsItsOffers() {
        assertTrue("o_tech_nova" in ids(text = "hbl"))
        assertTrue("o_karahi_family" in ids(text = "meezan"))
        assertTrue(ids(text = "card").containsAll(setOf("o_tech_nova", "o_karahi_family")))
    }

    // ---- merchants and the server

    private val owner = Principal(Principal.Role.Merchant, "+923000000001", "m_karahi")
    private val admin = Principal(Principal.Role.Admin, "+923009990000")
    private var n = 0
    private fun engine() = BackendEngine({ NOW }, SeedData.build(NOW), EngineConfig.Production, idGen = { "${it}_new${++n}" }, rnd = Random(4))
    private fun input(cards: List<CardOffer>, cardOnly: Boolean = false, id: String? = null) = OfferDraftInput(
        id = id, title = "Family karahi with a bank card", category = Category.Food, kind = DiscountKind.Percent, percent = 15,
        conditions = listOf("Dine-in only"), steps = listOf("Show your code and pay with the card"),
        startsAt = NOW, expiresAt = NOW + 10.days, branchIds = listOf("b_karahi_g3"), cardOffers = cards, cardOnly = cardOnly,
    )

    @Test fun aMerchantsCardDiscountsAreSavedReviewedAndPublished() {
        val e = engine()
        val draft = e.saveDraft(owner, input(listOf(hbl), cardOnly = true))
        assertEquals(listOf(hbl), draft.cardOffers); assertTrue(draft.cardOnly)
        e.submitOffer(owner, draft.id)
        assertEquals(OfferState.Active, e.adminReview(admin, draft.id, ReviewDecision.Approve, "").state)
        val live = e.allLiveOffers().first { it.id == draft.id }
        assertEquals(listOf(hbl), live.cardOffers, "shoppers see them")
    }

    @Test fun anUnknownBankIsRefusedWhenSubmittingAndEditingPullsALiveOfferBackToDraft() {
        val e = engine()
        val bad = e.saveDraft(owner, input(listOf(hbl.copy(bank = "Fake Bank"))))
        assertEquals(422, assertFailsWith<BackendError> { e.submitOffer(owner, bad.id) }.status)
        val ok = e.saveDraft(owner, input(listOf(hbl)))
        e.submitOffer(owner, ok.id); e.adminReview(admin, ok.id, ReviewDecision.Approve, "")
        val edited = e.saveDraft(owner, input(listOf(hbl.copy(percent = 25)), id = ok.id))
        assertEquals(OfferState.Draft, edited.state, "a merchant can't change the card terms under an approved listing")
        assertEquals(25, edited.cardOffers.single().percent)
        assertEquals(listOf(hbl.copy(percent = 25)), edited.toDraftInput().cardOffers, "and the editor gets them back")
    }

    @Test fun cardDiscountsSurviveTheSnapshotAServerStoresAndRestoresAfterARestart() {
        val e = engine()
        val d = e.saveDraft(owner, input(listOf(hbl, CardOffer("Meezan Bank", CardKind.Debit, 15)), cardOnly = true))
        e.submitOffer(owner, d.id); e.adminReview(admin, d.id, ReviewDecision.Approve, "")
        val stored = EngineDocs.encode(e.snapshot())
        val restarted = BackendEngine({ NOW }, SeedData.build(NOW), EngineConfig.Production).also { it.restore(EngineDocs.decode(stored)) }
        val back = restarted.allLiveOffers().first { it.id == d.id }
        assertEquals(d.cardOffers, back.cardOffers); assertTrue(back.cardOnly)
    }

    @Test fun cardOnlyWithoutAnyCardIsNotKept() {
        assertFalse(engine().saveDraft(owner, input(emptyList(), cardOnly = true)).cardOnly)
    }

    // ---- old data still reads

    @Test fun offersAndPrefsSavedBeforeCardDiscountsStillLoad() {
        val old = AppJson.encodeToJsonElementWithout(priced(10_000, hbl), "cardOffers", "cardOnly")
        val back = AppJson.decodeFromString<Offer>(old)
        assertEquals(emptyList(), back.cardOffers); assertFalse(back.cardOnly)
        val prefs = AppJson.decodeFromString<UserPrefs>("""{"city":"lahore","onboardingDone":true}""")
        assertEquals(emptySet(), prefs.myBanks)
    }

    // ---- the card-deal rows on Home and in Trending
    private fun cardOffer(id: String, saves: Int, vararg cards: CardOffer, sponsored: Boolean = false) =
        SeedData.build(NOW).offers.first().copy(id = id, saves = saves, cardOffers = cards.toList(), sponsored = sponsored, cardOnly = false)
    private fun card(bank: String, percent: Int) = CardOffer(bank, CardKind.Any, percent)

    @Test fun homeShowsCardDealsWithTheCardsThePersonHoldsFirstThenTheBiggestPercentage() {
        val plain = SeedData.build(NOW).offers.first().copy(id = "o_plain", saves = 9999, cardOffers = emptyList())
        val offers = listOf(
            cardOffer("o_big", 10, card("UBL", 40)), cardOffer("o_mine_small", 0, card("HBL", 10)),
            cardOffer("o_mine_big", 0, card("HBL", 25), card("UBL", 5)), cardOffer("o_mid", 500, card("MCB", 20)), plain,
        )
        assertEquals(listOf("o_mine_big", "o_mine_small", "o_big", "o_mid"), CardOffers.forYou(offers, setOf("HBL")).map { it.id }, "own cards first (their biggest percentage first), then the rest by percentage; nothing without a card")
        assertEquals(listOf("o_big", "o_mine_big", "o_mid", "o_mine_small"), CardOffers.forYou(offers, emptySet()).map { it.id }, "with no cards held, the biggest percentage first")
        assertEquals(CardOffers.forYou(offers, setOf("HBL")).map { it.id }, CardOffers.forYou(offers.reversed(), setOf("HBL")).map { it.id }, "the order does not depend on the order they arrive in")
    }

    @Test fun aSponsoredOfferGetsNoLiftInTheCardRows() {
        val sponsored = cardOffer("o_ad", 0, card("UBL", 10), sponsored = true)
        val organic = cardOffer("o_organic", 0, card("UBL", 10))
        assertEquals(listOf("o_ad", "o_organic"), CardOffers.forYou(listOf(organic, sponsored), emptySet()).map { it.id }, "a tie is broken by id, never by being an ad")
        assertEquals(listOf("o_ad", "o_organic"), CardOffers.trending(listOf(organic, sponsored)).map { it.id })
    }

    @Test fun trendingCardDealsAreTheMostSavedThenTheBiggestPercentage() {
        val offers = listOf(cardOffer("o_a", 10, card("UBL", 10)), cardOffer("o_b", 300, card("UBL", 5)), cardOffer("o_c", 10, card("HBL", 30)), cardOffer("o_d", 0, card("HBL", 50)))
        assertEquals(listOf("o_b", "o_c", "o_a", "o_d"), CardOffers.trending(offers).map { it.id })
        val many = (1..25).map { cardOffer("o_%02d".format(it), it, card("UBL", 10)) }
        assertEquals(CardOffers.SHOWCASE, CardOffers.trending(many).size, "capped")
        assertEquals(CardOffers.SHOWCASE, CardOffers.forYou(many, emptySet()).size)
        assertTrue(CardOffers.trending(emptyList()).isEmpty())
    }
}

private fun Json.encodeToJsonElementWithout(o: Offer, vararg keys: String): String {
    val obj = parseToJsonElement(encodeToString(o)).jsonObject
    return JsonObject(obj.filterKeys { it !in keys }).toString()
}
