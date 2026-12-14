# Architecture

How DealRadar is put together, and why. Companion docs: [API](API.md), [Product rules](PRODUCT_RULES.md),
[Development](DEVELOPMENT.md), [Testing](TESTING.md), [Design system](DESIGN_SYSTEM.md), [User guide](USER_GUIDE.md),
[Monetization](MONETIZATION.md), [Backend](BACKEND.md).

> Status reminder: `:core` and `:server` are built and tested (the server on the Firebase emulators only); the Compose UI in `:shared`
> compiles but has never been run; the Android and iOS projects have never been built. See the README's status table.

## 1. Shape of the project

```
DealRadar/
├── core/            Compose-free Kotlin Multiplatform library: everything except pixels
│   └── src/
│       ├── commonMain     domain, data, presentation (view-models), DI, platform interfaces
│       ├── commonTest     pure-logic + API-contract + live-API/snapshot tests (118)
│       ├── desktopMain    JVM actuals: SQLite file DB, simulated GPS, desktop actions
│       ├── desktopTest    repository + view-model + startup + live-mode tests on JVM (43)
│       ├── androidMain    Android actuals (UNVERIFIED, never compiled)
│       └── iosMain        iOS actuals (UNVERIFIED, never compiled)
├── shared/          Compose Multiplatform UI: theme, components, screens, navigation host, i18n
│   └── src/{commonMain, desktopMain, desktopTest, androidMain, iosMain}
├── server/          The real backend (JVM only): Ktor + Netty, Firebase Admin SDK, Firestore persistence (see section 11)
├── androidApp/      Android host: Application + Activity (UNVERIFIED)
└── iosApp/          SwiftUI host + XcodeGen spec (UNVERIFIED)
```

Why two library modules? `:core` has no Compose dependency, so all logic, including every view-model, is testable on a plain JVM
in seconds. `:shared` is only UI and depends on `:core`. A different UI toolkit (or a headless client) could reuse `:core`.

## 2. Layers inside `:core`

```
presentation/   view-models + Navigator          (what a screen needs, as StateFlows)
data/repo/      repositories                     (cache-first; own the StateFlows the UI observes)
data/remote/    DealRadarApi, Ktor client, BackendEngine (the rules), ApiRouter (the URL table), AdServer, EngineSnapshot, Live (real-backend wiring), SeedData (+ SeedMoreProducts: thirty more products written as a table)
data/local/     LocalStore (SQLDelight wrapper)
domain/model/   serialisable models              (Offer, Product, Redemption, UserPrefs, …)
domain/logic/   pure rules                       (visibility, score, search, alerts, validator, QR, …)
art/            FoodArt: the ten food pictures as plain path data (no drawing code, so any target can use it)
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
                                        DealRadarApi ─┬─ demo:  Ktor MockEngine ─ ApiRouter ─ BackendEngine (in memory)
                                                      └─ live:  Ktor client ── HTTPS ──▶ :server (section 11) ─ same ApiRouter + BackendEngine
```

- **Cache-first.** Repositories load the last good data from SQLite immediately, then refresh from the API in the background.
  A failed refresh keeps the cache and flips an `offline` flag the UI turns into a banner.
- **Single writer.** Only repositories write to the store; screens never touch the database or the API.
- **Sync.** `SyncCoordinator.syncAll()` refreshes the catalogue, re-snapshots saved offers, refreshes watched prices and then runs
  the alert rules. It runs at start-up, every 60 s from `AppViewModel`, on manual refresh, and after dev-tool actions.
- **Alerts on the client are a mock-stage shortcut.** Real alerts must fire while the app is closed, so in production
  `AlertEvaluator` belongs on the server; the client would only register a device token and preferences. This is **still true against the real
  backend**: it is not built.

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
  pass, sign-in, city picker, dev tools, about, merchant dashboard/editor/redeem, admin queue, admin merchants and products (lists and forms), onboarding, boost, ad balance, admin revenue).
- `Navigator.back()` pops a route; with no routes it returns to Home; at Home it returns `false` so the platform may close the app.

The UI host (`shared/.../ui/App.kt`) keeps the selected tab composed and slides routes over it with `AnimatedContent`, so a tab
keeps its place while a route is open. Back handling: Android system back via `PlatformBackHandler`, desktop Esc, and a left-edge
swipe in the shared shell (the only back gesture iOS has).

