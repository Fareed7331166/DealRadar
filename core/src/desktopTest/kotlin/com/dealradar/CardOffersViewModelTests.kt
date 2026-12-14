package com.dealradar

import com.dealradar.data.repo.PrefsRepository
import com.dealradar.data.repo.SyncCoordinator
import com.dealradar.domain.logic.CardBrowser
import com.dealradar.domain.logic.CardSort
import com.dealradar.domain.model.CardKind
import com.dealradar.domain.model.CardNetwork
import com.dealradar.domain.model.Weekday
import com.dealradar.domain.logic.CardOffers
import com.dealradar.presentation.CardOffersViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** The Card offers screen's view-model, run on the real repositories and the in-app server. */
class CardOffersViewModelTests {
    private val limit = 60.seconds

    @Test fun theCityListHoldsEveryLiveCardDealAndTheFiltersNarrowItAndClearPutsItBack() = runTest(timeout = limit) {
        val env = Env(); assertTrue(env.get<SyncCoordinator>().syncAll())
        val vm = env.vm<CardOffersViewModel>(backgroundScope, null)
        val all = vm.state.first { !it.loading && it.deals.isNotEmpty() }
        assertNull(all.placeName)
        assertEquals(all.totalDeals, all.deals.size, "no filter shows everything")
        assertTrue(all.deals.all { it.card.percent in 5..50 })
        assertEquals(all.deals.map { it.card.percent }, all.deals.map { it.card.percent }.sortedDescending(), "biggest discount first by default")
        assertEquals(all.deals.maxOf { it.card.percent }, all.summary.topPercent)
        assertTrue(all.banks.isNotEmpty() && all.banks.all { b -> all.deals.any { it.card.bank == b } })
        assertEquals(all.deals.map { it.offer.merchantId }.toSet().all { it in all.merchants }, true, "every place has a name for its row")

        val bank = all.banks.first()
        vm.toggleBank(bank)
        val one = vm.state.first { it.filter.banks == setOf(bank) }
        assertTrue(one.deals.isNotEmpty() && one.deals.all { it.card.bank == bank })
        assertEquals(all.totalDeals, one.totalDeals, "the headline total is the place's, not the filtered list's")
        assertEquals(one.deals.size, one.summary.deals)

        vm.toggleBank(bank); vm.setKind(CardKind.Debit); vm.setSort(CardSort.EndingSoon)
        val debit = vm.state.first { it.filter.kind == CardKind.Debit && it.filter.sort == CardSort.EndingSoon }
        assertTrue(debit.deals.all { it.card.kind != CardKind.Credit })
        assertEquals(debit.deals.map { it.offer.expiresAt }, debit.deals.map { it.offer.expiresAt }.sorted(), "soonest end first")

        vm.clear()
        val back = vm.state.first { !it.filter.narrowed }
        assertEquals(CardSort.EndingSoon, back.filter.sort, "clearing keeps the sort")
        assertEquals(all.totalDeals, back.deals.size)
    }

    @Test fun theNetworkChipsNarrowTheListAndTappingTheChosenOneTurnsItOff() = runTest(timeout = limit) {
        val env = Env(); assertTrue(env.get<SyncCoordinator>().syncAll())
        val vm = env.vm<CardOffersViewModel>(backgroundScope, null)
        val all = vm.state.first { !it.loading && it.deals.isNotEmpty() }
        assertTrue(all.networks.isNotEmpty(), "the sample names some networks, so there are chips")
        assertEquals(CardNetwork.Any, all.filter.network)
        val n = all.networks.first()
        vm.setNetwork(n)
        val one = vm.state.first { it.filter.network == n }
        assertTrue(one.deals.isNotEmpty() && one.deals.all { it.card.network == n || it.card.network == CardNetwork.Any }, "that network, or a card open to every network")
        assertTrue(one.filter.narrowed)
        assertEquals(all.networks, one.networks, "the chips do not change when one is picked")
        vm.setNetwork(n)
        val back = vm.state.first { it.filter.network == CardNetwork.Any }
        assertEquals(all.totalDeals, back.deals.size); assertTrue(!back.filter.narrowed)
        vm.setNetwork(all.networks.last()); vm.setNetwork(CardNetwork.Any)
        assertEquals(CardNetwork.Any, vm.state.first { it.filter.network == CardNetwork.Any }.filter.network, "the Any chip clears the choice")
    }

