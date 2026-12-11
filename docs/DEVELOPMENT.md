# Development guide

> Read the status table in the [README](../README.md) first. The shared logic has been built and tested; the Compose UI has been type-checked but never
> run; the Android and iOS projects have never been built. The steps below for those parts are what *should* work, not what has been seen working.

## Prerequisites

| For | You need |
|---|---|
| Everything | JDK 17+ (the Kotlin JVM target is 17). The Gradle wrapper (8.14.3) downloads Gradle itself on first use |
| Desktop app and tests | nothing else |
| The real backend (`:server`) | JDK 17+. To run it locally with no Google account: Node.js and `firebase-tools` for the Auth and Firestore emulators. To deploy: a Firebase project on Blaze, `gcloud` and `firebase-tools` (see [BACKEND.md](BACKEND.md)) |
| Android | Android Studio or the Android SDK (`ANDROID_HOME`, or `sdk.dir` in `local.properties`), platform 36 |
| iOS | macOS with Xcode, and [XcodeGen](https://github.com/yonaskolb/XcodeGen) (`brew install xcodegen`) |

## Commands

```bash
./gradlew :core:desktopTest                 # logic, repositories, view-models (298 tests)
./gradlew :server:test                      # the real backend (139 tests; 18 of them need the Firebase emulators and are skipped without them)
./gradlew :server:installDist               # package the server: server/build/install/dealradar-server/bin/dealradar-server
./gradlew :shared:compileKotlinDesktop      # type-check the whole UI (fast)
./gradlew :shared:desktopRun                # run the desktop app (phone-sized window; Esc = back)
DEALRADAR_DB=:memory: ./gradlew :shared:desktopRun   # same, with a throwaway database
./gradlew :shared:desktopTest -Pdealradar.render=true  # offscreen screenshots to shared/build/shots (opt-in)
./gradlew :androidApp:installDebug          # Android (needs an SDK; see below)
./gradlew :shared:packageDistributionForCurrentOS      # desktop installer (dmg / msi / deb); standard Compose task, not run here

cd iosApp && xcodegen && open iosApp.xcodeproj         # iOS: then Run in Xcode
```

If `./gradlew` says "Permission denied" (the wrapper script may not be executable after a checkout), run `bash ./gradlew …` or `chmod +x gradlew`.

Running the real backend on your machine (emulators in one terminal, the server in another) and building the apps against a backend are in [BACKEND.md](BACKEND.md):

```bash
firebase emulators:start --only auth,firestore --project demo-dealradar
FIRESTORE_EMULATOR_HOST=127.0.0.1:8080 FIREBASE_AUTH_EMULATOR_HOST=127.0.0.1:9099 FIREBASE_PROJECT_ID=demo-dealradar \
  ADMIN_PHONES=+923009990000 SEED_DEMO_DATA=true PORT=8081 ./gradlew :server:run
./gradlew :androidApp:installDebug -Pdealradar.backendUrl=https://YOUR_PROJECT_ID.web.app   # needs androidApp/google-services.json
```

The demo build has **no admin account**, so this is also how you try the admin screens: put your own number (`+92...`, no spaces) in `ADMIN_PHONES` instead of `+923009990000` and sign in with it against that server. Against a real Firestore, `./gradlew :server:run --args="set-admin 03001234567"` makes a number an admin (see [BACKEND.md](BACKEND.md) "Making yourself an admin").

`./gradlew :server:run --args=seed-demo` puts the 60-product sample catalogue into an **empty** Firestore (the emulator, or your project with `GOOGLE_APPLICATION_CREDENTIALS` set) and exits; see [BACKEND.md](BACKEND.md) ("Putting data in"). `./gradlew :server:run --args=seed-demo-ads` then adds eight made-up sponsored campaigns (and made-up wallet money) to a database that already holds the catalogue, so merchants' ads show on your own server; it refuses if ads or wallet entries already exist (staging only).

The server also serves the privacy policy and the web delete page (`/privacy`, `/delete-account`). They need `OPERATOR_NAME`, `CONTACT_EMAIL` and `FIREBASE_WEB_API_KEY` to be complete (and `ADMOB_ENABLED=true` when the published app contains Google AdMob); without them they still render, with red "not set" markers. Edit the text in `server/src/main/resources/web/` (see [BACKEND.md](BACKEND.md) step 6), and bump `LegalPages.POLICY_UPDATED` when the policy changes.

**Trying the WhatsApp sign-in without Meta.** With the emulators running, start the server with `WHATSAPP_DEV_LOG_CODES=true` and `FIREBASE_WEB_API_KEY=anything` (and no `WHATSAPP_*` Meta settings). Codes are then written to the server log instead of being sent, so you can read one and type it into the app. The setting is ignored unless an emulator host variable is set, so it cannot leak codes on a real project. The app side needs a build with a backend address (`-Pdealradar.backendUrl=...`), which the Android app cannot yet point at the emulators (BACKEND.md, "Running it on your machine"); the server tests exercise the whole flow against the Auth emulator instead.

The desktop database lives in `~/.dealradar/dealradar.db`; delete it, or set `DEALRADAR_DB=:memory:`, for a clean start. Me → Developer tools →
"Wipe local data" does the same from inside the app.

### Android modules are opt-in

`settings.gradle.kts` includes `:androidApp` (and applies `android-target.gradle` in `:core` and `:shared`) only when an Android SDK is detected, or
when you pass `-Pdealradar.android=true`. That keeps the desktop build and the tests working on machines with no SDK (CI containers, for example).
If you work on Android, put `sdk.dir=/path/to/Android/sdk` in `local.properties` (git-ignored).

## Repository layout

```
core/                       Compose-free Kotlin Multiplatform library (JVM "desktop", Android, iOS)
  commonMain/kotlin/com/dealradar/
    domain/model/           Models.kt (Offer, Merchant, Product, Redemption, …), Draft.kt (merchant input), Ads.kt (campaigns, wallet, revenue)
    art/                    FoodArt.kt (the ten food pictures as path data; no Compose)
    domain/logic/           pure rules: OfferRules, DealScore, SearchEngine, ProductMatcher, AlertEvaluator, PriceInsights,
                            OfferValidator, Nearby, GeoAndFormat, QrCode, AdEngine (AdPolicy, AdPricing, AdBilling, AdEngine)
    data/remote/            Api.kt (the /v1 contract), Http.kt (Ktor client + MockEngine), ApiRouter.kt (the URL table), BackendEngine.kt (the rules),
                            AdServer.kt, EngineSnapshot.kt (state <-> documents), Live.kt (real-backend wiring, PhoneAuth), WhatsAppApi.kt + WhatsAppAuth.kt (sign-in codes through WhatsApp: wire types, token keeping and renewal), SeedData.kt, SeedMoreProducts.kt (30 more products as a table)
    data/local/             LocalStore.kt over the SQLDelight schema in commonMain/sqldelight/.../DealRadarDb.sq
    data/repo/              Catalog / User / Merchant / Ads repositories (cache-first StateFlows)
    presentation/           view-models, Navigator and Route
    platform/               Platform.kt: interfaces + expect declarations
    di/                     CoreModule, PresentationModule, AppStart (createAppKoin)
  androidMain / iosMain / desktopMain   one actual per platform binding
  commonTest / desktopTest

shared/                     Compose Multiplatform UI
  commonMain/kotlin/com/dealradar/ui/
    App.kt                  DealRadarApp: shell, tabs, route host, nav pill, toasts
    theme/                  Theme.kt (tokens, typography, shapes), Art.kt (procedural artwork, `FoodPicture`, `PicturePlace`)
    common/                 reusable components, charts, QR view, Koin access (koinVm), back handling
    screens/                one file per area
    i18n/                   Strings.kt (tr, LanguageProvider), Urdu.kt
  desktopMain/              DesktopMain.kt (window + Esc), desktop back handler
  androidMain/ iosMain/     back handler; iOS MainViewController
  desktopTest/              RenderSmokeTest (opt-in)

server/                     The real backend (JVM): Ktor + Netty, Firebase Admin SDK, Firestore
  src/main/kotlin/com/dealradar/server/    App.kt (routes), Auth.kt (token check, roles), Persistence.kt (PersistentEngine, DocStore),
                                           FirestoreStores.kt, Main.kt (wiring, shutdown, the seed-demo, seed-demo-ads and set-admin commands), DemoSeeding.kt, AdminCommand.kt, ServerConfig.kt, Ids.kt,
                                           LegalPages.kt (the privacy policy and web delete page; their HTML, CSS and JS are in src/main/resources/web)
                                           WhatsAppRoutes.kt, WhatsAppCodes.kt, WhatsAppSignIn.kt, MetaCloud.kt, HttpPoster.kt (sign-in codes through WhatsApp)
  src/test/kotlin/com/dealradar/server/    contract, persistence, real-HTTP, production-mode and emulator tests

androidApp/                 Application + MainActivity, manifest, resources, FirebasePhoneAuth.kt, AdMobNetworkAds.kt (never compiled)
iosApp/                     project.yml (XcodeGen) + SwiftUI host that embeds the Compose view controller, FirebasePhoneAuthBridge.swift, AdMobBannerBridge.swift (never compiled)
Dockerfile, firebase.json, .firebaserc, firebase/    deployment: Cloud Run image, Hosting rewrite, Firestore rules (see BACKEND.md)
docs/                       the documents listed in the README
```

Dependency direction: `androidApp` / `iosApp` / desktop `main` → `:shared` → `:core`, and `:server` → `:core`. `:core` never depends on Compose, so all rules and view-models are testable on
the JVM without a UI, and the server reuses the same rules.

## Conventions

- **Rules are pure functions.** Time is a parameter (`now: Instant`), never read inside a rule. Put new rules in `domain/logic`, with tests in `commonTest`.
- **Repositories are the only writers** of the local store; they publish `StateFlow`s. Screens never talk to the API or database directly.
- **View-models** are plain classes taking a `CoroutineScope` as their first constructor parameter, registered as Koin `factory`s and created in Compose with
  `koinVm<T>(args…)`. State is exposed as `StateFlow`s; user actions are methods.
- **Money** is `Money(minor: Long, currency = "PKR")` in minor units (paisa; `Money.rupees(r)` is the helper) formatted with `Fmt`; **time** is `kotlinx-datetime` and Pakistan time via `Pkt`.
- **User-visible text** is `tr("English", "name" to value)`; never concatenate translated fragments.
- **Colours / spacing / shapes** come from `Dr.c`, `Sp` and the theme shapes; no raw hex values in screens.
- **Nothing in a screen should cover the happy path only:** add loading, empty, error and offline states.
- Platform code goes behind the interfaces in `Platform.kt`; shared code never imports Android, UIKit or AWT.

## Recipes

### Add a screen

1. Add a `Route` (a `data object` or a `data class` with arguments) in `presentation/Navigation.kt`.
2. If it needs state, write a view-model in `presentation/…ViewModels.kt` and register a `factory { (s: CoroutineScope, …) -> … }` in
   `di/PresentationModule.kt`.
3. Write `XyzScreen` in `shared/.../ui/screens/`, getting the view-model with `koinVm<XyzViewModel>(args)`.
4. Add the branch to the `when` in `App.kt`'s route host (the compiler flags it if you forget).
5. Push it with `nav.push(Route.Xyz)`. Add a view-model test in `PresentationTests.kt`.

### Add or change user-visible text

Write the English with `tr("…")`. For Urdu add `"English text" to "اردو"` to `Urdu.kt` (keep `{placeholders}` unchanged). Missing entries fall back to English, so
nothing breaks if you skip it.

### Add an API endpoint

1. Add the method to `DealRadarApi` and document the route in its header comment (`data/remote/Api.kt`).
2. Implement it in `BackendEngine` (including its error cases) and route it once in `ApiRouter.kt`; the demo's `MockEngine` and the real server both use that router. Then add the client call in `KtorDealRadarApi` and delegate it in `LiveDealRadarApi` (`Live.kt`).
3. If the endpoint changes anything that must outlive a restart, make sure `EngineSnapshot` covers it (and keep money, accounts, offers and codes in the "saved before the reply" group in `PersistentEngine`).
4. Decide who may call it (anyone, anyone signed in, a merchant, or an admin), call `require(...)` first thing in the engine method, and add the route to the table in `AccessRightsTests.kt` and to `docs/PRODUCT_RULES.md` §18: a route nobody listed there is a route nobody decided on.
5. Update `docs/API.md`, and add a test in `ApiTests.kt` (and in `server/.../ContractTests.kt` if its behaviour differs on the real server).
6. Call it from a repository, not directly from a screen.

### Change ad prices, limits or placement

All the numbers are in `AdPolicy` (placement, caps, view dwell) and `AdPricing` (bid, budget, top-up and duration limits) in `domain/logic/AdEngine.kt`. Change them
there, update `AdTests.kt`, and keep [docs/PRODUCT_RULES.md](PRODUCT_RULES.md) §10 and [docs/MONETIZATION.md](MONETIZATION.md) in step.

### Change a product rule

Edit the rule in `domain/logic`, update or add the test in `LogicTests.kt`, and update `docs/PRODUCT_RULES.md` and any user-facing explanation (About
screen, `docs/USER_GUIDE.md`). The numbers in the docs are copied from code, so keep them in step.

### Add or change a food picture

A picture is a list of shapes in `core/.../art/FoodArt.kt`: an absolute-coordinate SVG path (`M L Q C A Z` only), a fill and/or an outline, on a 100 x 100 box, with colours as `0xAARRGGBB`. Add the name to `FoodArt.names`, give it keywords in `FoodArt.suggest` (whole words; add a look-alike to the "does not match" cases in `FoodArtTests`), add its glyph to the offer editor's picker in `MerchantScreens.kt`, and use it in `SeedData` if a sample offer sells it (a test fails if a picture is used by no sample offer, or on a non-food offer).

To look at them without running the app (the Compose UI cannot be rendered in some environments):

```
DEALRADAR_ART_DIR=/tmp/art ./gradlew :core:desktopTest --tests '*FoodArtPreview*'
```

writes one SVG per picture and a `sheet.html` into that folder; open the sheet in a browser. Without the variable the test does nothing.

### Add a platform binding

Add the interface to `platform/Platform.kt`, implement it in each target's `…Platform.kt` and register it in that target's `platformModule()`. Add a fake in
`TestEnv.kt` so tests don't need the platform.

### Change the database schema

Edit `DealRadarDb.sq`. The store keeps domain objects as JSON blobs plus a key-value table, so most changes need no migration; a *table* change does need an
SQLDelight migration file for installed apps. Persisted JSON is decoded leniently (unknown keys ignored, failures return `null`), so adding a field with a
default is safe.

### Bump versions

All versions are in `gradle/libs.versions.toml`. Keep Kotlin, the Compose compiler plugin (same version as Kotlin) and Compose Multiplatform aligned, then run
`:core:desktopTest` and `:shared:compileKotlinDesktop`. The AGP and `androidx.activity` versions were never resolved in the authoring environment; if sync
complains, bump them. The Android library DSL in `core/android-target.gradle` and `shared/android-target.gradle` (`com.android.library` + `androidTarget()`, as in the repository you
pushed) has not been built by the authoring sandbox; check the current Android KMP plugin docs if sync fails.

### Google AdMob (ads for spots no merchant bought)

The common code is `shared/.../ui/ads/NetworkAds.kt` (an interface, `NoNetworkAds` as the default, and the labelled `NetworkAdSlot`) and the pure rules `AdPolicy.fill` (Home, search: merchants first) and `AdPolicy.stripFill` (every other page's strip: the banner first, a merchant as the fallback; pass a distinct `screen` to `BannerAd` on a new page); a platform adds a `NetworkAds` through a Koin override, the way `PhoneAuth` is added. Android: set `dealradar.admobAppId`, `dealradar.admobBannerUnitId` and optionally `dealradar.admobTestDevices` in `~/.gradle/gradle.properties`; debug builds always use Google's sample IDs. iOS: `ADMOB_APP_ID` and `ADMOB_BANNER_UNIT_ID` under `settings.configs` in `iosApp/project.yml`. With no banner unit the app is merchant-ads-only. **None of the Android and iOS code has been compiled.** Full steps: [MONETIZATION.md](MONETIZATION.md) section 8.

### Go to a real backend

The backend exists: set it up and deploy it by following [BACKEND.md](BACKEND.md), then build the apps with the backend address (Android `-Pdealradar.backendUrl=…`, iOS
`DealRadarBackendURL`) and the Firebase config files. The `INTERNET` permission is already in the Android manifest. What is still to do: move the session token to the
Keystore / Keychain, App Check, and server-side alerts and push. See `docs/API.md` for the contract each endpoint must honour. Notification
delivery, QR scanning and analytics are not implemented.

## Troubleshooting

| Symptom | Likely cause |
|---|---|
| `Could not resolve androidx.collection:collection:…` / `androidx.arch.core:…` | Your network blocks `dl.google.com`. Compose Multiplatform needs Google Maven for the runtime classpath; allow it or use a mirror. (This is why the UI has never been run in the authoring environment.) |
| `SDK location not found` | Set `ANDROID_HOME`, or `sdk.dir` in `local.properties`, or build without Android (don't pass `-Pdealradar.android=true`) |
| Android sync fails in `android-target.gradle` | The Android KMP library DSL changed; see the file's comment |
| iOS: unresolved reference in `IosPlatform.kt` | Expected on the first Mac build; the CoreLocation / UIKit / UserNotifications interop was written without a compiler |
| Tests hang or time out | Don't wrap real-thread work in `withTimeout` inside `runTest`; see `docs/TESTING.md` |
| Stale state on desktop | Delete `~/.dealradar/dealradar.db` or use `DEALRADAR_DB=:memory:` |
| Wrapper download fails | Run with a system Gradle ≥ 8.14, or fix the proxy / `distributionUrl` in `gradle/wrapper/gradle-wrapper.properties` |
