# DealRadar

A Kotlin Multiplatform deals and price-comparison app for Lahore: one shared codebase (logic **and** UI) for Android, iOS and
desktop, built from *DealRadar_KMP_Expanded_Build_Guide.pdf* and extended with extra features.

By default it runs against a **built-in mock server** (a contract-first `/v1` API served in-process by Ktor's `MockEngine`),
so every flow works with no backend, and every state can be demonstrated from the in-app developer tools.

It can run on **Firebase alone, with no server at all**: the app reads and writes your **Firestore** directly, an admin adds merchants, products and offers
inside the app, and every other phone shows them. This is the default whenever `androidApp/google-services.json` is present. Follow
**[docs/NO_SERVER.md](docs/NO_SERVER.md)** (about 10 minutes, free Spark plan).

It can also run against a **real backend**: the `:server` module (Ktor on Cloud Run behind Firebase Hosting) keeps its data in
**Firestore** and signs people in with **Google (Android and the web) or Apple (iOS)**, through Firebase Authentication. There is no phone number and no code to type. It runs the same rules as the mock. See
[docs/BACKEND.md](docs/BACKEND.md) for what you must set up and what is untested.

> **Read "Status: what is and isn't verified" before relying on any of this.** Short version: the shared logic is built
> and tested (367 core tests and 126 server tests, 0 failures; 31 of the server tests need the Firebase emulators); the Compose UI is
> type-checked but has **never been run**; the Android and iOS projects, including their Firebase code, are written but have
> **never been built**; the real backend has run only against the Firebase emulators, never a live Firebase project.

---

## Status: what is and isn't verified

The code was written in a sandbox where Google's Maven repository (`dl.google.com`) was blocked and there was no Android
SDK or macOS. That decides what could be checked:

| Part | State | Evidence |
|---|---|---|
| `:core` (domain, data, repos, view-models, DI, backend rules, mock server, QR encoder) | **Built and tested** on the JVM | `./gradlew :core:desktopTest` → 366 tests, 0 failures |
| `:server` (the real backend: Ktor, Firestore, Firebase token checks) | **Built and tested on the Firebase emulators** | `./gradlew :server:test` → 126 tests, 0 failures (95 run anywhere; the other 31 need the emulators, see [docs/TESTING.md](docs/TESTING.md)); the packaged binary ran against the emulators with real phone-code tokens. **Never run against a live Firebase project, never deployed**; the Dockerfile has never been built |
| Google (Android) and Apple (iOS) sign-in | **Unverified: never compiled** | `FirebasePhoneAuth.kt` (the Firebase session), `GoogleSignIn.kt`, the Swift bridge and `AppleSignIn.swift` and the Gradle / Xcode changes were written without an SDK or a Mac. Credential Manager and Sign in with Apple are untested |
| QR encoder | **Verified against an independent decoder** | Matrices for several payloads decoded correctly with `zxing-cpp` (byte mode, EC level M, versions 1–3, ≤ 42 bytes) |
| `:shared` Compose UI, desktop target | **Compiles** against the real Compose APIs. **Never run.** | `:shared:compileKotlinDesktop` succeeds. Rendering needs `androidx.collection` / `androidx.arch.core` from Google Maven, which the sandbox could not fetch, so no screen has ever been drawn. Layout, animation, gestures and visual polish are untested. |
| `RenderSmokeTest` (offscreen screenshots of every screen) | **Written and compiles; never executed** | Opt-in: `./gradlew :shared:desktopTest -Pdealradar.render=true`. Expect to tune its settle times. |
| Android (`androidApp`, `core/androidMain`, `shared/androidMain`) | **Unverified: never compiled** | No Android SDK / Google Maven. AGP and `androidx.activity` versions are from memory. `android-target.gradle` now uses `com.android.library` + `androidTarget()` (as in the repository you pushed); I have not built it. |
| Ads UI (Boost form, ad balance, revenue, sponsored cards) | **Compiles on desktop; never run** | Same limitation as the rest of `:shared`. The ad rules, ledger and view-models behind it are tested (46 tests). |
| Google AdMob banners (Android, iOS) | **Written, never compiled or run** | The fill rule and the privacy-policy wording are tested; the Android and iOS glue could not be built here (no Android SDK, no Mac, no Google Maven). See [docs/MONETIZATION.md](docs/MONETIZATION.md) section 8 |
| Payments (ads) | **Mock only: no real money moves** | See [docs/MONETIZATION.md](docs/MONETIZATION.md) for what real collection needs |
| iOS (`iosApp`, `core/iosMain`, `shared/iosMain`) | **Unverified: never compiled** | No macOS. The CoreLocation / UIKit / UserNotifications interop in particular will probably need small fixes. |
| Gradle wrapper | Generated (8.14.3); its download was not exercised | |
| Urdu translation | **First pass, no native-speaker review** | ~510 strings; 31 strings (mostly long explanatory paragraphs and developer-tool text) are left in English |

**Version choice:** Kotlin 2.1.21 and Compose Multiplatform 1.8.2 are the newest versions that could be resolved from
Maven Central alone. On a normal machine you can bump them (see `gradle/libs.versions.toml`; keep Kotlin, the Compose
compiler plugin and Compose Multiplatform aligned).

---

## Run it

Requirements: JDK 17+. Android Studio (or the Android SDK) for Android, a Mac with Xcode for iOS.

```bash
# Shared logic: verified
./gradlew :core:desktopTest

# Desktop app (phone-sized window, Esc = back). Not yet run: see the status table
./gradlew :shared:desktopRun
DEALRADAR_DB=:memory: ./gradlew :shared:desktopRun   # throwaway database instead of ~/.dealradar/dealradar.db

# Offscreen screenshots of every screen to shared/build/shots (never executed)
./gradlew :shared:desktopTest -Pdealradar.render=true

# Android (unverified). The Android modules are included only when an SDK is detected
# (ANDROID_HOME / ANDROID_SDK_ROOT / local.properties sdk.dir) or with -Pdealradar.android=true
./gradlew :androidApp:installDebug

# iOS (unverified)
brew install xcodegen && cd iosApp && xcodegen && open iosApp.xcodeproj   # then Run
```

### Demo data and accounts

(Demo mode only. Against a real backend, sign-in is a real Google or Apple account and roles come from the server: see [docs/BACKEND.md](docs/BACKEND.md).)

- Sign-in is **Continue with Google** (Android; the desktop build shows both buttons) or **Continue with Apple** (iOS). In the demo they open one fixed **sample shopper**, with no Google or Apple account involved and a banner that says so. There is no phone number and no code to type. The demo merchant has its own one-tap button on the merchant screens.
- Any number signs in as a normal consumer. **`+92 300 0000001`** is the demo **merchant** (the merchant screens also have a one-tap demo button).
  **The demo has no admin account at all**: nobody can become an admin by signing in to it, so the admin screens can't be opened in the demo build. To try them, run the real server
  against the Firebase emulators with your own number in `ADMIN_PHONES` (see [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md)).
- **Me → Developer tools** drives the mock server: go offline, move the server clock forward (offers really expire, alerts
  fire), tick the market (prices move, a flash deal may appear), replay onboarding, wipe local data.

---

## What's in the app

From the guide: onboarding with a city picker and waitlist, optional location with an in-app rationale, home feed, search,
offer detail with source/verification/freshness, product comparison with delivery-inclusive totals and price history, price
alerts, saved deals, one-time redemption codes with merchant-side redeem, merchant dashboard and offer editor, and an admin
review queue.

Added on top:

- **Admin catalogue tools** (Me → DealRadar team, shown only to a signed-in admin): **Merchants** and **Products** screens. An admin adds a merchant
  (details, a first branch and the owner's Google or Apple email, which signs in as that merchant at once) and a product (variants, specs and seller prices
  that show up in Compare). Tapping a merchant opens its page: edit the details and the owner's email, **suspend** it (its offers
  leave the public feed, it can't publish offers and its offers can't be approved until it is reinstated) or reinstate it, add, edit and remove branches, or delete it (refused once it has claimed codes, ad balance or
  boosts: suspend it instead). Tapping a product opens an editor for its details, variants and seller prices: a later price update
  keeps the history, an unchanged price keeps its old "checked" time unless you tick "I have just checked these prices", and a delete asks twice.
  See [docs/USER_GUIDE.md](docs/USER_GUIDE.md).