### Ads

Ads follow the same layering as everything else, and the rules are pure so they are tested without a server:

```
AdPolicy / AdPricing / AdBilling / AdEngine   domain/logic/AdEngine.kt   placement, limits, billing units, ranking (pure)
AdServer                                      data/remote/AdServer.kt    campaigns, delivery, metering, wallet ledger, report
                                                                          (inside BackendEngine; the :server module hosts the same code)
AdsRepository                                 data/repo/AdsRepository    device side: hide, daily cap, offline event queue
MerchantRepository (wallet, campaigns)        data/repo/                 merchant side
AdsViewModel / BoostViewModel / AdWalletViewModel / AdminRevenueViewModel   presentation/AdsViewModels.kt
AdCard, AdSlot, BannerAd, BoostScreen, WalletScreen, AdminRevenueScreen   shared/.../ui
```

### Catalogue admin (merchants and products)

```
CatalogValidator / PhoneNumbers               domain/logic/        pure rules, run on the device for quick feedback and again on the server
CardOffer / CardKind / Banks / CardOffers      domain/model/Models.kt, domain/logic/CardOffers.kt   bank-card discounts on an offer: the model, the card-price maths, the checks (in OfferValidator). `Offer.cardOffers` and `Offer.cardOnly` ride along in the stored offer JSON; older documents without them still load. `CardOffers.forYou` and `CardOffers.trending` order the Home and Explore card rows; `CardOffer.network` and `CardOffer.tier` (`CardNetwork`, `CardTier`) say which card, `CardOffer.days` (`Weekday`; empty means every day) says on which days, and `CardOffers.levelName`, `daysLabel`, `appliesOn` and `weekdayOf` (Pakistan time) word and test them; `CardBrowser` (domain/logic/CardBrowser.kt) flattens live offers into one deal per card and filters and sorts them for the Card offers page, driven by `CardOffersViewModel` (route `Route.CardOffers(merchantId?)`); `HomeState.cardDeals` and `SearchState.trendingCards` carry them to the screens, and `Route.Search(cardsOnly = true)` opens Explore with the card filter on
FoodArt / ArtShape                             art/FoodArt.kt   the ten food pictures (SVG path strings, fills, outlines) and `suggest(text)`, which picks one for a title by whole words. `BackendEngine.artFor` uses it to give a default-icon Food or Café draft the picture its title names. `FoodPicture` in `:shared` (`theme/Art.kt`) parses the paths with Compose's `PathParser` once, caches them, and draws them; `toSvg` exports the same shapes as an SVG for previews
MerchantInput / MerchantUpdate / ProductInput / AdminMerchant / AdminProduct / AdminProductDetail   domain/model/CatalogInput.kt
CatalogAdmin                                  data/remote/CatalogAdmin.kt   creates, edits, suspends and deletes the entities and the owner mapping (inside BackendEngine)
GET/POST/PUT/DELETE /v1/admin/merchants, /branches, /products   data/remote/ApiRouter.kt
AdminMerchantsViewModel / AdminProductsViewModel / AdminMerchantFormViewModel / AdminProductFormViewModel (create and edit) / AdminMerchantViewModel (one merchant's page) / AdminAuditViewModel (the activity log)   presentation/CatalogAdminViewModels.kt
AdminMerchantsScreen, AdminNewMerchantScreen, AdminMerchantDetailScreen, AdminProductsScreen, AdminNewProductScreen, AdminEditProductScreen, AdminAuditScreen   shared/.../ui/screens/CatalogAdminScreens.kt
```

A merchant's sign-in (the owner's Google or Apple email, normalised by `Emails.normalize`; an older owner recorded by phone still resolves) is kept in the engine's private `owners` map (stored as the `merchantOwners` collection). The host asks the engine
(`merchantOwnedBy`) when it decides an account's role, so the merchant can sign in the moment the admin saves. Roles resolve admin account first, then the `users/{account}`
document, then this map; owner numbers are returned only by the admin endpoints.

Two more things live in the engine because they must be saved with the data they describe. **The activity log** (`AuditEntry`, `Audit.kt`; `BackendEngine.record`) is a list kept newest first, capped at 5,000, written
only after an admin action succeeded and saved as the `audit` collection, so a rolled-back write takes its entry with it. **Account deletion** (`BackendEngine.deleteAccount`, `DELETE /v1/me`) erases the caller's codes, reports and sign-in number; the
`:server` route (`App.kt`) then asks an `AccountEraser` (`FirebaseAccountEraser`) to delete the `users/{phone}` document and the Firebase user, in that order, so a failure halfway can simply be repeated. On the device, `AccountRepository.deleteAccount()`
calls the server first and wipes local data only when that succeeded.

