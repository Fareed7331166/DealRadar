package com.dealradar

import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.Principal
import com.dealradar.data.remote.SeedData
import com.dealradar.domain.logic.CardBrowseFilter
import com.dealradar.domain.logic.CardBrowser
import com.dealradar.domain.logic.CardOffers
import com.dealradar.domain.logic.CardSort
import com.dealradar.domain.model.Banks
import com.dealradar.domain.model.CardKind
import com.dealradar.domain.model.CardNetwork
import com.dealradar.domain.model.CardOffer
import com.dealradar.domain.model.CardTier
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.SourceType
import com.dealradar.domain.model.Weekday
import kotlinx.datetime.Instant
import com.dealradar.domain.model.ReviewDecision
import kotlinx.serialization.encodeToString
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

/** The Card offers list: which deals it holds, how the filters and sorts behave, and the card level and network on each discount. */
class CardBrowserTests {
    private val seed = SeedData.build(NOW)
    private val base = seed.offers.first { it.id == "o_tech_nova" }.copy(cardOffers = emptyList(), cardOnly = false)
    private fun offer(id: String, merchant: String, ends: Int, vararg cards: CardOffer) =
        base.copy(id = id, merchantId = merchant, expiresAt = NOW + ends.days, cardOffers = cards.toList())
    private fun card(bank: String, percent: Int, kind: CardKind = CardKind.Any, tier: CardTier = CardTier.Any, network: CardNetwork = CardNetwork.Any) =
        CardOffer(bank, kind, percent, tier = tier, network = network)

    private val a = offer("o_a", "m1", 10, card("HBL", 20, CardKind.Credit, CardTier.Platinum, CardNetwork.Visa), card("UBL", 30))
    private val b = offer("o_b", "m2", 3, card("HBL", 15, CardKind.Debit), card("Meezan", 25, CardKind.Debit, CardTier.Infinite, CardNetwork.Visa))
    private val c = offer("o_c", "m1", 20, card("MCB", 40, CardKind.Credit, CardTier.Signature, CardNetwork.Mastercard))
    private val deals = CardBrowser.deals(listOf(a, b, c), NOW)
    private fun ids(f: CardBrowseFilter, mine: Set<String> = emptySet()) = CardBrowser.filter(deals, f, mine).map { it.offer.id + ":" + it.card.bank }

    // ---- which deals there are

    @Test fun everyCardOnALiveOfferIsItsOwnDealAndNothingThatIsNotLiveAppears() {
        assertEquals(5, deals.size, "an offer with two cards is two deals")
        val gone = listOf(
            a.copy(id = "x1", expiresAt = NOW - 1.days), a.copy(id = "x2", state = OfferState.Draft), a.copy(id = "x3", state = OfferState.Submitted),
            a.copy(id = "x4", cardOffers = emptyList()),
        )
        assertEquals(deals, CardBrowser.deals(listOf(a, b, c) + gone, NOW), "expired, draft, unreviewed and card-less offers add no deals")
        assertTrue(CardBrowser.deals(emptyList(), NOW).isEmpty())
    }

    // ---- filters

    @Test fun noFilterKeepsEverythingAndTheBankFilterTakesAnyOfTheTickedBanks() {
        assertEquals(5, ids(CardBrowseFilter()).size)
        assertEquals(setOf("o_a:HBL", "o_b:HBL"), ids(CardBrowseFilter(banks = setOf("HBL"))).toSet())
        assertEquals(setOf("o_a:HBL", "o_b:HBL", "o_c:MCB"), ids(CardBrowseFilter(banks = setOf("HBL", "MCB"))).toSet(), "ticking two banks shows both")
        assertTrue(ids(CardBrowseFilter(banks = setOf("NBP"))).isEmpty())
    }

    @Test fun creditAndDebitFiltersAlsoKeepDealsThatTakeAnyKindOfCard() {
        assertEquals(setOf("o_a:HBL", "o_a:UBL", "o_c:MCB"), ids(CardBrowseFilter(kind = CardKind.Credit)).toSet(), "the UBL deal takes any card, so a credit card qualifies")
        assertEquals(setOf("o_a:UBL", "o_b:HBL", "o_b:Meezan"), ids(CardBrowseFilter(kind = CardKind.Debit)).toSet())
    }