- **Activity log** (Me → DealRadar team → Activity log): who changed what and when, for every admin change, review decision and recorded payment. Admin only, newest first, 5,000 entries kept.
- **A 60-product sample catalogue you can put into your own Firestore** with one command, `./gradlew :server:run --args=seed-demo` (60 products in 7 categories, with prices from local shops, online stores and marketplaces and a 90-day price history; 28 merchants, 110 offers, each product with a live offer that opens its price comparison; 633 documents). It writes only into an empty database and never overwrites. A second command, `./gradlew :server:run --args=seed-demo-ads`, adds eight made-up sponsored campaigns (with made-up wallet money) so merchants' ads show on your own server right away; a real server otherwise starts with none and fills the ad spots only as merchants pay. Firestore has a free plan; the rest of the backend needs a billing account: what is free and what is not is in [docs/BACKEND.md](docs/BACKEND.md) ("What it costs, and the free plan").
- **Who may do what**: shoppers, merchants and admins are told apart by the server, never by the app. An admin is an email in the server's `ADMIN_EMAILS` list (or a number in `ADMIN_PHONES`, for an earlier phone account), or a Firestore `users/+92...` (or `users/you@example.com`) document with `role: admin` (`./gradlew :server:run --args="set-admin 03001234567"`, or with an email, writes that document for you from your own computer); a merchant is a `users` document naming a real merchant, or the owner email an admin entered when adding the merchant in the app; everyone else who signs in is a shopper. Roles do not stack, a merchant reaches only its own business, and a test calls every route of the shared URL table as each role. See [docs/PRODUCT_RULES.md](docs/PRODUCT_RULES.md) §18.
- **Sign in with Google (Android, and the web delete page) or Apple (iOS), and nothing else: the app has no phone box and no code.** The server trusts an email only from a verified Google or Apple sign-in; an account made by phone in an earlier version stays separate. The Android and iOS code has never been compiled, Apple token revocation on deletion is not built, and the buttons are not the official branded ones: see [docs/BACKEND.md](docs/BACKEND.md) "Google and Apple sign-in".
- **Privacy policy and a web "delete my account" page** (`/privacy`, `/delete-account`, served by the server): the policy is written from what the code does; the delete page confirms the account with Google and then does exactly what the in-app button does, for people who no longer have the app. They need `OPERATOR_NAME`, `CONTACT_EMAIL` and `FIREBASE_WEB_API_KEY` set. **Me → Privacy policy** opens the policy. See [docs/BACKEND.md](docs/BACKEND.md) step 6 and [docs/PRODUCT_RULES.md](docs/PRODUCT_RULES.md) §15.
- **Delete my data deletes the account.** Signed in, the app asks the server first (`DELETE /v1/me`): it erases the person's unused codes and reports, unlinks used codes, removes their Firebase sign-in and role
  document, and suspends a merchant whose only owner just left; only then is the phone wiped. Offline, nothing is deleted. See [docs/PRODUCT_RULES.md](docs/PRODUCT_RULES.md) §13.