Changing things keeps three rules. (1) A merchant is **suspended** (a stored flag, `Merchant.suspended`) rather than deleted once anything customer- or money-related points at it:
deleting is refused while customers hold codes for its offers or it has ad balance or boost history (`historyOf` in the engine), so those records never vanish. Suspending moves its live offers
to `OfferState.Suspended`, which ends its boosts through the existing ad reconcile step; reinstating moves exactly those offers back. (2) A product edit matches variants and prices by
id, keeps an untouched price's `checkedAt`, and adds a history point only when a variant's lowest in-stock new total changed. (3) Deletes really delete: persistence diffs the old and new
`EngineDocs` maps, so a removed merchant, branch, offer or product is removed from Firestore too, and the reporters of removed offers are purged.

Flow: a screen asks `AdsViewModel` for ads (`POST /v1/ads/decide`, contextual only); the server returns decisions with 30-minute
tokens; the card reports a view after 1 s on screen and a tap on click; `AdsRepository` queues these in the key/value table and
`POST /v1/ads/events` bills them. Ads are never cached for later and a failed request simply shows no ads. Spend is kept in
milli-paisa; the ledger (`TopUp`, `Reserve`, `Release`) keeps `cash = balance + reserved + spend`. All ad device state lives in the
key/value table, so **Delete my data** clears it. See [MONETIZATION.md](MONETIZATION.md) and [Product rules §10](PRODUCT_RULES.md).

**Ad network (Google AdMob) for unsold positions.** The decision is a pure function, `AdPolicy.fill(index, merchantAdCount, merchantsLoaded, networkAvailable)`, so it is tested without a screen: merchant ads always take the first positions, and a network banner takes only a position left over, after the merchant ads have loaded, for at most `NETWORK_MAX_PER_SCREEN` (3) positions. The UI side is `shared/.../ui/ads/NetworkAds.kt`: an interface the platform implements, `NoNetworkAds` as the default (so desktop and the demo draw nothing), and `NetworkAdSlot`, which adds the app's own *Ad* label and collapses when the network reports it cannot fill the slot. A platform provides its `NetworkAds` through a Koin override in its entry point, exactly as `PhoneAuth` is provided, and only when the build has a banner unit; `rememberNetworkAds()` reads it with `getOrNull`. Home and the search feed consult `AdPolicy.fill` (merchants first); `BannerAd` (every strip) consults `AdPolicy.stripFill(slot, merchantAdCount, networkAvailable, networkFailed)`, which puts the network banner first at Home's 320x100 size and falls back to the merchant ad at the same index when the build has no network or `NetworkAds.hasFailed("screen-slot")` is true. Each strip's banner is kept under a `screen-slot` key (`BannerAd(screen = ...)`), so two pages never share one native view. Android implements it in `androidApp/.../AdMobNetworkAds.kt`; iOS in `shared/src/iosMain/.../IosNetworkAds.kt` over a Swift `BannerView` bridge. Neither platform file has been compiled. The server cannot see which build a shopper has, so the privacy policy follows the `ADMOB_ENABLED` setting.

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
| One rules engine (`BackendEngine`) hosted two ways: in-process for the demo, behind real HTTP in `:server` | Whole app works with no backend; the demo and the real server cannot drift apart; the contract is tested against both | The server inherits the engine's shape: in-memory working copy, one writer (see section 11) |
| Logic in a Compose-free module | Fast, deterministic JVM tests of nearly everything | Two modules to wire |
| Plain-Kotlin view-models and navigator | Same code on three platforms, trivially testable | No Android `SavedStateHandle`/process-death restore; the back stack is not persisted |
| JSON blobs in SQLite | Flexible while models change | No SQL over blob fields; migrations still needed |
| English text as the i18n key | Screens read naturally; missing translation falls back to English | Editing an English string orphans its translation (keep keys and Urdu in sync) |
| Procedural artwork (gradient + glyph) | No image assets or network | Real merchant photography will need an image loader |

## 10. Known gaps