    @Test fun aCardLevelFilterKeepsThatLevelAndDealsOpenToEveryLevel() {
        assertEquals(setOf("o_a:HBL", "o_a:UBL", "o_b:HBL"), ids(CardBrowseFilter(tiers = setOf(CardTier.Platinum))).toSet(), "any-level deals apply to a Platinum card too")
        assertEquals(setOf("o_a:UBL", "o_b:HBL", "o_b:Meezan", "o_c:MCB"), ids(CardBrowseFilter(tiers = setOf(CardTier.Infinite, CardTier.Signature))).toSet(), "two levels together")
    }

    @Test fun aNetworkFilterKeepsThatNetworkAndDealsOpenToEveryNetwork() {
        assertEquals(setOf("o_a:HBL", "o_a:UBL", "o_b:HBL", "o_b:Meezan"), ids(CardBrowseFilter(network = CardNetwork.Visa)).toSet())
        assertEquals(setOf("o_a:UBL", "o_b:HBL", "o_c:MCB"), ids(CardBrowseFilter(network = CardNetwork.Mastercard)).toSet())
    }

    @Test fun filtersCombineAndAPlaceLimitsTheListToThatPlace() {
        assertEquals(listOf("o_a:HBL"), ids(CardBrowseFilter(banks = setOf("HBL"), kind = CardKind.Credit)))
        assertEquals(setOf("o_a:HBL", "o_a:UBL", "o_c:MCB"), ids(CardBrowseFilter(merchantId = "m1")).toSet())
        assertEquals(setOf("o_b:HBL", "o_b:Meezan"), ids(CardBrowseFilter(merchantId = "m2")).toSet())
        assertTrue(ids(CardBrowseFilter(merchantId = "nobody")).isEmpty())
    }

    @Test fun theNarrowedFlagIgnoresTheSortAndThePlace() {
        assertFalse(CardBrowseFilter().narrowed)
        assertFalse(CardBrowseFilter(sort = CardSort.EndingSoon, merchantId = "m1").narrowed)
        assertTrue(CardBrowseFilter(banks = setOf("HBL")).narrowed)
        assertTrue(CardBrowseFilter(kind = CardKind.Debit).narrowed)
        assertTrue(CardBrowseFilter(tiers = setOf(CardTier.Gold)).narrowed)
        assertTrue(CardBrowseFilter(network = CardNetwork.UnionPay).narrowed)
    }

    // ---- sorts

    @Test fun theBiggestDiscountComesFirstAndTiesGoToTheOneEndingSooner() {
        assertEquals(listOf("o_c:MCB", "o_a:UBL", "o_b:Meezan", "o_a:HBL", "o_b:HBL"), ids(CardBrowseFilter()))
        val tie = CardBrowser.deals(listOf(offer("o_late", "m1", 9, card("UBL", 20)), offer("o_soon", "m1", 2, card("HBL", 20))), NOW)
        assertEquals(listOf("o_soon", "o_late"), CardBrowser.filter(tie, CardBrowseFilter(), emptySet()).map { it.offer.id })
    }

    @Test fun endingSoonPutsTheNearestEndFirstThenTheBiggerDiscount() {
        assertEquals(listOf("o_b:Meezan", "o_b:HBL", "o_a:UBL", "o_a:HBL", "o_c:MCB"), ids(CardBrowseFilter(sort = CardSort.EndingSoon)))
    }

    @Test fun yourCardsFirstLiftsTheBanksTheShopperHoldsAndKeepsTheRestByDiscount() {
        assertEquals(listOf("o_b:Meezan", "o_a:HBL", "o_b:HBL", "o_c:MCB", "o_a:UBL"), ids(CardBrowseFilter(sort = CardSort.YourCards), mine = setOf("HBL", "Meezan")))
        assertEquals(ids(CardBrowseFilter()), ids(CardBrowseFilter(sort = CardSort.YourCards), mine = emptySet()), "holding no cards, it is the biggest-first order")
    }

    @Test fun theOrderDoesNotDependOnTheOrderTheOffersArriveIn() {
        for (sort in CardSort.entries) {
            val f = CardBrowseFilter(sort = sort)
            assertEquals(CardBrowser.filter(deals, f, setOf("UBL")), CardBrowser.filter(deals.reversed(), f, setOf("UBL")), "$sort")
        }
    }

    // ---- the headline and the chips

    @Test fun theSummaryCountsDealsPlacesAndBanksAndNamesTheBiggestDiscount() {
        val s = CardBrowser.summary(deals)
        assertEquals(5, s.deals); assertEquals(2, s.places); assertEquals(4, s.banks); assertEquals(40, s.topPercent)
        val none = CardBrowser.summary(emptyList())
        assertEquals(0, none.deals); assertNull(none.topPercent)
    }

