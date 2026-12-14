package com.dealradar.di

import app.cash.sqldelight.db.SqlDriver
import com.dealradar.data.local.LocalStore
import com.dealradar.data.direct.DirectBackend
import com.dealradar.data.direct.DirectConfig
import com.dealradar.data.direct.LocalDirectCache
import com.dealradar.data.remote.AppMode
import com.dealradar.data.remote.BackendConfig
import com.dealradar.data.remote.LegalLinks
import com.dealradar.data.remote.DealRadarApi
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.data.remote.LiveDealRadarApi
import com.dealradar.data.remote.PhoneAuth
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
import com.dealradar.platform.platformSocialProviders
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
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
    single { AppMode(live = getOrNull<BackendConfig>() != null || getOrNull<DirectConfig>() != null, direct = getOrNull<BackendConfig>() == null && getOrNull<DirectConfig>() != null) }
    single { LegalLinks(getOrNull<BackendConfig>()?.baseUrl) }
    // "No server" mode: the rules run on the phone and Firestore is read and written straight from it. Only built when the host app supplies a DirectConfig.
    single {
        DirectBackend(
            get<DirectConfig>(),
            HttpClient(platformHttpEngine()) { expectSuccess = false; install(HttpTimeout) { connectTimeoutMillis = 10_000; requestTimeoutMillis = 25_000; socketTimeoutMillis = 25_000 } },
            clock = { get<DevClock>().now() },
            cache = LocalDirectCache(get()),
        )
    }
    single<DealRadarApi> {
        val config = getOrNull<BackendConfig>()
        val direct = getOrNull<DirectConfig>()
        when {
            config != null -> {
                val phoneAuth = get<PhoneAuth>()
                // The ID token is asked for on every request: the Firebase SDK hands back a cached one and refreshes it when it is about to expire.
                LiveDealRadarApi(KtorDealRadarApi(liveHttpClient(config.baseUrl, platformHttpEngine()), token = { phoneAuth.idToken() }), phoneAuth)
            }
            direct != null -> {
                val phoneAuth = get<PhoneAuth>()
                LiveDealRadarApi(KtorDealRadarApi(get<DirectBackend>().httpClient(), token = { phoneAuth.idToken() }), phoneAuth)
            }
            else -> KtorDealRadarApi(mockHttpClient(get(), get()), token = { get<SessionHolder>().token() })
        }
    }

    single { AuthRepository(get(), get(), get(), getOrNull<PhoneAuth>(), platformSocialProviders()) }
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
