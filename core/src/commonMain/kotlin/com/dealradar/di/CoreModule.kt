package com.dealradar.di

import app.cash.sqldelight.db.SqlDriver
import com.dealradar.data.local.LocalStore
import com.dealradar.data.remote.DealRadarApi
import com.dealradar.data.remote.KtorDealRadarApi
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
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Data-layer graph. Today the API is the in-memory [MockBackend] behind a Ktor MockEngine. To go live, bind
 * [DealRadarApi] to `KtorDealRadarApi(HttpClient(<engine>) { defaultRequest { url(BASE) } }, token)` instead.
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
    single<DealRadarApi> { KtorDealRadarApi(mockHttpClient(get(), get()), token = { get<SessionHolder>().token() }) }

    single { AuthRepository(get(), get(), get()) }
    single { CatalogRepository(get(), get(), get(), get()) }
    single { LocationRepository(get(), get()) }
    single { SavedRepository(get(), get()) }
    single { WatchlistRepository(get(), get(), get()) }
    single { AlertsRepository(get(), get(), get()) }
    single { WalletRepository(get(), get(), get()) }
    single { SearchRepository(get(), get(), get(), get()) }
    single { CompareRepository(get(), get(), get()) }
    single { MerchantRepository(get(), get()) }
    single { AdsRepository(get(), get(), get(), get()) }
    single { DeckRepository(get()) }
    single { AccountRepository(get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { SyncCoordinator(get(), get(), get(), get(), get(), get(), get(), get(), get()) }
}