    @Test fun bankChipsLeadWithTheBankWithMostDealsAndLevelChipsGoLowestFirstWithoutAny() {
        assertEquals(listOf("HBL", "MCB", "Meezan", "UBL"), CardBrowser.banksIn(deals), "HBL has two deals; the rest tie and sort by name")
        assertEquals(listOf(CardTier.Platinum, CardTier.Signature, CardTier.Infinite), CardBrowser.tiersIn(deals))
        assertTrue(CardBrowser.tiersIn(CardBrowser.deals(listOf(offer("o_p", "m1", 5, card("UBL", 10))), NOW)).isEmpty())
    }

    @Test fun networkChipsListOnlyNetworksThatExistInDeclaredOrder() {
        assertEquals(listOf(CardNetwork.Visa, CardNetwork.Mastercard), CardBrowser.networksIn(deals), "Visa before Mastercard however the offers arrive")
        assertEquals(CardBrowser.networksIn(deals), CardBrowser.networksIn(deals.reversed()))
        val unionPay = CardBrowser.deals(listOf(offer("o_u", "m1", 5, card("UBL", 10, network = CardNetwork.UnionPay), card("HBL", 10))), NOW)
        assertEquals(listOf(CardNetwork.UnionPay), CardBrowser.networksIn(unionPay), "a card that names no network adds no chip")
        assertTrue(CardBrowser.networksIn(CardBrowser.deals(listOf(offer("o_p", "m1", 5, card("UBL", 10))), NOW)).isEmpty(), "no chips at all when no deal names a network")
    }

    // ---- days of the week

    private val fri = setOf(Weekday.Fri, Weekday.Sat, Weekday.Sun)
    private val dayDeals = CardBrowser.deals(listOf(
        offer("o_every", "m1", 9, card("UBL", 10)),
        offer("o_weekend", "m1", 9, card("HBL", 20).copy(days = fri)),
        offer("o_tue", "m2", 9, card("MCB", 30).copy(days = setOf(Weekday.Tue))),
        offer("o_all7", "m2", 9, card("NBP", 15).copy(days = Weekday.entries.toSet())),
    ), NOW)
    private fun onDay(d: Weekday?) = CardBrowser.filter(dayDeals, CardBrowseFilter(day = d), emptySet()).map { it.offer.id }.toSet()

    @Test fun aDaysFilterKeepsDealsForThatDayAndDealsWithNoDaysListed() {
        assertEquals(setOf("o_every", "o_weekend", "o_tue", "o_all7"), onDay(null), "no day chosen shows everything")
        assertEquals(setOf("o_every", "o_weekend", "o_all7"), onDay(Weekday.Sat))
        assertEquals(setOf("o_every", "o_tue", "o_all7"), onDay(Weekday.Tue))
        assertEquals(setOf("o_every", "o_all7"), onDay(Weekday.Mon), "a weekend-only deal and a Tuesday-only deal drop out on Monday")
        assertTrue(CardBrowseFilter(day = Weekday.Mon).narrowed); assertFalse(CardBrowseFilter().narrowed)
        assertEquals(setOf("o_weekend"), CardBrowser.filter(dayDeals, CardBrowseFilter(day = Weekday.Sun, banks = setOf("HBL")), emptySet()).map { it.offer.id }.toSet(), "the day combines with the bank")
    }

    @Test fun theDayIsCountedInPakistanTimeAroundMidnight() {
        assertEquals(Weekday.Tue, CardOffers.weekdayOf(NOW), "8 December 2026, 15:00 in Pakistan, is a Tuesday")
        assertEquals(Weekday.Mon, CardOffers.weekdayOf(Instant.parse("2026-12-07T18:59:59Z")), "23:59:59 in Pakistan is still Monday")
        assertEquals(Weekday.Tue, CardOffers.weekdayOf(Instant.parse("2026-12-07T19:00:00Z")), "midnight in Pakistan starts Tuesday although it is still Monday in UTC")
        assertEquals(Weekday.Sun, CardOffers.weekdayOf(Instant.parse("2026-12-13T10:00:00Z")))
    }