    @Test fun theDayChipsKeepDealsForThatDayAndTappingTheChosenDayTurnsItOff() = runTest(timeout = limit) {
        val env = Env(); assertTrue(env.get<SyncCoordinator>().syncAll())
        val vm = env.vm<CardOffersViewModel>(backgroundScope, null)
        val all = vm.state.first { !it.loading && it.deals.isNotEmpty() }
        assertEquals(CardOffers.weekdayOf(env.now), all.today, "the chips mark today in Pakistan time")
        assertNull(all.filter.day)
        val limited = all.deals.first { it.card.days.isNotEmpty() && it.card.days.size < Weekday.entries.size }
        val on = limited.card.days.first()
        val off = Weekday.entries.first { it !in limited.card.days }
        vm.setDay(on)
        val onDay = vm.state.first { it.filter.day == on }
        assertTrue(onDay.deals.any { it.offer.id == limited.offer.id && it.card == limited.card }, "the deal shows on a day it applies")
        assertTrue(onDay.deals.all { CardOffers.appliesOn(it.card, on) })
        assertTrue(onDay.filter.narrowed)
        vm.setDay(off)
        val offDay = vm.state.first { it.filter.day == off }
        assertTrue(offDay.deals.none { it.offer.id == limited.offer.id && it.card == limited.card }, "and drops out on a day it does not")
        assertTrue(offDay.deals.all { CardOffers.appliesOn(it.card, off) })
        vm.setDay(off)
        assertEquals(all.totalDeals, vm.state.first { it.filter.day == null }.deals.size, "tapping the chosen day again shows every day")
        vm.setDay(on); vm.setDay(null)
        assertNull(vm.state.first { it.filter.day == null }.filter.day, "the Any day chip clears the choice")
    }

    @Test fun aPlaceListHoldsOnlyThatPlacesDealsAndNamesIt() = runTest(timeout = limit) {
        val env = Env(); assertTrue(env.get<SyncCoordinator>().syncAll())
        val city = env.vm<CardOffersViewModel>(backgroundScope, null).state.first { !it.loading && it.deals.isNotEmpty() }
        val place = city.deals.first().offer.merchantId
        val vm = env.vm<CardOffersViewModel>(backgroundScope, place)
        val s = vm.state.first { !it.loading && it.deals.isNotEmpty() }
        assertEquals(city.merchants[place], s.placeName)
        assertTrue(s.deals.all { it.offer.merchantId == place })
        assertEquals(city.deals.count { it.offer.merchantId == place }, s.totalDeals)
        vm.setKind(CardKind.Credit); vm.clear()
        assertTrue(vm.state.first { !it.filter.narrowed }.deals.all { it.offer.merchantId == place }, "clearing filters never leaves the place")
    }

    @Test fun yourCardsFirstLiftsTheBanksTickedInSettings() = runTest(timeout = limit) {
        val env = Env(); assertTrue(env.get<SyncCoordinator>().syncAll())
        val vm = env.vm<CardOffersViewModel>(backgroundScope, null)
        val all = vm.state.first { !it.loading && it.deals.isNotEmpty() }
        val bank = all.banks.last()
        env.get<PrefsRepository>().update { it.copy(myBanks = setOf(bank)) }
        vm.setSort(CardSort.YourCards)
        val s = vm.state.first { it.filter.sort == CardSort.YourCards && it.myBanks == setOf(bank) }
        val mine = s.deals.takeWhile { it.card.bank == bank }
        assertTrue(mine.isNotEmpty() && s.deals.drop(mine.size).none { it.card.bank == bank }, "the held bank's deals lead the list")
        assertEquals(CardBrowser.filter(all.deals, s.filter, setOf(bank)).size, s.deals.size)
    }
}
