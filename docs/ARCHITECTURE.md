# Architecture

How DealRadar is put together, and why. Companion docs: [API](API.md), [Product rules](PRODUCT_RULES.md),
[Development](DEVELOPMENT.md), [Testing](TESTING.md), [Design system](DESIGN_SYSTEM.md), [User guide](USER_GUIDE.md),
[Monetization](MONETIZATION.md).

> Status reminder: `:core` is built and tested; the Compose UI in `:shared` compiles but has never been run; the Android and
> iOS projects have never been built. See the README's status table.

## 1. Shape of the project

```
DealRadar/
├── core/            Compose-free Kotlin Multiplatform library: everything except pixels
│   └── src/
│       ├── commonMain     domain, data, presentation (view-models), DI, platform interfaces
│       ├── commonTest     pure-logic + API-contract tests (107)
│       ├── desktopMain    JVM actuals: SQLite file DB, simulated GPS, desktop actions
│       ├── desktopTest    repository + view-model + startup tests on JVM (38)
│       ├── androidMain    Android actuals (UNVERIFIED, never compiled)
│       └── iosMain        iOS actuals (UNVERIFIED, never compiled)
├── shared/          Compose Multiplatform UI: theme, components, screens, navigation host, i18n
│   └── src/{commonMain, desktopMain, desktopTest, androidMain, iosMain}
├── androidApp/      Android host: Application + Activity (UNVERIFIED)
└── iosApp/          SwiftUI host + XcodeGen spec (UNVERIFIED)
```

Why two library modules? `:core` has no Compose dependency, so all logic, including every view-model, is testable on a plain JVM
in seconds. `:shared` is only UI and depends on `:core`. A different UI toolkit (or a headless client) could reuse `:core`.

## 2. Layers inside `:core`

```
presentation/   view-models + Navigator          (what a screen needs, as StateFlows)
data/repo/      repositories                     (cache-first; own the StateFlows the UI observes)
data/remote/    DealRadarApi, Ktor client, MockBackend, SeedData
data/local/     LocalStore (SQLDelight wrapper)
domain/model/   serialisable models              (Offer, Product, Redemption, UserPrefs, …)
domain/logic/   pure rules                       (visibility, score, search, alerts, validator, QR, …)
platform/       interfaces + expect declarations (location, actions, notifier, DB driver, clocks)
di/             Koin modules + createAppKoin()
```

Dependencies point downward only. `domain/logic` is pure (no I/O, no clock reads, `now` is always a parameter), which is
why the rules are tested exhaustively and deterministically.

### Data flow

```
Composable ──collects──▶ ViewModel.state ◀──combine── Repository StateFlows ◀── LocalStore (SQLite)
     │                                                       ▲
     └─ user action ─▶ ViewModel fun ─▶ Repository ──────────┤ write-through cache
                                              │              │
                                              ▼              │
                                        DealRadarApi ── Ktor MockEngine ── MockBackend (in memory)
```

- **Cache-first.** Repositories load the last good data from SQLite immediately, then refresh from the API in the background.
  A failed refresh keeps the cache and flips an `offline` flag the UI turns into a banner.
- **Single writer.** Only repositories write to the store; screens never touch the database or the API.
- **Sync.** `SyncCoordinator.syncAll()` refreshes the catalogue, re-snapshots saved offers, refreshes watched prices and then runs
  the alert rules. It runs at start-up, every 60 s from `AppViewModel`, on manual refresh, and after dev-tool actions.
- **Alerts on the client are a mock-stage shortcut.** Real alerts must fire while the app is closed, so in production
  `AlertEvaluator` belongs on the server; the client would only register a device token and preferences.

## 3. State and view-models

- A view-model is a plain class taking a `CoroutineScope` first (`abstract class ViewModel(scope)` in `presentation/Base.kt`).
  No Android `ViewModel`, no lifecycle types: the same class runs on every target and in tests.
- In Compose, `koinVm<T>(args)` (in `shared/.../ui/common/Koin.kt`) creates one with the composition's
  `rememberCoroutineScope()`, so leaving a screen cancels its work. Arguments become Koin parameters after the scope and also act
  as `remember` keys. In tests, `koin.get<T> { parametersOf(testScope, …) }`.
- Each screen exposes one immutable `State` data class (a `StateFlow`) and plain functions for intents. One-shot events (navigation,
  "finished") go through `Effects<T>` so they are not replayed on recomposition.
- Global singletons (repositories, `Navigator`, `MessageBus`) come from `koinGet<T>()`.
- `MessageBus` carries toast messages from anywhere (`UiMessage(text, kind, actionLabel, actionId)`); the app shell shows them and
  handles the action ids `"alerts"` and `"undo-save"`.

## 4. Navigation

`presentation/Navigation.kt` is a ~40-line, platform-independent back stack:

- `Tab { Home, Explore, Radar, Saved, Me }` — the current tab.
- `Route` — a sealed interface of full-screen destinations pushed above the tabs (offer detail, compare, search, alerts, deck,
  pass, sign-in, city picker, dev tools, about, merchant dashboard/editor/redeem, admin queue, onboarding, boost, ad balance, admin revenue).
- `Navigator.back()` pops a route; with no routes it returns to Home; at Home it returns `false` so the platform may close the app.

The UI host (`shared/.../ui/App.kt`) keeps the selected tab composed and slides routes over it with `AnimatedContent`, so a tab
keeps its place while a route is open. Back handling: Android system back via `PlatformBackHandler`, desktop Esc, and a left-edge
swipe in the shared shell (the only back gesture iOS has).

### Ads

Ads follow the same layering as everything else, and the rules are pure so they are tested without a server:

```
AdPolicy / AdPricing / AdBilling / AdEngine   domain/logic/AdEngine.kt   placement, limits, billing units, ranking (pure)
AdServer                                      data/remote/AdServer.kt    campaigns, delivery, metering, wallet ledger, report
                                                                          (inside MockBackend; a real backend replaces it)
AdsRepository                                 data/repo/AdsRepository    device side: hide, daily cap, offline event queue
MerchantRepository (wallet, campaigns)        data/repo/                 merchant side
AdsViewModel / BoostViewModel / AdWalletViewModel / AdminRevenueViewModel   presentation/AdsViewModels.kt
AdCard, AdSlot, AdBanner, BannerAd, BoostScreen, WalletScreen, AdminRevenueScreen   shared/.../ui
```

Flow: a screen asks `AdsViewModel` for ads (`POST /v1/ads/decide`, contextual only); the server returns decisions with 30-minute
tokens; the card reports a view after 1 s on screen and a tap on click; `AdsRepository` queues these in the key/value table and
`POST /v1/ads/events` bills them. Ads are never cached for later and a failed request simply shows no ads. Spend is kept in
milli-paisa; the ledger (`TopUp`, `Reserve`, `Release`) keeps `cash = balance + reserved + spend`. All ad device state lives in the
key/value table, so **Delete my data** clears it. See [MONETIZATION.md](MONETIZATION.md) and [Product rules §10](PRODUCT_RULES.md).

## 5. Persistence

SQLDelight, one schema (`core/src/commonMain/sqldelight/com/dealradar/db/DealRadarDb.sq`):

| Table | Holds |
|---|---|
| `entity_cache(kind, id, json, cached_at)` | the catalogue (offers, merchants, branches, products) as JSON blobs |
| `saved_offer` | saved deals with a snapshot of the offer, so they work offline |
| `watch_item` | watched variants/offers with targets |
| `recent_search` | recent queries |
| `redemption` | the user's one-time codes |
| `alert_event` | the alert inbox |
| `kv` | key/value: preferences, session, deck dismissals, … |

Models are stored as JSON blobs (`kotlinx.serialization`), which keeps the schema stable while the models evolve. The trade-off is that
you cannot query inside a blob; if a screen ever needs SQL filtering over a field, promote that field to a column.

Database location: desktop `~/.dealradar/dealradar.db` (override with `DEALRADAR_DB=/path` or `:memory:`); Android `dealradar.db` in the
app's database directory; iOS `dealradar.db` via the native driver. **There are no migrations yet**: the first schema change needs a
`.sqm` migration file (and, on desktop, a bump of the `PRAGMA user_version` handling in `DesktopPlatform.kt`).

## 6. Time

Three clocks, all injected:

- `TrustedClock` — device time plus the offset last observed against the server's `serverTime`. All expiry decisions and "checked N
  ago" labels use it, so a wrong device clock cannot revive an expired offer, and offline sessions stay consistent with the last sync.
- `DevClock` — the *mock server's* clock. The dev tools can push it forward (e.g. +24 h) so offers really expire and alerts really fire.
- `Pkt` — Asia/Karachi (UTC+5, no DST). "Valid until 31 Dec" means the instant the next day starts in PKT.

## 7. Platform bindings

`platformModule()` is an `expect` function; each target supplies one `actual` binding four things:

| Binding | Desktop (verified on JVM) | Android (unverified) | iOS (unverified) |
|---|---|---|---|
| `SqlDriver` | JDBC SQLite file / in-memory | `AndroidSqliteDriver` | `NativeSqliteDriver` |
| `LocationProvider` | simulated fix in Gulberg, Lahore | `LocationManager` + runtime permission via the Activity | `CLLocationManager` |
| `PlatformActions` | browser / clipboard | Intents + `ClipboardManager` | `UIApplication.openURL`, `UIActivityViewController`, `UIPasteboard` |
| `LocalNotifier` | prints to stdout | `NotificationManager` (asks `POST_NOTIFICATIONS` on first alert) | `UNUserNotificationCenter` (asks on first alert) |

Android reaches the app context and the permission launcher through the `AndroidHost` object (set by the Application and the Activity).

## 8. Start-up

Every host calls `createAppKoin()` (`core/.../di/AppStart.kt`) once and passes the result to `DealRadarApp(koin)` (`shared/.../ui/App.kt`).
It builds the data graph first, reads `onboardingDone` from saved preferences, then loads the presentation module with
`Navigator(startOnboarding = !onboardingDone)`. There is no global Koin: the `Koin` instance travels through `LocalKoin`.

## 9. Decisions and trade-offs

| Decision | Why | Cost |
|---|---|---|
| In-process mock server behind a real `/v1` contract | Whole app works with no backend; contract can be tested; swap is one line | The mock is not a model of production scale or failure modes (only latency and an offline switch) |
| Logic in a Compose-free module | Fast, deterministic JVM tests of nearly everything | Two modules to wire |
| Plain-Kotlin view-models and navigator | Same code on three platforms, trivially testable | No Android `SavedStateHandle`/process-death restore; the back stack is not persisted |
| JSON blobs in SQLite | Flexible while models change | No SQL over blob fields; migrations still needed |
| English text as the i18n key | Screens read naturally; missing translation falls back to English | Editing an English string orphans its translation (keep keys and Urdu in sync) |
| Procedural artwork (gradient + glyph) | No image assets or network | Real merchant photography will need an image loader |

## 10. Known gaps

- The session token is stored in the app database. Move it to Android Keystore / iOS Keychain before production.
- No process-death restoration of navigation state.
- No migrations, no real backend, fixed demo OTP.
- Ads: the ad server is a mock. No real payments, no authenticated event delivery (the client-supplied `deviceId` is trusted) and no
  invalid-traffic detection beyond per-device caps; see [MONETIZATION.md](MONETIZATION.md) §7.
- UI never executed; Android/iOS never built (see README).