    @Test fun anEmptyDaySetOrAllSevenMeansEveryDay() {
        assertTrue(Weekday.entries.all { CardOffers.appliesOn(card("UBL", 10), it) })
        assertTrue(Weekday.entries.all { CardOffers.appliesOn(card("UBL", 10).copy(days = Weekday.entries.toSet()), it) })
        assertTrue(CardOffers.appliesOn(card("UBL", 10).copy(days = fri), Weekday.Sat))
        assertFalse(CardOffers.appliesOn(card("UBL", 10).copy(days = fri), Weekday.Thu))
        assertTrue(CardOffers.everyDay(card("UBL", 10)) && CardOffers.everyDay(card("UBL", 10).copy(days = Weekday.entries.toSet())))
        assertFalse(CardOffers.everyDay(card("UBL", 10).copy(days = fri)))
    }

    @Test fun daysReadAsWordsWithRunsAndTranslatableParts() {
        fun label(vararg d: Weekday) = CardOffers.daysLabel(card("UBL", 10).copy(days = d.toSet()))
        assertEquals("Every day", CardOffers.daysLabel(card("UBL", 10)))
        assertEquals("Every day", label(*Weekday.entries.toTypedArray()))
        assertEquals("Weekdays", label(Weekday.Mon, Weekday.Tue, Weekday.Wed, Weekday.Thu, Weekday.Fri))
        assertEquals("Weekends", label(Weekday.Sun, Weekday.Sat))
        assertEquals("Fri–Sun", label(Weekday.Sat, Weekday.Fri, Weekday.Sun), "three days in a row are a run, however they are listed")
        assertEquals("Mon–Thu", label(Weekday.Mon, Weekday.Tue, Weekday.Wed, Weekday.Thu))
        assertEquals("Mon, Tue", label(Weekday.Mon, Weekday.Tue), "two days are named, not run together")
        assertEquals("Tue", label(Weekday.Tue))
        assertEquals("Mon, Wed–Fri, Sun", label(Weekday.Mon, Weekday.Wed, Weekday.Thu, Weekday.Fri, Weekday.Sun))
        assertEquals("ہفتہ", CardOffers.daysLabel(card("UBL", 10).copy(days = setOf(Weekday.Sat)), name = { if (it == Weekday.Sat) "ہفتہ" else it.short }), "the words can be translated")
        assertEquals("روزانہ", CardOffers.daysLabel(card("UBL", 10), every = "روزانہ"))
    }

    @Test fun cardDiscountsSavedBeforeDaysExistedStillLoadAndDaysRoundTrip() {
        assertEquals(emptySet(), AppJson.decodeFromString<CardOffer>("""{"bank":"HBL","kind":"Credit","percent":10}""").days)
        val withDays = card("UBL", 40, CardKind.Debit).copy(days = setOf(Weekday.Fri))
        assertEquals(withDays, AppJson.decodeFromString<CardOffer>(AppJson.encodeToString(withDays)))
    }

    private fun cardErrors(cards: List<CardOffer>) = com.dealradar.domain.logic.OfferValidator.validate(
        OfferDraftInput(
            id = null, title = "Dinner with a card", category = Category.Food, kind = DiscountKind.Percent, percent = 10, conditions = listOf("Dine-in only"),
            steps = listOf("Pay with the card"), startsAt = NOW, expiresAt = NOW + 10.days, branchIds = listOf("b_karahi_g3"), cardOffers = cards, cardOnly = false,
        ), NOW,
    ).filter { it.field == com.dealradar.domain.logic.DraftField.Cards }

    @Test fun theSameBankAndTypeCanBeListedAgainForADifferentLevelNetworkOrDays() {
        val base = card("UBL", 20, CardKind.Credit)
        assertTrue(cardErrors(listOf(base, base.copy(tier = CardTier.Infinite, percent = 30))).isEmpty(), "Platinum and Infinite of one bank on one offer")
        assertTrue(cardErrors(listOf(base, base.copy(network = CardNetwork.Visa))).isEmpty())
        assertTrue(cardErrors(listOf(base.copy(days = setOf(Weekday.Fri)), base.copy(days = setOf(Weekday.Sun), percent = 15))).isEmpty(), "40% on Friday and 15% on Sunday")
        assertEquals(1, cardErrors(listOf(base, base)).size, "exactly the same card twice is still refused")
        assertTrue(cardErrors(listOf(base, base)).single().message.contains("only once"))
        assertEquals(1, cardErrors(listOf(base.copy(days = fri), base.copy(days = fri))).size)
    }

    // ---- level and network on a card discount

    @Test fun aCardLevelReadsAsNetworkThenLevelAndIsEmptyWhenNeitherIsSet() {
        assertEquals("Visa Infinite", CardOffers.levelName(card("HBL", 10, tier = CardTier.Infinite, network = CardNetwork.Visa)))
        assertEquals("Mastercard", CardOffers.levelName(card("HBL", 10, network = CardNetwork.Mastercard)))
        assertEquals("Platinum", CardOffers.levelName(card("HBL", 10, tier = CardTier.Platinum)))
        assertEquals("", CardOffers.levelName(card("HBL", 10)))
    }

