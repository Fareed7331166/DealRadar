package com.dealradar.di

import app.cash.sqldelight.db.SqlDriver
import com.dealradar.data.local.LocalStore
import com.dealradar.data.remote.AppMode
import com.dealradar.data.remote.BackendConfig
import com.dealradar.data.remote.LegalLinks
import com.dealradar.data.remote.DealRadarApi
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.data.remote.LiveAuth
import com.dealradar.data.remote.LiveDealRadarApi
import com.dealradar.data.remote.LiveHttp
import com.dealradar.data.remote.PhoneAuth
import com.dealradar.data.remote.WhatsAppAuth
import com.dealradar.data.remote.liveHttpClient
import com.dealradar.data.remote.MockBackend
import com.dealradar.data.remote.NetworkConditions
import com.dealradar.data.remote.mockHttpClient
import com.dealradar.data.repo.AccountRepository
import com.dealradar.data.repo.AdsRepository
import com.dealradar.data.repo.AlertsRepository
import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.CatalogRepository
import com.dealradar.data.repo.CompareRepository
import com.dealradar.data.repo.DeckRepository
import com.dealradar.data.repo.IdGen
import com.dealradar.data.repo.LocationRepository
import com.dealradar.data.repo.MerchantRepository
import com.dealradar.data.repo.MessageBus
import com.dealradar.data.repo.PrefsRepository
import com.dealradar.data.repo.SavedRepository
import com.dealradar.data.repo.SearchRepository
import com.dealradar.data.repo.SessionHolder
import com.dealradar.data.repo.SyncCoordinator
import com.dealradar.data.repo.WalletRepository
import com.dealradar.data.repo.WatchlistRepository
import com.dealradar.db.DealRadarDb
import com.dealradar.platform.AppClock
import com.dealradar.platform.DevClock
import com.dealradar.platform.TrustedClock
import com.dealradar.platform.platformHttpEngine
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Data-layer graph. By default the API is the in-memory [MockBackend] behind a Ktor MockEngine (demo mode). When the host
 * app also provides a [BackendConfig] and a [PhoneAuth] (see `createAppKoin(overrides)`), the app talks to the real
 * backend instead, signing in with Firebase phone auth. Nothing above the API interface changes.
 */
fun coreModule(): Module = module {
    single { DevClock() }
    single { NetworkConditions() }
    single { TrustedClock() }
    single<AppClock> { get<TrustedClock>() }
    single { MessageBus() }
    single { IdGen() }
    single { MockBackend(clock = { get<DevClock>().now() }) }

    single { DealRadarDb(get<SqlDriver>()) }
    single { LocalStore(get()) }
    single { PrefsRepository(get()) }
    single { SessionHolder(get()) }
    single { AppMode(live = getOrNull<BackendConfig>() != null) }
    single { LegalLinks(getOrNull<BackendConfig>()?.baseUrl) }
    // The one HTTP client for the real backend (null in demo mode), shared by the API and the WhatsApp sign-in.
    single { LiveHttp(getOrNull<BackendConfig>()?.let { liveHttpClient(it.baseUrl, platformHttpEngine()) }) }
    // Null in demo mode. Its own calls need no sign-in, so it has a client of its own that sends no token.
    single { LiveAuth(get<LiveHttp>().client?.let { WhatsAppAuth(KtorDealRadarApi(it, token = { null }), get()) }) }
    single<DealRadarApi> {
        val live = get<LiveHttp>().client
        if (live == null) {
            KtorDealRadarApi(mockHttpClient(get(), get()), token = { get<SessionHolder>().token() })
        } else {
            val phoneAuth = get<PhoneAuth>()
            val whatsApp = get<LiveAuth>().whatsApp
            // The ID token is asked for on every request. A WhatsApp sign-in renews its own; otherwise the Firebase SDK hands back a cached
            // one and refreshes it when it is about to expire.
            LiveDealRadarApi(KtorDealRadarApi(live, token = { whatsApp?.idToken() ?: phoneAuth.idToken() }), phoneAuth, whatsApp)
        }
    }

    single { AuthRepository(get(), get(), get(), getOrNull<PhoneAuth>(), get<LiveAuth>().whatsApp) }
    single { CatalogRepository(get(), get(), get(), get()) }
    single { LocationRepository(get(), get()) }
    single { SavedRepository(get(), get()) }
    single { WatchlistRepository(get(), get(), get()) }
    single { AlertsRepository(get(), get(), get()) }
    single { WalletRepository(get(), get(), get()) }
    single { SearchRepository(get(), get(), get(), get()) }
    single { CompareRepository(get(), get(), get()) }
    single { MerchantRepository(get(), get(), get()) }
    single { AdsRepository(get(), get(), get(), get()) }
    single { DeckRepository(get()) }
    single { AccountRepository(get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { SyncCoordinator(get(), get(), get(), get(), get(), get(), get(), get(), get()) }
}
