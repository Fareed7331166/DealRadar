# Testing

## What exists and what it proved

| Suite | Where | Count | Runs on | Verified |
|---|---|---|---|---|
| Pure logic and the `/v1` contract | `core/src/commonTest` | 182 | any target (run on JVM) | Yes, all pass |
| Repositories, view-models, startup, live mode | `core/src/desktopTest` | 59 | JVM + in-memory SQLite + mock server | Yes, all pass |
| The real backend | `server/src/test` | 63 (54 run anywhere, 9 need the Firebase emulators) | JVM; the 9 also need the Auth and Firestore emulators | Yes, all pass (see "Server tests") |
| UI render smoke test | `shared/src/desktopTest/.../RenderSmokeTest.kt` | 1 | JVM, offscreen Skia | **Never executed** (opt-in) |
| Android / iOS | none | 0 | - | - |

Total executed: **241 core tests, 0 failures** (`./gradlew :core:desktopTest`) and **63 server tests, 0 failures** (`./gradlew :server:test`: 54 run without the emulators, 62 with them; see "Server tests").

### `commonTest`

| File | Covers |
|---|---|
| `LogicTests.kt` (45) | money/time/distance formatting, offer visibility and expiry in PKT, report-based suspension, honest headline percent, "verified requires a review", freshness, score bounds and explanation, search (typos, Roman-Urdu, partial match, filters, sorts, pagination, suggestions), product matching (variants, near-identical models, missing attributes), alert rules (targets, 5 % drops, preferences, reminders, quiet hours/digest, daily cap, new-nearby), offer validation |
| `ApiTests.kt` (17) | the `/v1` contract through the real Ktor client: feed pagination, unlaunched cities, category filter, search, ended = 410, offline → typed error, report rate limit and 3-flag removal, merchant draft → submit → approve → public, server-side validation, editing a live offer, ownership, anonymous redemption, single-use merchant-scoped codes, code expiry, OTP, compare, market tick |
| `AdTests.kt` (34) | `AdRulesTests` (11, pure): search slot positions (never first, none in short lists), banner candidates (two offered, an excluded one is replaced), budget estimates, exact billing in milli-paisa, validation messages in order, CPM vs CPC ranking by expected revenue, weak deals earn less than their bid, pacing, things that must never serve, one ad per merchant and placement limits, search relevance. `AdApiTests` (23, through the real client): at most two distinct live ads on Home, banner requests (distinct merchants, billed like any other), hidden/capped campaigns not returned, one impression billed once, a tap needs a view and bills only on CPC, unknown/expired tokens never billed, one device can't inflate a bill, merchants never billed for their own traffic, top-ups idempotent and range-checked, merchant-only endpoints, reserve on create and refund on stop, underfunded boost refused, server-side boost rules, pause/resume, budget used ends a boost and the money adds up, daily limit, offer ended / in review / removed, **cash collected = balance + reserved + spend**, simulated traffic through the real metering, **ads never change organic results or Radar Scores** |
| `InsightTests.kt` (7) | "good time to buy" verdicts and suggested targets |
| `LiveAndSnapshotTests.kt` (11) | `LiveApiTests` (5): every Firebase phone failure becomes a message a person can act on; after Firebase confirms a code the server is asked for the role; the ID token is fetched per request (refreshed tokens are used, signed-out sends none); the base URL joins cleanly with or without a trailing slash; the demo simulation hooks do nothing against a real server. `SnapshotAndProductionRulesTests` (6): the whole engine survives a snapshot round trip with stable documents; a person who already reported still counts once after a restart; production has no free money, no fake campaigns and no anonymous reports; only an admin can record a payment and a repeated reference counts once; reports are rate limited per person, not for everyone; redemption codes never repeat after a restart |
| `CatalogAdminTests.kt` (42) | adding, then changing, merchants and products, the activity log and deleting an account. `CatalogValidatorTests` (6, pure): every problem is reported at once with where it is, owner numbers are normalised, locations far from a launched city are refused, price and size limits, spec parsing. `CatalogAdminEngineTests` (9): only an admin can create; a new merchant can sign in immediately and publish an offer an admin approves; duplicate names, a taken or demo or operator admin number, and bad input are refused and change nothing; products get variants, prices, history and appear in Compare; documents round-trip through a restart, including who owns which merchant. `CatalogAdminApiTests` (1): the four routes through the real HTTP client. `CatalogAdminChangeTests` (14): only an admin can edit or delete; editing a merchant and replacing its owner number (the old number stops being a merchant); refused edits change nothing; suspending takes offers out of the feed and ends boosts, blocks publishing, un-pausing and approvals, is idempotent and reinstating restores exactly what it took (a merchant-paused offer stays paused); a never-traded merchant deletes cleanly with everything it owned; a merchant with claimed codes or ad history is refused deletion; branches add, edit and remove with the last-branch and branch-in-use rules; a product edit keeps ids, keeps an untouched price's checked time, stamps a changed one, and adds history only when the lowest in-stock new price moved; variants and prices added and removed, with an id from another product refused; bad product edits change nothing; deleting a product; the whole engine still round-trips through a snapshot after edits and deletes (nothing deleted comes back). `CatalogAdminChangeApiTests` (1): the new routes through the real HTTP client. `AdminAuditTests` (6): every admin change is logged with who, what and when (and a repeated suspension or payment reference is not); review decisions and payments are logged; refused requests and reads leave no trace; only an admin can read the log and it pages newest first with no gaps; it keeps the newest 5,000 and a page is at most 500; it survives a snapshot round trip in order and keeps counting. `AccountDeletionTests` (4): an account's unused codes and reports are erased and used codes unlinked (her number appears nowhere in what the server stores, and the code's document is gone), nobody else's data is touched, and a repeat finds nothing; anonymous callers are refused and every role may delete; a merchant's only owner leaves the business suspended, unowned, and recoverable by the team; a deleted team member becomes "former team member" in the log. `AccountAndAuditApiTests` (1): `DELETE /v1/me` and `GET /v1/admin/audit` through the real HTTP client |
| `SampleCatalogueTests.kt` (8) | the made-up Lahore catalogue hangs together: at least 30 products across 7+ categories with unique ids; every variant has several sellers, a new in-stock price and a price history; no price points at a missing variant or branch, and every local shop has a branch; every product has a live offer that opens its comparison, that offer's price is one of its own branches' prices, and every offer belongs to a real merchant and its own branches; at least 12 bank-card discounts of both kinds from several banks, each passing a merchant's own card rules; and the four real restaurants copied from Bank AL Habib's pages are dated, unverified, typed as a web page rather than as checked by us, link to that page, carry no invented rating, branches or saves, and stop being live on the date the bank printed (with a fixed clock, so this is not a time bomb) |
| `CardOfferTests.kt` (14) | bank-card discounts ([PRODUCT_RULES §16](PRODUCT_RULES.md)): the card price (percentage rounded down, capped at *most off*, none below the minimum bill, none on a card-only offer or an offer with no price), cards the shopper holds, the editor's checks (unknown bank, percent range, duplicates, too many, zero cap, card-only with no card), the Explore filter and typing a bank's name, a merchant's card discounts through save, submit, review and edit-pulls-back-to-draft, surviving the snapshot a server stores, and old offers and prefs without the new fields still loading |
| `QrCodeTests.kt` (4) | QR matrices: structure, sizes, error handling. The decoding check against an independent decoder (`zxing-cpp`) was done once, outside the repo, during development |

### `desktopTest`

| File | Covers |
|---|---|
| `RepositoryTests.kt` (10) | catalogue sync and survival of a restart while offline, client-side expiry offline, saved deals with snapshots, search falling back to the cache, recent searches, watch targets → alert → notification, market moves → drop alerts and one nearby summary, the redemption wallet end to end, sign-in/connection requirements, deleting all user data |
| `PresentationTests.kt` (18) | view-models: the banks a person holds cards from (kept, removable), home (live only, ranked, offline note, interest boost), search (typos, paging, offline), offer detail (save/watch/claim/unknown/ended), compare (filters, sorts, alerts), watchlist, radar (radius/category), deck (save/skip/undo), saved (live vs ended, undo), sign-in, onboarding (unlaunched cities), account deletion (the server is asked first, and the device is wiped only after it answers; offline, nothing is deleted and they can try again; signed out, only the device is cleared), merchant editor → submit → admin approves, cashier redemption |
| `AdsPresentationTests.kt` (12) | device side of ads (hide, 6-views-a-day cap that resets by Pakistan day, offline queue sent once, fails quietly offline, **Delete my data** clears ad state), Home / Search / Banner ad view-models (dedupe vs organic, context follows the query, a banner skips the offer already on screen), Boost form validation, boost needs funds → top-up → launch, wallet error and retry, admin revenue + demo traffic |
| `LiveModeTests.kt` (6) | no backend config = demo mode; a config = the real API and manual payments; the privacy-policy and delete-page addresses are on the API's site and absent from the demo; signing out also ends the Firebase session; an admin can record a payment from the dashboard; an unknown merchant is refused with a readable message |
| `CatalogAdminPresentationTests.kt` (12) | the merchant and product forms and lists: nothing is sent while the form is invalid, every problem shows at once, a blank price is reported by the validator and non-numbers as a parse problem, creating works and the list refreshes, *add another* resets, non-admins see a locked screen, the demo admin sign-in, and the activity log screen (empty for a non-admin, newest first, pages back with no gaps or repeats). The change screens: the merchant page loads, edits and saves; suspend, reinstate and branches; deleting a merchant asks twice and a merchant with history is refused with the reason; a signed-out admin sees nothing; the product editor fills from the server, saves a price change, and deleting asks twice |
| `AppStartTest.kt` (1) | `createAppKoin()`: onboarding on first launch only |
| `TestEnv.kt` | the harness (below) |

## How to run

```bash
./gradlew :core:desktopTest                        # all executed tests (≈ seconds after the first build)
./gradlew :core:desktopTest --tests "*Presentation*"
# Offscreen screenshots of every screen into shared/build/shots (never run yet; expect to tune it):
./gradlew :shared:desktopTest -Pdealradar.render=true
```

Reports: `core/build/reports/tests/desktopTest/index.html`.

## Server tests (`:server`)

```bash
./gradlew :server:test        # 54 run, 9 skipped (they need the emulators), 0 failures
# With Google's emulators (npm i -g firebase-tools; firebase emulators:start --only auth,firestore --project demo-dealradar):
FIRESTORE_EMULATOR_HOST=127.0.0.1:8080 FIREBASE_AUTH_EMULATOR_HOST=127.0.0.1:9099 ./gradlew :server:test   # 62 run, 1 skipped, 0 failures
```

The wrapper in this repository is not executable on every checkout: use `bash ./gradlew` if you get "Permission denied".

| File | Covers |
|---|---|
| `ContractTests.kt` (9) | public catalogue and `/healthz` need no sign-in; missing, forged and wrong-role callers get 401/403; `/v1/auth/session` reports the role the server grants; a `merchantId` naming no merchant grants nothing; the demo shortcuts (`/v1/auth/otp`, `/verify`, `/dev/*`) are 404; self-serve top-up is refused and admin credit is the only way in; a whole boost lifecycle accounts for every rupee; reports need sign-in and count once per person per offer; oversized and garbage requests are rejected cleanly |
| `PersistenceTests.kt` (7) | changes are saved before the reply and survive a restart; a failed write rolls back and the caller is told nothing changed (503); ad metering is written in the background and on shutdown; an empty database without seeding starts empty and never invents money; redemption codes do not repeat across restarts; a corrupt document stops start-up with a clear message; document ids are safe for Firestore |
| `CatalogAdminServerTests.kt` (8) | adding merchants and products on the real server: only admins can; the new owner's token is a merchant at once (and can publish an offer an admin approves) while refused requests change nothing; owner numbers appear nowhere public; a failed save leaves nothing half-made (503) and a retry works; the documents are saved before the reply and a restarted server still knows the owner; the operator's `ADMIN_PHONES` are reserved; a changed owner number takes effect at once and the old one stops, and suspending a merchant takes its offers out of the public feed; edits, suspensions and deletes are saved and are all still there (and the deleted ones still gone) after a restart; a failed save of an edit rolls back |
| `AccountAndAuditServerTests.kt` (8) | `AccountDeletionServerTests` (5): deleting an account erases her records from the database before the reply (her number is in no stored key or value, her code's document is gone) and asks Firebase to remove exactly her, leaving other people's records alone; if removing the sign-in fails the records are already gone and trying again finishes it (502 `erase_incomplete`); if the database can't save, nothing is deleted and Firebase is not touched (503); signed-out and forged callers get 401; a merchant's only owner leaves the business suspended and unowned, also after a restart. `AdminAuditServerTests` (3): the log is admin-only, saved with the change itself and identical after a restart (and keeps counting); a refused or failed change leaves no entry; a team member who deletes their account becomes a former member and their number leaves the stored documents |
| `CardOfferServerTests.kt` (1) | a merchant's card discounts over the real HTTP routes: an unknown bank refused at submit (422), review, the public feed, search by bank and by typing the bank, and the same after a restart over the same database |
| `DemoSeedingTests.kt` (4) | the `seed-demo` command: an empty store gets the sample catalogue and nothing that is money, a code or a phone number; a store that already holds catalogue data is left exactly as it is (nothing even attempted); a second run refuses; a server started on the seeded store serves the products and offers |
| `LegalPagesTests.kt` (15) | the privacy policy and the web delete page: public; name who runs DealRadar and link to the deletion route; cover the sections Play asks for; show a red "not set" marker and `noindex` until `OPERATOR_NAME` and `CONTACT_EMAIL` are set; escape what the owner types (a hostile name, email or API key cannot inject markup or close the script element); load the Firebase sign-in pinned to a version and hand it the web config (and the Auth emulator only when one is set); with no web API key show only the email route; the script is served as JavaScript and calls `DELETE /v1/me`; every page is cacheable but never framable; the deletion list is the same on both pages; the settings come from the environment |
| `RealHttpTests.kt` (1) | the app's own HTTP client talks to a real Netty server over TCP |
| `ProductionModeTests.kt` (1) | with the emulators **off**, the Firebase Admin SDK in its real mode refuses tokens signed with anyone else's key (skipped when emulators are set, because emulator mode relaxes signature checks) |
| `EmulatorTests.kt` (9, emulators only) | the real Firestore adapter round-trips and keeps batches atomic; a restart over Firestore keeps money, campaigns and codes; roles come from Firestore and cannot be self-granted; phone sign-in with a real one-time code works end to end (wrong code refused, right code accepted); forged and foreign-project tokens are rejected by the Admin SDK; a merchant added by the team is saved in Firestore and, after a restart, its owner signs in with a real one-time code and gets the merchant role; an admin's edits, suspension and deletes through the API reach the Firestore documents, the deleted merchant, branch, offer and product documents are really gone, and a restarted server sees exactly the same state; deleting an account removes the Firebase user, the `users` role document and every Firestore document that named the person (checked against the Auth emulator's real user and Firestore itself), erasing the user a second time counts as done, and the same number can join again as a new person; the `seed-demo` command writes all 170 sample documents to Firestore once, refuses a second run, and a server over that Firestore serves the products |

`Harness.kt` and `EmulatorSupport.kt` hold the helpers, including a fake `TokenVerifier` and an `EmulatorPhoneAuth` that performs the real Firebase phone flow against the Auth emulator.

**What these do not prove:** anything against a live Firebase project or Cloud Run (real SMS, Play Integrity, APNs, Hosting's rewrite, IAM, quotas, latency, Firestore at scale), the Docker image, or two instances running at once (not supported).
The packaged server (`./gradlew :server:installDist`) was also started by hand against the emulators and exercised with real phone-code tokens; that run is not an automated test.

## The test harness (`TestEnv.kt`)

`Env` builds a complete "device": its own Koin graph (real repositories and view-models) over a database and a controllable clock.

- `Env.now` moves the device clock; `Env.devNow` moves the mock server's clock (expire offers, fire alerts).
- Pass the same `driver` to a second `Env` to simulate an app restart on the same device (this is how "survives a restart offline" is tested).
- Fakes: `FakeLocation` (grant or deny), `FakeNotifier` (records notifications), `NoopActions` (records shared / copied / opened text).
- `NetworkConditions(minLatencyMs = 0, maxLatencyMs = 0)` removes the mock's artificial latency; `offline = true` simulates no connection.
- View-models are created with `koin.get<T> { parametersOf(scope, …) }` using the test's `backgroundScope`.

### Patterns to follow

- Use `runTest(timeout = 60.seconds)` and the `backgroundScope` as the view-model scope.
- Wait for state with `flow.first { condition }`; assert on the resulting state, not on timing.
- **Do not use `withTimeout` inside `runTest` around work that runs on real threads** (the Ktor engine does): virtual time makes it fire immediately. Use the
  `runTest` timeout instead.
- **The feed returns at most 50 offers a page and the sample catalogue has 56 live offers.** A test that asks whether a given offer is live (or is gone) must read every page: use `allLiveOffers()` (`TestSupport.kt` in core; `Harness.kt` in the server tests), not `feed(..., 50).offers`. A check that an offer is *absent* from the first page only passes for the wrong reason.
- Rules go in `commonTest` as pure functions with `now` as a parameter. Only add to `desktopTest` when a database, repository or view-model is involved.

### The delete page in a browser (run once, by hand, not part of the suite)

The JavaScript on `/delete-account` is not exercised by the Gradle tests. I drove it in Chromium (Playwright) against the packaged server and the Auth and Firestore emulators,
with real phone-code tokens: a bad number and a wrong code are refused with a message; the right code shows the number back and Delete stays disabled until the box is ticked; deleting
removes the person's code from the server and their Firebase user (their old token is then refused) and leaves another person's account alone; Cancel deletes nothing; an unreachable server says nothing was deleted;
a `502` says to press Delete again, and pressing again finishes; with Firebase's script blocked the form is replaced by the email notice. It also took screenshots at desktop and phone widths in the dark and light themes.
That script is not in the repository. Firebase's script came from its npm package (my network blocked `gstatic.com`, so I could not check that the pinned version is served there) and reCAPTCHA was off (emulator mode); the real reCAPTCHA, the authorised-domains check and a real SMS have **not** been tried.

## Not covered (so don't assume)

- **Any Compose UI behaviour.** Nothing renders in the executed suite: layout, gestures (deck swipes, chart drag, map pinch), animation, RTL appearance,
  insets/keyboard handling.
- Android and iOS platform code (location, permissions, notifications, intents, database drivers).
- Accessibility (screen readers, large fonts), performance, and process-death restoration.
- Real network behaviour: the mock server has only latency and an offline switch, and the real server has only been exercised on `localhost` and the Firebase emulators.
- The **Android and iOS Firebase phone-sign-in code** (`FirebasePhoneAuth.kt`, `FirebasePhoneAuthBridge.swift`, `IosPhoneAuth.kt`): never compiled or run. Only the common `PhoneAuth` contract is tested, through fakes.
- **Real payments and real ad traffic.** The ad server is a mock: its fraud checks are per-device caps only, and the top-up "succeeds" instantly. Nothing here tests a payment provider, webhooks, reconciliation or invalid-traffic detection.
- Whether an *Ad* card is really visible for a full second on a device (the dwell timer runs while the card is composed; behaviour under screen lock or app backgrounding is untested).

## First-run QA checklist (do this on a real device or emulator)

1. Launch fresh: onboarding appears once; after finishing, relaunch goes straight to Home.
2. Walk the five tabs in dark and light; rotate; open with the largest font size.
3. Switch language to اردو: layout mirrors, nothing clipped, numbers and Latin text look right.
4. Location: deny, allow, and revoke in system settings; distances change between exact and approximate.
5. Deal Deck: swipe both ways with a finger, tap the buttons, undo.
6. Pass: scan the QR with the phone camera and with another device; it should read `DR-XXXX-XXXX`.
7. Keyboard: sign-in, editor and search fields stay visible above the keyboard.
8. Back: system back / Esc / edge swipe at every depth; Home back leaves the app.
9. Offline (dev tools): banner, cached lists, disabled actions with clear messages.
10. Notifications: first alert triggers the permission prompt; quiet hours and the 4-a-day cap behave.
11. Run `RenderSmokeTest` and read the PNGs; fix any clipped or overlapping layouts. It now also captures the Boost form, ad balance, a search page with ad slots and the admin revenue screen.
12. Ads (see [MONETIZATION.md](MONETIZATION.md)): on Home an *Ad*-labelled card appears after "Hot for you"; in search, after the 3rd result; a small *Ad* strip sits on offer detail (below the details, never for that offer), Radar, Saved, Alerts, Compare and Me, and not on the codes tab, the Deal Deck, pass, sign-in, onboarding or any merchant/admin screen. The ⋮ menu opens *Why this ad?* with *Hide this ad*; hidden ads stay gone. As a merchant, *Boost this offer* on a live offer → set a budget → *Add funds* if short → start; *Stop* returns the unspent amount to the ad balance. As admin, *Ad revenue* → *Simulate some traffic* moves the numbers, and cash collected = earned + held. Check it in Urdu (RTL) and with the largest font.
13. Admin catalogue (Me → DealRadar team, or Demo tools): open a merchant → edit its name and save; suspend it and check its offers disappear from Home, then reinstate; add, edit and remove a branch (the last one can't be removed); delete a merchant you just added (asks twice) and try to delete one with a boost (refused with the reason). Open a product → change a price and save: the price shows *Checked just now*, the others keep their old time, and Compare shows the new number; tick *I have just checked these prices* and every time updates; delete the product (asks twice). Check the forms with the keyboard open, in Urdu (RTL) and with the largest font. None of these screens has ever been drawn.
14. Account deletion and the activity log: sign in with a real phone number, claim a code, then **Me → Delete my data** → you're returned to onboarding and the app is signed out; in the Firebase console the user is gone and `users/<phone>` is gone. Turn on airplane mode and try again: it says nothing was deleted and your saved deals are still there. As a merchant's only owner, delete the account and confirm the merchant is suspended (its offers leave Home). As an admin, **Me → DealRadar team → Activity log** lists your last changes newest first with your number, *Show older* pages back, and a team member who deleted their account shows as *Former team member*. None of these screens has ever been drawn.
15. Privacy policy and the web delete page (after step 6 of docs/BACKEND.md): open `https://YOUR_SITE/privacy` and `/delete-account` on a phone and a laptop, in light and dark: your name and email are in the text, no red "not set" marker is left, and the page is not blocked from search. On `/delete-account` use a **Firebase test number** (Authentication → Phone → numbers for testing) so no real SMS is sent: the code arrives, the confirmation shows your number, Delete stays off until you tick the box, and afterwards the Firebase user and `users/<phone>` are gone and the app on a phone signed in as that number is signed out on its next call. Try it once with a real number you own (the real reCAPTCHA and SMS), from your own domain (the *Authorized domains* check), and with the Firebase script blocked (the email notice appears). In the app, **Me → Privacy policy** opens the same `/privacy` page in the browser.