    @Test fun cardDiscountsSavedBeforeLevelsExistedStillLoadAndNewOnesRoundTrip() {
        val old = AppJson.decodeFromString<CardOffer>("""{"bank":"HBL","kind":"Credit","percent":10}""")
        assertEquals(CardNetwork.Any, old.network); assertEquals(CardTier.Any, old.tier)
        val withLevel = card("Meezan", 25, CardKind.Debit, CardTier.Infinite, CardNetwork.Visa)
        assertEquals(withLevel, AppJson.decodeFromString<CardOffer>(AppJson.encodeToString(withLevel)))
    }

    @Test fun theNewIssuersAreKnownBanksSoAMerchantCanPickThem() {
        for (b in listOf("HBL Islamic", "MCB Islamic", "Al Baraka", "BankIslami", "Easypaisa", "PayPak")) assertTrue(b in Banks.all, b)
        assertEquals(Banks.all.size, Banks.all.toSet().size, "no bank is listed twice")
    }

    @Test fun aMerchantsCardLevelNetworkAndDaysAreSavedAndShoppersSeeThem() {
        val e = BackendEngine({ NOW }, SeedData.build(NOW), EngineConfig.Production, idGen = { "${it}_lvl" }, rnd = Random(2))
        val owner = Principal(Principal.Role.Merchant, "+923000000001", "m_karahi")
        val admin = Principal(Principal.Role.Admin, "+923009990000")
        val level = card("Easypaisa", 20, CardKind.Debit, CardTier.Gold, CardNetwork.PayPak).copy(days = setOf(Weekday.Fri, Weekday.Sat))
        val d = e.saveDraft(owner, OfferDraftInput(
            id = null, title = "Karahi for card holders", category = Category.Food, kind = DiscountKind.Percent, percent = 10,
            conditions = listOf("Dine-in only"), steps = listOf("Pay with the card"), startsAt = NOW, expiresAt = NOW + 10.days,
            branchIds = listOf("b_karahi_g3"), cardOffers = listOf(level), cardOnly = false,
        ))
        e.submitOffer(owner, d.id); e.adminReview(admin, d.id, ReviewDecision.Approve, "")
        assertEquals(listOf(level), e.allLiveOffers().first { it.id == d.id }.cardOffers)
    }

    // ---- the sample catalogue

    @Test fun everySampleBankSiteOfferNamesACardLevelAndEveryCardIsAKnownBank() {
        val cards = seed.offers.flatMap { o -> o.cardOffers.map { o to it } }
        assertTrue(cards.isNotEmpty())
        assertTrue(cards.all { (_, cd) -> cd.bank in Banks.all }, "no sample card names a bank the editor would refuse")
        val alHabib = cards.filter { (o, cd) -> cd.bank == "Bank Al Habib" && o.source.type == SourceType.WebPage }
        assertTrue(alHabib.size >= 9 && alHabib.all { (_, cd) -> cd.tier != CardTier.Any }, "the bank's offers say Platinum or Signature")
        assertTrue(cards.count { (_, cd) -> cd.network != CardNetwork.Any } >= 3, "some sample cards name a network")
        assertTrue(CardBrowser.deals(seed.offers, NOW).size >= 20, "the list has plenty to show")
    }

    @Test fun someSampleCardDiscountsNameDaysThatMatchTheirTitles() {
        val byOffer = seed.offers.associate { it.id to it.cardOffers }
        assertTrue(seed.offers.flatMap { it.cardOffers }.any { it.days.isNotEmpty() }, "the sample has day-limited discounts to filter by")
        assertTrue(byOffer.getValue("o_slice_brunch").all { it.days == setOf(Weekday.Sun) }, "the Sunday brunch discounts are Sunday only")
        assertTrue(byOffer.getValue("o_brew_pastry").all { CardOffers.daysLabel(it) == "Weekdays" }, "the weekday pastries discounts are Monday to Friday")
        assertTrue(byOffer.getValue("o_tech_nova").all { it.days.isEmpty() }, "a phone is not tied to days")
        assertTrue(seed.offers.filter { it.source.reference.startsWith("web:") }.flatMap { it.cardOffers }.all { it.days.isEmpty() }, "the bank pages named no days, so none are claimed")
    }
}
