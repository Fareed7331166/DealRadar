# Testing

## What exists and what it proved

| Suite | Where | Count | Runs on | Verified |
|---|---|---|---|---|
| Pure logic and the `/v1` contract | `core/src/commonTest` | 107 | any target (run on JVM) | Yes, all pass |
| Repositories, view-models, startup | `core/src/desktopTest` | 38 | JVM + in-memory SQLite + mock server | Yes, all pass |
| UI render smoke test | `shared/src/desktopTest/.../RenderSmokeTest.kt` | 1 | JVM, offscreen Skia | **Never executed** (opt-in) |
| Android / iOS | none | 0 | - | - |

Total executed: **145 tests, 0 failures** (`./gradlew :core:desktopTest`).

### `commonTest`

| File | Covers |
|---|---|
| `LogicTests.kt` (45) | money/time/distance formatting, offer visibility and expiry in PKT, report-based suspension, honest headline percent, "verified requires a review", freshness, score bounds and explanation, search (typos, Roman-Urdu, partial match, filters, sorts, pagination, suggestions), product matching (variants, near-identical models, missing attributes), alert rules (targets, 5 % drops, preferences, reminders, quiet hours/digest, daily cap, new-nearby), offer validation |
| `ApiTests.kt` (17) | the `/v1` contract through the real Ktor client: feed pagination, unlaunched cities, category filter, search, ended = 410, offline → typed error, report rate limit and 3-flag removal, merchant draft → submit → approve → public, server-side validation, editing a live offer, ownership, anonymous redemption, single-use merchant-scoped codes, code expiry, OTP, compare, market tick |
| `AdTests.kt` (34) | `AdRulesTests` (11, pure): search slot positions (never first, none in short lists), banner candidates (two offered, an excluded one is replaced), budget estimates, exact billing in milli-paisa, validation messages in order, CPM vs CPC ranking by expected revenue, weak deals earn less than their bid, pacing, things that must never serve, one ad per merchant and placement limits, search relevance. `AdApiTests` (23, through the real client): at most two distinct live ads on Home, banner requests (distinct merchants, billed like any other), hidden/capped campaigns not returned, one impression billed once, a tap needs a view and bills only on CPC, unknown/expired tokens never billed, one device can't inflate a bill, merchants never billed for their own traffic, top-ups idempotent and range-checked, merchant-only endpoints, reserve on create and refund on stop, underfunded boost refused, server-side boost rules, pause/resume, budget used ends a boost and the money adds up, daily limit, offer ended / in review / removed, **cash collected = balance + reserved + spend**, simulated traffic through the real metering, **ads never change organic results or Radar Scores** |
| `InsightTests.kt` (7) | "good time to buy" verdicts and suggested targets |
| `QrCodeTests.kt` (4) | QR matrices: structure, sizes, error handling. The decoding check against an independent decoder (`zxing-cpp`) was done once, outside the repo, during development |

### `desktopTest`

| File | Covers |
|---|---|
| `RepositoryTests.kt` (10) | catalogue sync and survival of a restart while offline, client-side expiry offline, saved deals with snapshots, search falling back to the cache, recent searches, watch targets → alert → notification, market moves → drop alerts and one nearby summary, the redemption wallet end to end, sign-in/connection requirements, deleting all user data |
| `PresentationTests.kt` (15) | view-models: home (live only, ranked, offline note, interest boost), search (typos, paging, offline), offer detail (save/watch/claim/unknown/ended), compare (filters, sorts, alerts), watchlist, radar (radius/category), deck (save/skip/undo), saved (live vs ended, undo), sign-in, onboarding (unlaunched cities), account deletion, merchant editor → submit → admin approves, cashier redemption |
| `AdsPresentationTests.kt` (12) | device side of ads (hide, 6-views-a-day cap that resets by Pakistan day, offline queue sent once, fails quietly offline, **Delete my data** clears ad state), Home / Search / Banner ad view-models (dedupe vs organic, context follows the query, a banner skips the offer already on screen), Boost form validation, boost needs funds → top-up → launch, wallet error and retry, admin revenue + demo traffic |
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
- Rules go in `commonTest` as pure functions with `now` as a parameter. Only add to `desktopTest` when a database, repository or view-model is involved.

## Not covered (so don't assume)

- **Any Compose UI behaviour.** Nothing renders in the executed suite: layout, gestures (deck swipes, chart drag, map pinch), animation, RTL appearance,
  insets/keyboard handling.
- Android and iOS platform code (location, permissions, notifications, intents, database drivers).
- Accessibility (screen readers, large fonts), performance, and process-death restoration.
- Real network behaviour: the mock server has only latency and an offline switch.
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
