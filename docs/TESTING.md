# Testing

## What exists and what it proved

| Suite | Where | Count | Runs on | Verified |
|---|---|---|---|---|
| Pure logic | `core/src/commonTest` | 73 | any target (run on JVM) | Yes, all pass |
| Repositories, view-models, startup | `core/src/desktopTest` | 26 | JVM + in-memory SQLite + mock server | Yes, all pass |
| UI render smoke test | `shared/src/desktopTest/.../RenderSmokeTest.kt` | 1 | JVM, offscreen Skia | **Never executed** (opt-in) |
| Android / iOS | none | 0 | - | - |

Total executed: **99 tests, 0 failures** (`./gradlew :core:desktopTest`).

### `commonTest`

| File | Covers |
|---|---|
| `LogicTests.kt` (45) | money/time/distance formatting, offer visibility and expiry in PKT, report-based suspension, honest headline percent, "verified requires a review", freshness, score bounds and explanation, search (typos, Roman-Urdu, partial match, filters, sorts, pagination, suggestions), product matching (variants, near-identical models, missing attributes), alert rules (targets, 5 % drops, preferences, reminders, quiet hours/digest, daily cap, new-nearby), offer validation |
| `ApiTests.kt` (17) | the `/v1` contract through the real Ktor client: feed pagination, unlaunched cities, category filter, search, ended = 410, offline → typed error, report rate limit and 3-flag removal, merchant draft → submit → approve → public, server-side validation, editing a live offer, ownership, anonymous redemption, single-use merchant-scoped codes, code expiry, OTP, compare, market tick |
| `InsightTests.kt` (7) | "good time to buy" verdicts and suggested targets |
| `QrCodeTests.kt` (4) | QR matrices: structure, sizes, error handling. The decoding check against an independent decoder (`zxing-cpp`) was done once, outside the repo, during development |

### `desktopTest`

| File | Covers |
|---|---|
| `RepositoryTests.kt` (10) | catalogue sync and survival of a restart while offline, client-side expiry offline, saved deals with snapshots, search falling back to the cache, recent searches, watch targets → alert → notification, market moves → drop alerts and one nearby summary, the redemption wallet end to end, sign-in/connection requirements, deleting all user data |
| `PresentationTests.kt` (15) | view-models: home (live only, ranked, offline note, interest boost), search (typos, paging, offline), offer detail (save/watch/claim/unknown/ended), compare (filters, sorts, alerts), watchlist, radar (radius/category), deck (save/skip/undo), saved (live vs ended, undo), sign-in, onboarding (unlaunched cities), account deletion, merchant editor → submit → admin approves, cashier redemption |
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
11. Run `RenderSmokeTest` and read the PNGs; fix any clipped or overlapping layouts.