- The session token is stored in the app database. Move it to Android Keystore / iOS Keychain before production.
- No process-death restoration of navigation state.
- No local database migrations.
- The real backend exists but has run only against the Firebase emulators (see [BACKEND.md](BACKEND.md)): no live Firebase project, no deploy, no Docker build.
  Still missing on it: App Check; server-side alerts and push; scaling beyond one instance; a way for an admin to delete the account of someone who has lost their number;
  a real payment provider (an admin records payments by hand).
- AdMob: the Android and iOS banner code is uncompiled; no EEA/UK consent flow (Google's UMP), no iOS App Tracking Transparency prompt, no SKAdNetwork list; it uses Google's "legacy" Android SDK; fixed-size banners only ([MONETIZATION.md](MONETIZATION.md) section 8).
- Ads: no authenticated event delivery on the server either (the client-supplied `deviceId` is trusted; add App Check) and no invalid-traffic
  detection beyond per-device caps; see [MONETIZATION.md](MONETIZATION.md) §7.
- UI never executed; Android/iOS never built, including their Google and Apple sign-in code (see README).

## 11a. No-server mode (`data/direct` in `:core`)

The same `BackendEngine` that the demo and the server run is created **inside the app**, filled from Firestore over its REST API (Ktor, so no Firebase SDK and the same code on Android, iOS and desktop), and an admin's changes are written back.

```
screens -> KtorDealRadarApi -> in-process HTTP engine -> DirectBackend -> PersistentEngine -> BackendEngine
                                                              \-> RestDocStore -> FirestoreRest -> Firestore (HTTPS)
```

- **`DirectBackend`** answers `/v1` requests. The caller's role comes from the Firebase ID token (`FirebaseClaims` reads it on the phone: project, issuer, verified email, Google or Apple provider) plus `users/{email}`, read with the person's own token and cached 5 minutes (a failed lookup is never cached as "shopper": it is retried after 20 seconds, and at sign-in it fails with 503 `role_unavailable` and the reason). The phone stores the role it was told, so `AuthRepository.refreshRole()` asks again at app start, every five minutes and whenever Me opens. Sign-in always refreshes it.
- **Freshness.** Every admin write also writes `meta/catalog`. A phone reads that one document at most every 30 seconds and reloads the catalogue only if its update time moved. After an admin's own write it records the new marker, so it does not reload what it already has.
- **Sample data.** `POST /v1/admin/sample-data` writes the built-in catalogue into an empty database (409 otherwise). With `?missing=1` it is the “Add what's new” action: `ensureFresh(force, reload = true)` re-reads every public collection even when the marker has not moved (a hand edit in the console never moves it), then only the sample documents not already in `publicDocs` are committed, so existing documents are never overwritten or deleted. With `?refresh=1` it is the “Refresh all sample data” action: the same forced re-read, then every sample document in a public collection that differs from `publicDocs` is committed (overwriting edits to it and re-creating any that were deleted); documents under ids the sample does not use are never in that set, so an admin's own documents are untouched. The admin sees a confirm step first.
- **`DirectCache` / `LocalDirectCache`.** The last public catalogue and its marker are kept in the phone's `kv` table, split into pieces of about 200,000 characters (Android cannot read a row above about 2 MB) and saved in one transaction. A restart then costs one read while nothing changed, and an offline start shows the last copy. Admin-only data is never stored there.
- **What is durable.** `RestDocStore` reads and writes only `merchants, branches, products, offers, sellerPrices, priceHistory` (anyone may read; an admin writes) and `merchantOwners, audit` (admin only). Codes, reports, ad metering, wallet and campaigns stay in the phone's memory. `persistWhen` persists only an admin's calls.
- **Protection is Firestore's, not the app's.** `firebase/firestore.direct.rules` lets anyone read the catalogue and only an admin (verified Google or Apple email whose `users/{email}` has `role: admin`) write it; a modified app cannot change that. The rules on the phone only decide which screens to show.
- **Not readable.** If Firestore cannot be read the app answers 503 instead of an empty catalogue, so its offline cache survives. A 404 whose message says the database "does not exist" is reported as such; a missing document is not an error.
- **Host wiring.** Android picks the mode in `DealRadarApplication` (server if `BACKEND_URL`, demo if `-Pdealradar.demo=true` or no Firebase project, otherwise direct). It sends the web API key and, for a key restricted to the app, `X-Android-Package` and `X-Android-Cert` (the signing certificate's SHA-1). iOS does the same with `X-Ios-Bundle-Identifier` from `ContentView.swift`.
- **Limits.** Everything that needs a trusted server (ad billing, wallet, single-use codes, merchants publishing for themselves) is not shared between phones here. See [NO_SERVER.md](NO_SERVER.md).

## 11. The real backend (`:server`)

`:server` is a JVM-only module (Ktor + Netty) that hosts the same `ApiRouter` and `BackendEngine` as the demo, so the contract and the rules are shared, not copied. It adds three things:

- **Identity.** `FirebaseTokenVerifier` checks each Bearer token with the Firebase Admin SDK; `AccountKeys` turns the token into the account key (the phone number, or the lower-case email only for a verified `google.com` / `apple.com` sign-in); `UserDirectory` (Firestore `users/{account}` plus the `ADMIN_PHONES` and `ADMIN_EMAILS` variables, cached for a minute, then the owner emails admins attached to merchants, looked up fresh each time)
  turns the verified account into a role. An invalid token, or one with neither a phone number nor a verified Google or Apple email, is anonymous. On the device, the platform's Firebase SDK signs the person in behind the
  common `PhoneAuth` interface (`socialProviders` / `signInWith` for Google on Android and Apple on iOS, plus `idToken` and `signOut`; its older `sendCode` / `confirmCode` are no longer called by any screen). The sign-in screen shows one button per provider and no phone box. `platformSocialProviders()` says which providers a platform offers (Android Google, iOS Apple, desktop both) and `AuthRepository` uses it when the build has no `PhoneAuth`: the demo build's buttons open one clearly-labelled sample shopper instead of a real account; `LiveDealRadarApi` wraps the Ktor client and calls `POST /v1/auth/session` after sign-in.
- **Persistence.** `PersistentEngine` is a single-writer, write-through wrapper. The engine's state lives in memory behind one mutex; `EngineSnapshot` splits it into one document per entity
  (`{json, updatedAt}` at `collection/id`). A change to money, accounts, offers or codes is written to the database in one atomic batch (at most 450 writes) **before** the reply; if the write fails,
  memory rolls back to the last committed documents and the caller gets 503. Ad events and reports are flushed in the background every 2 seconds and on shutdown. Each start loads every document.
  `DocStore` is the seam: `FirestoreDocStore` in production, `InMemoryDocStore` in tests.
- **Public pages.** `LegalPages` serves `/privacy` and `/delete-account` (plus the script `/assets/delete-account.js`) from plain HTML in `server/src/main/resources/web`, filled in from environment variables
  (`SiteConfig`: who runs the service, a contact address, the Firebase web API key). Values are HTML-escaped, a template with a missing value is an error, and the Firebase configuration sits in a JSON block with `<`
  escaped. The delete page runs a Google pop-up in the browser (compat SDK from `gstatic.com`, pinned), then calls `DELETE /v1/me` with the ID token: it adds no new server rule. Hosting rewrites the three paths to Cloud Run
  (`firebase.json`); the pages are cacheable and never framed. The app learns the site's address from `BackendConfig` (`LegalLinks`) and shows **Me → Privacy policy** only against a real backend.
- **Production rules.** `EngineConfig.Production` turns off self-serve top-ups, demo campaigns and anonymous reports, and the demo endpoints are not routed.

```
:server ──depends on──▶ :core (domain, ApiRouter, BackendEngine, AdServer, EngineSnapshot)
   App.kt (Ktor routes, body limit, /healthz, /v1/auth/session)   Auth.kt (token + roles)
   Persistence.kt (PersistentEngine, DocStore)                    FirestoreStores.kt (Firestore adapters)   Main.kt (wiring, seeding, shutdown hook)
   LegalPages.kt (/privacy, /delete-account) + resources/web      ServerConfig.kt (environment, SiteConfig)
   DemoSeeding.kt (the one-off `seed-demo`: sample catalogue into an empty database; `seed-demo-ads`: made-up sample boosts onto it)
```

Consequences to keep in mind: exactly one instance may run, because two would each hold their own copy and overwrite the other's changes; scaling out means moving each rule onto Firestore transactions.
The ledger and ad history grow without bound and are all loaded at start. Hosting, deployment and operations are in [BACKEND.md](BACKEND.md).