- **Bank-card discounts**: an offer can carry up to four (bank, credit or debit, percent, most off, minimum bill), either *extra* on top of the offer or *card-only*. Shoppers see a card chip on the deal, the card price on the offer page, a **Bank card discounts** filter in Explore and **My bank cards** in Me (kept on the phone only); merchants add them in the offer editor and admins review them with the offer. The sample catalogue's card deals are made up, except eighteen on fifteen real Lahore restaurants (Jade Café, Chinatown, Bar BQ Tonight, Marco Polo at the Pearl-Continental, on or beside MM Alam Road P.F. Chang's, Café Aylanto and Spice Bazaar, and Mandarin Kitchen, Tayto Café, Kitchen Cuisine, Asian Wok, Eggspectation, The Carnivore, Loafology and Monal) with the Bank AL Habib card discounts listed for them. Only that bank's own pages gave a percentage, a cap, an end date and a Lahore outlet together; other banks' offers were found only on third-party listing sites, without end dates or with figures that disagreed, so none were added. Their figures come from web-search results that quote the bank's pages, not from the pages themselves (the bank's site could not be opened here), so each is dated, marked unverified, ends on the date the bank prints and opens the bank's page. They are not every MM Alam Road restaurant, only those whose bank offers could be sourced; add the others with **Add a merchant** and **Post an offer**. See [docs/PRODUCT_RULES.md](docs/PRODUCT_RULES.md) §16.
- **Card offers page.** One list of every live bank-card discount in the city, or at one place (reached from Home's *See all*, from **Me → My bank cards → Browse card offers**, and from *All card offers at this place* on an offer). Each row is one card on one offer: the percentage, the bank, the card level and type (for example *Visa Infinite · Debit*), the place, what it takes off at most, the smallest bill, whether it is *only with this card* or *extra on top*, and how long is left. Filter by bank (several at once), credit or debit, card network, card level and day of the week; sort by biggest discount, ending soon, or your own cards first. A merchant can now say which card network (Visa, Mastercard, UnionPay, PayPak), level (Classic, Gold, Platinum, Titanium, Signature, Infinite) and days of the week a card discount is for, and the bank list grew from 15 to 21 issuers (HBL Islamic, MCB Islamic, Al Baraka, BankIslami, Easypaisa, PayPak). The idea came from a bank-card deals site, which could only be read through web-search summaries; none of its offer data was copied.
- **Card discounts on Home and in Trending.** Home has a **Card discounts** row (the deals that take a bank card's discount, the cards you hold first, with the price you would pay); Explore's idle page has a **Trending card deals** row under the trending searches (the most saved ones); Home's row has a *See all* that opens the **Card offers** page (below). Sponsored offers get no lift in either row. The rows are small cards with the picture, the bank and the percentage.
- **Food pictures on food offers.** A pizza offer shows a pizza, a burger offer a burger, and so on: ten hand-drawn vector pictures (pizza, burger, fries, coffee, a dish, a karahi on flames, naan, ice cream, cake, a wrap), drawn in the app, not photographs, so they need no download and no licence. A merchant can choose one in the offer editor, and the server picks one for a food or café offer that kept the default icon when its title names the dish. See [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md).
- **Radar** tab: animated radar of nearby deals plus a stylised map and a list, with radius and category filters.
- **Deal Deck**: swipe cards to save or skip deals, with undo and a "caught up" state.
- **"Good time to buy"** insight on price history (needs ≥ 7 data points over ≥ 14 days, otherwise says "not enough data")
  with a suggested alert target.
- **Transparent Radar Score** with its five components shown (discount depth, verification, freshness, closeness, popularity), and *honest-discount* rules (a headline "% off" is shown only when it can
  be derived honestly; sponsored listings are labelled and never boosted).
- **Ads ("Boost") for revenue**: merchants pay to promote one live offer in labelled *Ad* spots (cards on Home and in search, plus ad strips on
  Explore, offer detail, Radar, Saved, Alerts, Compare, Me and the Deal Deck; on Home one card after every second section, up to five, and up to four in search; on Me one strip after every second settings card), from a
  prepaid ad balance (CPM or CPC, budget, daily limit, pause/stop with unused budget returned). Ads are contextual only (city,
  search words, category), never change ranking or the Radar Score, and can be hidden. An admin revenue screen separates
  earned revenue from cash held for merchants. **Payments are mocked**; [docs/MONETIZATION.md](docs/MONETIZATION.md) explains how to
  collect real revenue.
- **Google AdMob banners on every ad spot.** Every page's ad strip (Explore, offer detail, Radar, Saved, Alerts, Compare, Me, the Deal Deck) shows the
  same 320x100 Google banner Home shows, and a merchant's ad, drawn as the same card Home uses, takes the strip only when Google has nothing for it or the build has no AdMob (the desktop app and the demo, since Google has no ad SDK for desktop).
  On Home's cards and in search results a merchant's ad still comes first and Google fills the leftover spots (at most 3 per screen; a banner Google can't
  fill collapses; each carries the app's own *Ad* label). It asks for
  non-personalised ads. The rule is tested; **the Android and iOS code has never been compiled or run** (no Android SDK, no Mac, no route to
  Google's Maven). Debug builds always use Google's test IDs, release builds use yours, and with none set the app shows merchant ads only.
  The privacy policy switches to disclosing Google's ad software when the server has `ADMOB_ENABLED=true`. Setup, Play and App Store
  declarations, consent in Europe, and what is missing: [docs/MONETIZATION.md](docs/MONETIZATION.md) section 8.
- **Alerts inbox** with a 4-pushes-a-day cap, quiet hours and an optional daily digest.
- **Wallet / pass**: real scannable QR codes (built-in encoder), single-use codes (`DR-XXXX-XXXX`), live redeemed state.
- Reminders before a deal ends, report-a-problem flow, share text, undo on removals, fuzzy search with suggestions and
  recent searches.
- **Urdu with right-to-left layout**, light / dark / system theme, floating pill navigation, procedural artwork (no image
  assets or network needed), offline cache with an offline banner.

---

## Documentation

| Document | What it covers |
|---|---|
| [docs/USER_GUIDE.md](docs/USER_GUIDE.md) | Every screen and feature, the developer tools and a 5-minute demo script |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Modules, layers, data flow, navigation, time, DI, platform bindings |
| [docs/API.md](docs/API.md) | The `/v1` contract: endpoints, errors, offer lifecycle, review rules, how the real backend differs |
| [docs/NO_SERVER.md](docs/NO_SERVER.md) | **Start here: run on Firebase only, no server.** Create Firestore, publish the rules, Google sign-in, make yourself admin, add data in the app, check it on a second device, free-plan limits |
| [docs/RUN_BACKEND.md](docs/RUN_BACKEND.md) | *(Advanced: needs your own server.)* **Run the backend so the app shows your Firebase data**: a step-by-step checklist (key, seed Firestore, start the server, point the Android app at it, check it, Google sign-in, fixes) |
| [docs/FREE_PLAN.md](docs/FREE_PLAN.md) | **The free Firebase (Spark) plan**: how to confirm the app really shows Firestore data, what is free and what is not, the one-time console set-up |
| [docs/CARD_OFFER_SOURCES.md](docs/CARD_OFFER_SOURCES.md) | **Card offers by bank**: where each bank publishes them, what was found, why only Bank AL Habib is in the sample, how to add another bank's offer |
| [docs/BACKEND.md](docs/BACKEND.md) | **The real backend**: Firebase Hosting + Cloud Run + Firestore + Google and Apple sign-in; setup, deploy, roles, data, payments, limits, what is untested |
| [docs/PRODUCT_RULES.md](docs/PRODUCT_RULES.md) | Every business rule with its numbers: visibility, score, freshness, validation, alerts, search, insights, codes |
| [docs/MONETIZATION.md](docs/MONETIZATION.md) | The ads product, how money flows, **how to collect revenue** (payments, tax, app-store rules), what is mock, what to build next |
| [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md) | Colour tokens with measured contrast, type, spacing, motion, components, i18n/RTL, accessibility gaps |
| [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) | Setup, commands, layout, conventions, recipes, troubleshooting |
| [docs/TESTING.md](docs/TESTING.md) | Test inventory, harness, patterns, what is *not* covered, first-run QA checklist |
| [docs/PUBLISHING.md](docs/PUBLISHING.md) | Putting the repository on GitHub |

---

## Architecture

```
core/     Compose-free Kotlin: domain models and rules, repositories, SQLDelight store, the backend engine and its mock
          host (Ktor MockEngine), view-models, Koin DI, platform interfaces.   Targets: JVM (desktop), Android, iOS
server/   The real backend (JVM): Ktor + Netty, Firebase Admin SDK, Firestore persistence. Reuses core's rules.
shared/   Compose Multiplatform UI: design system, screens, navigation host, i18n.   Entry points per platform
androidApp/  Android host (Application + Activity)         iosApp/  SwiftUI host (XcodeGen project)
```

- **Contract-first API.** `DealRadarApi` talks to `/v1/...`. The rules live in `BackendEngine` and the URL table in `ApiRouter`; both
  are hosted two ways: in the app behind a Ktor `MockEngine` (demo mode, with simulated latency and an offline switch), and by the
  `:server` module behind real HTTP with Firestore persistence. The app picks the real one when it is given a backend address
  (`AppMode.live`), and then hides the demo banner, demo sign-ins and developer tools.
- **Cache-first repositories** expose `StateFlow`s; screens render the cache immediately and refresh in the background.
- **View-models** are Koin factories taking a `CoroutineScope` first, so the UI owns their lifetime
  (`koinVm<T>(args)` in Compose, `koin.get<T> { parametersOf(scope, …) }` in tests).
- **Navigation** is a small plain-Kotlin back stack (`Navigator`), identical on all platforms and unit-testable.
- **Time:** expiry and "checked N ago" use a server-corrected clock, so a wrong device clock can't revive an expired offer.
- **Localisation:** `tr("English text", "k" to v)`: the English text is the key; Urdu lives in
  `shared/.../i18n/Urdu.kt`; anything missing falls back to English.
- **Platform bindings** (database driver, location, share/open/copy, notifications) hide behind small interfaces with one
  implementation per target (`platformModule()`).
- `createAppKoin()` builds the graph for every entry point.

### Tests

**`:core` (367).** 273 in `commonTest` (pure logic; 36 cover the no-server mode (reading and writing Firestore over REST, the freshness check, the on-phone copy and an admin posting an offer, and a role lookup that fails never turning into "shopper"); 42 of them cover the ad rules (including which ad fills a position: merchant, network or none) and the ad API; 31 cover merchant and product creation, editing, suspension and deletion; 11 cover the admin activity log and server-side account deletion; 15 cover the live-API wiring, Google and Apple sign-in and the snapshot and production rules): offer visibility and honest-discount rules, Radar Score, search and product matching,
alert evaluator, price insight, offer validation, QR encoder, the food pictures (every drawing well-formed, the right dish picked from a title, look-alike words not matched), bank-card discounts and the Home and Trending card rows, who may call which route (every route of the shared URL table called as a visitor, a shopper, a merchant and an admin), and the `/v1` API contract (rate limits, merchant lifecycle,
single-use codes, OTP). 94 in `desktopTest` (JVM + in-memory SQLite + mock server): repositories (sync, offline cache and
expiry, saved, watchlist alerts, wallet), view-models (home, search, offer detail, compare, watchlist, radar, deck, saved,
sign-in, onboarding, account deletion, merchant editor → admin approval, cashier redeem, ads: hide / daily cap / offline queue, boost → wallet → launch, revenue report, the merchant and product forms and their edit and delete screens, the activity log screen, deleting an account with the server first), live mode (manual payments, sign-out, the policy links), the Home and Trending card rows, and app startup (plus one preview exporter for the food pictures that does nothing unless you ask it to).

**`:server` (126).** The whole API through the app's own client, roles and auth failures, persistence and rollback (including edits and deletes surviving a restart), production rules, a real Netty server over TCP, the privacy policy and delete page (19: what they say, with and without Google's ad software, escaping, headers, what is missing when unconfigured), how a phone number becomes a role (9), the `seed-demo` and `seed-demo-ads` commands (8), and 29 tests against the
Firebase Auth and Firestore emulators (including the 16 that check the no-server security rules; skipped unless `FIRESTORE_EMULATOR_HOST` and `FIREBASE_AUTH_EMULATOR_HOST` are set). Details in [docs/TESTING.md](docs/TESTING.md).

---

## Deviations and decisions worth knowing

- **"Reported" is a flag count on an offer, not a lifecycle state:** enough reports hide an offer until it is reviewed.
- The Android manifest now declares `INTERNET`, which the real backend needs. Demo mode never uses the network.

## Before this goes anywhere near production

1. **Build and run it** on an emulator/device and a Mac: the UI and the Android/iOS code have never executed.
2. **Session token storage.** The mock stage keeps the session token in the app database. Move it to the Android Keystore /
   iOS Keychain (see the note on `AuthRepository`).
3. **Real backend.** The server and Firebase sign-in are written but have only run on emulators. Do the staging checklist in
   [docs/BACKEND.md](docs/BACKEND.md) ("Before you launch"). Before publishing: set `OPERATOR_NAME`, `CONTACT_EMAIL` and `FIREBASE_WEB_API_KEY` for the privacy policy and the web delete page (plus `ADMOB_ENABLED=true` if the build you publish has Google AdMob), and have the policy read by a lawyer. Still missing there: App Check, scaling past one instance, a way to delete the account of someone who has lost their number, and a real payment provider
   ([docs/MONETIZATION.md](docs/MONETIZATION.md) §5 and §7).
4. **Urdu review** by a native speaker, and translate the remaining long paragraphs.
5. Release signing and minification for Android; app icon and launch assets for iOS.
