package com.dealradar.di

import com.dealradar.presentation.*
import kotlinx.coroutines.CoroutineScope
import org.koin.core.module.Module
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module

/**
 * View-models are factories that take their [CoroutineScope] as the first parameter, so the UI controls lifetime:
 * `koin.get<HomeViewModel> { parametersOf(scope) }`.
 */
fun presentationModule(startOnboarding: Boolean): Module = module {
    single { Navigator(startOnboarding) }
    factory { (s: CoroutineScope) -> AppViewModel(s, get(), get(), get(), get(), get(), get(), get()) }
    factory { (s: CoroutineScope) -> OnboardingViewModel(s, get(), get(), get()) }
    factory { (s: CoroutineScope) -> AuthViewModel(s, get()) }
    factory { (s: CoroutineScope) -> SettingsViewModel(s, get(), get(), get(), get(), get(), get()) }
    factory { (s: CoroutineScope) -> DevToolsViewModel(s, get(), get(), get(), get(), get(), get(), get()) }
    factory { (s: CoroutineScope) -> HomeViewModel(s, get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    factory { (s: CoroutineScope, q: String, c: com.dealradar.domain.model.Category?, cards: Boolean) -> SearchViewModel(s, get(), get(), get(), get(), get(), get(), get(), q, c, cards) }
    factory { (s: CoroutineScope) -> RadarViewModel(s, get(), get(), get(), get()) }
    factory { (s: CoroutineScope) -> DeckViewModel(s, get(), get(), get(), get(), get(), get(), get()) }
    factory { (s: CoroutineScope, id: String) -> OfferDetailViewModel(s, id, get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    factory { (s: CoroutineScope, id: String, v: String?) -> CompareViewModel(s, id, v, get(), get(), get(), get()) }
    factory { (s: CoroutineScope) -> SavedViewModel(s, get(), get(), get(), get()) }
    factory { (s: CoroutineScope) -> WatchlistViewModel(s, get(), get(), get(), get(), get()) }
    factory { (s: CoroutineScope) -> WalletViewModel(s, get(), get(), get()) }
    factory { (s: CoroutineScope, id: String) -> PassViewModel(s, id, get(), get(), get(), get()) }
    factory { (s: CoroutineScope) -> AlertsViewModel(s, get(), get()) }
    factory { (s: CoroutineScope) -> MerchantViewModel(s, get(), get(), get()) }
    // (scope, offerId?, forMerchantId?): the last one is only given when an admin posts for a merchant (no-server mode)
    factory { p -> MerchantEditorViewModel(p.get<CoroutineScope>(0), p.values.getOrNull(1) as String?, get(), get(), get(), get(), get(), p.values.getOrNull(2) as String?) }
    factory { (s: CoroutineScope) -> MerchantRedeemViewModel(s, get(), get(), get()) }
    factory { (s: CoroutineScope) -> AdminViewModel(s, get(), get(), get()) }
    factory { (s: CoroutineScope, p: com.dealradar.domain.model.AdPlacement) -> AdsViewModel(s, p, get(), get()) }
    factory { (s: CoroutineScope, offerId: String) -> BoostViewModel(s, offerId, get(), get(), get()) }
    factory { (s: CoroutineScope, merchantId: String?) -> CardOffersViewModel(s, merchantId, get(), get(), get()) }
    factory { (s: CoroutineScope, suggested: Long?) -> AdWalletViewModel(s, suggested, get(), get(), get()) }
    factory { (s: CoroutineScope) -> AdminRevenueViewModel(s, get(), get(), get()) }
    factory { (s: CoroutineScope) -> AdminMerchantsViewModel(s, get(), get()) }
    factory { (s: CoroutineScope) -> AdminSampleDataViewModel(s, get(), get()) }
    factory { (s: CoroutineScope) -> AdminMerchantFormViewModel(s, get(), get(), get()) }
    factory { (s: CoroutineScope) -> AdminProductsViewModel(s, get(), get()) }
    factory { (s: CoroutineScope) -> AdminAuditViewModel(s, get(), get()) }
    factory { (s: CoroutineScope, id: String?) -> AdminProductFormViewModel(s, id, get(), get(), get()) }
    factory { (s: CoroutineScope, id: String) -> AdminMerchantViewModel(s, id, get(), get(), get()) }
}

/** The complete graph for an app: data layer + presentation + the platform bindings supplied by each target. */
fun appModules(startOnboarding: Boolean): List<Module> = listOf(coreModule(), com.dealradar.platform.platformModule(), presentationModule(startOnboarding))
