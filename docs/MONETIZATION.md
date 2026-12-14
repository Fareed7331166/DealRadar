# Monetization: ads, and how to collect the revenue

DealRadar earns money by selling **Boosts**: a merchant pays to promote one of their live offers in clearly labelled
"Ad" spots on Home and in search. This document covers what is built, how the money is meant to flow in real life, and
what you have to do (outside the code) before a single rupee can be collected.

> **Read this first.** In demo mode everything runs against the built-in mock server and top-ups "succeed" instantly. There is now a
> real backend too ([BACKEND.md](BACKEND.md)), but it has never been deployed or run against a live Firebase project, and **it has no
> payment provider**: against it, merchants cannot credit themselves, and an admin records a payment that really arrived (the manual
> first step in 5.3). **No invoice is issued by the code, and no payment provider is connected.** The ad engine, wallet ledger and
> revenue report are real code with tests. Sections 5 to 7 are a plan except where they say the admin credit exists. Prices
> are placeholders, tax and legal points are pointers for your accountant and lawyer, not advice.

## 1. What is built

| Piece | Where | State |
|---|---|---|
| Ad model, selection, pricing and billing rules | `core/.../domain/logic/AdEngine.kt`, `domain/model/Ads.kt` | Built, unit-tested |
| Ad server (campaigns, delivery, metering, wallet, revenue report) | `core/.../data/remote/AdServer.kt` (inside `BackendEngine`, hosted by the demo and by `:server`) | Built and tested; on the real server its state is saved to Firestore before money changes are acknowledged. Anonymous ad events are still trusted by `deviceId` (see section 7) |
| Device side (ads for a screen, hide, daily cap, offline event queue) | `core/.../data/repo/AdsRepository.kt` | Built, tested |
| View-models | `core/.../presentation/AdsViewModels.kt` | Built, tested |
| UI: ad card, "why this ad", Boost form, ad balance, merchant boosts, admin revenue | `shared/.../ui/common/AdViews.kt`, `ui/screens/AdsScreens.kt` | **Compiles on desktop; never run** (see README status) |
| Payment collection | Demo: `AdWalletViewModel.topUp` → mock `POST /v1/merchant/wallet/topups`. Real backend: the admin's **Record a payment** form → `POST /v1/admin/wallet/credits` | **Demo: every method "succeeds" instantly. Real backend: manual only**, no provider or webhook; the credit is idempotent on the bank reference. Never run against a live project |
| Google AdMob banners for the ad spots no merchant bought | Core rule `AdPolicy.fill` (unit-tested); shared hook `ui/ads/NetworkAds.kt`; Android `androidApp/.../AdMobNetworkAds.kt`; iOS `shared/src/iosMain/.../IosNetworkAds.kt` + `iosApp/iosApp/AdMobBannerBridge.swift`; policy wording (`ADMOB_ENABLED`) | **Rule and wording tested. The Android and iOS code has never been compiled or run** (no Android SDK, no Mac, no route to Google's Maven). See section 8 |

## 2. The product

**What a merchant buys.** Promotion of **one live offer**. There is no free-form ad creative: the ad is the offer's own title,
discount, art and end time, so every claim in an ad is one that already passed review. If the offer stops being live (ended,
rejected, suspended) the boost ends and unspent budget goes back to the merchant's balance. An offer that is only paused or in
re-review simply stops showing until it is live again.

**Where it appears.** Home (at most 5 ads, one after every second section: Flash deals, Hot for you, Card discounts, Price drops, each collection and Near you, counted in the order they appear) and search results (at most 4:
after the 3rd, 8th, 13th and 18th organic result; never first; none if there are fewer than 3 results). Those are full cards. On other
consumer screens **ad strips** (the `Banner` placement) show a Google AdMob banner, the same size as Home's (section 8), and on a build with no AdMob, or when Google has nothing for a strip, a merchant's ad instead (the same card Home uses), each strip a different one: two on Offer detail, Compare, Alerts, Radar (list view) and Saved (saved and watching tabs), three on Me (after every second settings card), and one on
Explore's idle page and the Deal Deck (under the top bar, away from the swipe card and its buttons). They are not shown on the codes tab,
the pass, sign-in, onboarding, About, city picker, or any merchant, admin, boost or money screen, because those are
screens where an ad is distracting, risky (a QR shown at a counter) or aimed at the wrong person (a merchant looking at their own
dashboard). On Home's cards and in search results a merchant ad comes first and a network banner fills a position **no merchant ad** is available for; on the strips the network banner comes first and the merchant ad is the fallback (section 8). Cards show an **Ad** label and "Sponsored by {merchant}"; the strip shows **Ad** and the merchant's name. Both have a ⋮
menu (*Why this ad?* and *Hide this ad*), and cards show the same Radar Score every deal gets.

**More spots do not mean more revenue by themselves.** Revenue needs merchants paying for boosts. The demo build seeds eight sample campaigns so the spots fill; the real
server starts with none, so every spot stays empty until a merchant funds a boost. To see merchants' ads on a real (staging) server before any merchant has paid, the
`seed-demo-ads` command puts the same eight made-up campaigns, with made-up wallet money, into your Firestore (see [BACKEND.md](BACKEND.md), "Putting data in"); that money shows in the
revenue report as if it were real, so use it on a staging project only and remove it before the first real payment. The per-device daily limits (6 views per campaign in the app, 12 on the server) cap how often one campaign repeats, so
spreading ads over more screens raises how many different ads a shopper sees before the caps bite, not how often one is shown. Too many ads also costs retention; watch it before adding more.

**What ads never do.** They never change organic order or any Radar Score; an offer already listed organically on the same screen
is not also shown as an ad; there is at most one ad per merchant per response; nobody is billed for their own traffic.

**Targeting of merchant ads is contextual only:** the city, the words typed into search, and the category filter. No name, contacts,
history or precise location. The only identifier is a random per-install number used for frequency and abuse limits. (A build that
includes Google AdMob also shows Google's banners in unsold spots, and that software collects more: see section 8 and the privacy
policy.)

**How it is priced.** The merchant chooses one of:

| Model | Pays | Placeholder limits (default) |
|---|---|---|
| CPM | per 1,000 counted views | Rs 100 to 1,000 (250) |
| CPC | per counted tap | Rs 5 to 100 (15) |

plus a **total budget** (Rs 500 to 100,000), a **daily limit** (at least Rs 100, at most the budget), a **duration** (1 to 30 days,
never beyond the offer's end) and at most **3 running boosts** per merchant. Funds come from a prepaid **ad balance** (top-ups Rs 500
to 200,000). Starting a boost reserves the budget; spend is metered in **milli-paisa** so a Rs 250 CPM view (25 paisa) is exact.
All of these numbers live in `AdPricing` and are **launch placeholders to tune from real data**.

**Who wins a slot.** Candidates are ordered by *expected revenue per view*, so CPM and CPC bids compete fairly (a CPC bid is
turned into a per-view figure with a smoothed tap-rate estimate that starts at 2 taps in 100 views), then multiplied by a
quality factor from the offer's Radar Score (0.6 to 1.0, so a weak deal earns less than its bid) and a pacing factor (down to 0.25
once most of the daily limit is spent). Ties break by campaign id.

**What is counted and billed.** A *view* counts after the ad has been on screen for 1 second (`AdPolicy.VIEW_DWELL_MS`); a *tap*
counts only on an ad that was already counted as viewed. Billing is by **decision token**: each ad the server returns carries a
token valid 30 minutes; the first impression and the first tap per token are billable, repeats are not. Server-side caps per
device per campaign per day: 12 views, 3 taps (the app itself stops after 6 views; with ads on many screens a lower limit made them disappear within a minute). The merchant's own views and taps never
bill. Events queue on the device while offline and are sent later; a token that expired by then is ignored.

## 3. Where the money is, in accounting terms

Money a merchant adds is **not revenue yet**. It is a **balance you owe them in service** until their ads are delivered:

```
cash collected  =  ad balance (free)  +  budget reserved for running boosts, unspent  +  spend (earned revenue)
```

This identity holds after every operation and is a tested invariant. The admin **Ad revenue** screen shows *earned*, *cash
collected* and *held for merchants* separately for exactly this reason. Revenue is recognised as ads are delivered; unspent
money is refundable (decide and publish your refund policy, section 5.6). Ask your accountant how this is reported.

Rounding: any sub-paisa remainder when a boost ends stays with the platform, so spend + released budget always equals the
reserved budget.

## 4. What it could earn (arithmetic, not a forecast)

The real limit is **demand** (merchants willing to pay), not slots. The sums below only show how the placeholder prices behave.

- One counted view at the default CPM costs Rs 0.25. One counted tap at the default CPC costs Rs 15; at a 2 % tap rate that is Rs 0.30
  per view, about Rs 300 per 1,000 views.
- 10,000 daily users who each see 3 counted ad views (more now that the ad strip is on many screens) = 30,000 views a day. If *every* one were sold at Rs 250 CPM that is Rs 7,500 a
  day. Selling half of them is half of that. A new marketplace in one city will start far below this.
- A merchant spending the default Rs 2,000 budget over 7 days buys about 8,000 views at Rs 250 CPM.

What to track from day one: fill rate (slots served vs. empty), views, tap rate, revenue per 1,000 views (shown on the admin screen),
merchant repeat rate, and merchant ROI (redemptions of boosted offers vs. before). Pricing should follow those numbers, not the
placeholders.

## 5. How to collect the revenue

### 5.1 Before you can invoice anyone (outside the code)

Check each item with an accountant or lawyer; requirements and rates change.

1. **A business that can legally receive money**: a registered entity or sole proprietorship, a National Tax Number (NTN) and a
   business bank account with an **IBAN** (Raast settles to an IBAN/alias).
2. **Tax registration for services.** Advertising is a service, and services are taxed by the provinces. For a Lahore business that is the
   Punjab Revenue Authority (PRA) under the Punjab Sales Tax on Services Act, 2012. The standard provincial services rate for Punjab is
   reported as 16 %, but **the rate for advertising services and whether withholding applies to you must be confirmed in the current
   Second Schedule and PRA notifications**; the sources found (2012 to 2026, mixed) did not give one clear current figure. Merchants
   registered for sales tax may also be required to withhold. Issue proper tax invoices.
3. **Terms** merchants accept: ad policy (what may be promoted), refund policy for unspent balance, invalid-traffic policy, data use. The
   in-app copy in *About → Ads* describes the consumer side; the merchant terms are yours to write.
4. **Privacy policy** and the store questionnaires (Google Play *Data safety*, Apple *App Privacy*) that match what the app really does.

### 5.2 Ways to take the money (Pakistan)

| Method | How it works | Notes |
|---|---|---|
| **Raast P2M** (QR, alias, IBAN, Request to Pay) | The State Bank's merchant-payment scheme: businesses accept payments by QR code, Raast alias, IBAN or Request to Pay; settlement goes to the business's account. Your bank or wallet issues the Raast QR. | Fits a small team best: no gateway contract needed for a manual or semi-manual start. Banks have described **0 % merchant fee** and quick settlement, but an SBP circular records that this rested on a government subsidy for 1 Sep 2025 to 30 Jun 2026. **That window has passed unless it was extended: confirm the current fee and settlement time with your bank.** |
| **Wallets** (JazzCash, Easypaisa) | Each offers a merchant account and a payment gateway / API; merchants pay from their wallet. | Reach is wide; each needs its own merchant onboarding, integration and reconciliation. Some aggregators wrap several wallets and cards behind one API. |
| **Cards** via a licensed payment gateway (PayFast, Safepay, Paymob and others) | Hosted checkout or API; the gateway settles to your bank minus its fee. | Onboarding can take time and paperwork. Fees and settlement terms are in each provider's contract: **not verified here**. |
| **Bank transfer / invoice** | The merchant pays into your IBAN against an invoice; you credit their balance after you see the money. | Zero integration. This is the right **first** step. |

Vendor blogs in the search results gave positioning, not authoritative terms. Get each provider's current documentation, fee
schedule and sandbox before choosing.

### 5.3 A sensible order

1. **Manual (no payment code).** Merchants ask to boost; you send an invoice; they pay by Raast/bank transfer; an admin credits their
   ad balance after the money lands. **This now exists on the real backend:** *Me → DealRadar team → Ad revenue → Record a payment*
   (`POST /v1/admin/wallet/credits`) writes the same `TopUp` ledger entry with the bank reference as its key, so entering a reference twice credits once
   (see [BACKEND.md](BACKEND.md), "Taking money for ads"). In the app the merchant's ad-balance screen explains how to pay and who to send the reference to.
   Use this to learn pricing with a few merchants.
2. **Hosted checkout.** The merchant is sent to the provider's page to pay; the provider calls your **webhook**; you credit the ledger.
3. **Self-serve in the app/portal** once volume justifies the integration and support load.

### 5.4 The rule for crediting a balance

The app already follows the right shape: a top-up carries an **idempotency key** (`TopUpRequest.idempotencyKey`) that stays the same
across retries and changes when the amount or method changes, so a dropped connection can never credit twice.

In the real backend:

- **Credit the ledger only when the provider confirms the payment**, from a **verified server-to-server webhook** (check the
  signature; never trust the app saying "paid"). Use the provider's payment reference as the idempotency key.
- Store the provider reference, amount, status and timestamps; **reconcile daily** against the provider's report and your bank statement.
- Treat a late, duplicated or out-of-order webhook as normal: re-applying the same reference must do nothing.
- Never credit more than was actually received; handle chargebacks and refunds as ledger entries, not edits.

### 5.5 Where merchants should pay: do not assume in-app is allowed

Google Play requires its own billing for many in-app purchases, with listed exceptions (for example physical goods and services,
and apps where purchases cannot be made in the app), and bars steering users to other payment methods. Apple has its own rules and
exceptions, and developer reports show App Review treating business-account sign-up and outside payments strictly. **I could not
find an official statement that covers a business buying advertising inside a consumer app, so do not assume an exception.**
The safest design until you have confirmed it with Google and Apple (or asked App Review) is to **take merchant payments
outside the consumer app**: invoice, bank/Raast payment, or a web merchant portal, and keep the in-app Boost screen to showing
balance and managing campaigns. Read the current policies before submitting.

### 5.6 Refunds, disputes and records

- Publish when unspent balance is refundable and how (original method, minus any fees), and how long it takes.
- Keep: invoices, the ledger, provider references, webhook logs, and the delivery log behind every billed view or tap. A merchant
  who disputes a charge should be answerable from those records. The `LedgerEntry` list shown on the ad balance screen is the
  merchant-facing view of the same data.
- Invalid or suspicious traffic should be credited back, not argued about.

## 6. Other revenue (not built)

- **Third-party ad networks (Google AdMob).** Now written, for the spots no merchant bought: see section 8.
- **Affiliate links.** The data model already has an *affiliate listing* source type. Click tracking, network contracts and
  disclosure are not built.
- **Merchant subscriptions** (a paid plan with analytics or more boosts) are not built.

## 7. Going from this demo to real money

1. **Harden the ad server.** The real server (`:server`) now hosts `AdServer.kt` with Firestore persistence: money, campaigns and the ledger are saved before a reply, and
   ad views and taps within about two seconds (a crash can under-bill, never over-charge). The behaviour is pinned by `AdTests.kt` (34 tests) and `server/.../ContractTests.kt`.
   Still to do: **signed or authenticated event delivery** (the server trusts the client-supplied `deviceId`; use Firebase App Check), **invalid-traffic detection** beyond
   the simple per-device caps, billing reproducible from stored events, and Firestore transactions if you ever need more than one server instance.
2. **Connect a payment provider** (5.2 to 5.4). The manual admin credit already exists on the real backend and is the safe fallback; a provider's verified webhook would call the same credit path. Self-serve top-up is switched off on the real server on purpose, because a top-up the client can call is free money.
3. **Add an admin ad-review step if you want one:** boosts reuse reviewed offers, so there is no creative to review, but you may want
   to block categories or merchants.
4. **Remove demo-only pieces from release builds.** The real server already omits `POST /v1/dev/ad-traffic` and the seeded campaigns (404 / none), and a build given a backend
   address hides the *Simulate some traffic* button and the developer tools. Check that a release build never ships without a backend address.
5. **Fix the placeholders** in `AdPricing` from real data; review the tax, terms and privacy items in 5.1.
6. **Run the UI.** The Boost, ad balance and revenue screens compile but have never been rendered; follow the first-run checklist in
   [TESTING.md](TESTING.md) on a real device.

## 8. Google AdMob: ads for the spots no merchant bought

**What it does.** Every ad position carries a Google AdMob banner, so the app earns on every page from the first day, before any merchant has
paid. There are two rules, both pure functions in `core/.../domain/logic/AdEngine.kt`, tested in `AdTests.kt`.

**Strips (every consumer page except Home's cards and search): Google first.** `AdPolicy.stripFill`: a strip shows the Google banner, the same
320x100 size as Home's, whatever merchant ads exist. A merchant's ad, drawn as the same card Home uses, takes the strip only when this build has no AdMob (the demo, the
desktop build, a release build with no unit id) or Google reported no fill for that strip. Two strips on one page take different merchant ads. Only
the first 3 strips of a screen can be banners. **The effect on merchants:** where an AdMob build is live, a merchant's Boost reaches shoppers on
Home and in search; the strips show a merchant only as a fallback, so the strips will serve far fewer merchant views than the demo suggests.
**Desktop.** Google has no AdMob SDK for desktop apps (AdMob covers Android, iOS, Unity and Flutter) and AdSense is for websites, which DealRadar does not have, so the desktop app never shows a Google banner. It shows the merchant ad card in the same place and size instead. A real website build with AdSense would be a separate project (and AdSense must approve the site).

**Home's cards and search results: merchants first.** `AdPolicy.fill`:

- Positions below the number of merchant ads are merchant ads, always. A network banner never displaces one.
- After that a network banner fills a position, but only **once the merchant ads have finished loading** (so a banner is not drawn and
  then replaced a moment later), only if this build has a network, and for **at most 3 positions per screen**
  (`NETWORK_MAX_PER_SCREEN`), so a screen with no merchant ads is not wall-to-wall banners.
- A banner Google cannot fill collapses: no empty "Ad" label is left behind. Each banner is requested once per screen and kept, not
  reloaded as you scroll.
- Positions: Home (the same spot after every second section, as a 320x100 block), the strips on the other consumer screens (the same 320x100
  block), and search results (after the 3rd, 8th, 13th result, also 320x100). The screens that carry no ads (codes, the pass, sign-in, onboarding,
  About, merchant, admin and money screens) carry no network ads either.
- Every network banner has the app's own **Ad** label above it and clear space around it, because AdMob's policies require ads to be
  distinguishable and not tapped by accident.

**Non-personalised.** Requests ask for non-personalised ads, in line with the promise not to profile shoppers. They earn less than
personalised ads, which is the price of that promise. Google's software can still collect device information (see the policy
wording below).

### 8.1 Setting it up (all of this is yours to do; nothing here is done for you)

1. **AdMob account.** Create one at admob.google.com. Register the Android app and the iOS app **separately**. Each gets an **App ID**
   (`ca-app-pub-…~…`). In each, create one **Banner** ad unit, which gets a **unit ID** (`ca-app-pub-…/…`). The IDs are not secret
   (they ship inside the app). In the AdMob console (apps.admob.com, sign in with a Google account): **Apps → Add app** (answer that
   the app is not on a store yet if it isn't; link it to its Play or App Store listing once it is live), then **Ad units → Add ad unit
   → Banner → Create ad unit**. The App ID is in the *App ID* column under **Apps → View all apps**, and each ad unit ID in the *Ad unit
   ID* column. A new account is reviewed first (usually within a day, rarely up to two weeks), and Google asks you to verify an app that
   isn't on a store with an `app-ads.txt` file on your developer website. These console steps are from Google's help pages as a web
   search summarised them; none was seen in a real console, so follow the console's current wording if a label differs.
2. **Android.** In `~/.gradle/gradle.properties` (or with `-P`), set `dealradar.admobAppId` and `dealradar.admobBannerUnitId`
   (optionally `dealradar.admobTestDevices`). **Keep your real IDs out of this repository's files:** they are not secret (they ship in the app),
   but if the repository is public anyone can lift the banner unit ID into their own app and send invalid traffic to your account. **Debug builds always use Google's sample IDs**, so you can never click your own live
   ads while developing. Release builds use yours; with neither set they show merchant ads only. Setting only one of the two stops a
   release build with a clear error.
3. **iOS.** In `iosApp/project.yml`, under `settings.configs.Release`, fill `ADMOB_APP_ID` and `ADMOB_BANNER_UNIT_ID`; Debug already has
   Google's sample IDs. Then regenerate the project with XcodeGen.
4. **Test with test ads only.** Run a debug build and look for the "Test Ad" label. **Never click your own live ads or ask friends to:**
   Google treats that as invalid traffic, and it can deduct revenue or suspend the account. For a release build on your own phone, add
   your device's hashed ID as a test device (the SDK prints it in the log).
5. **Privacy policy.** On the Cloud Run service set **`ADMOB_ENABLED=true`** and redeploy, **in step with publishing an app version that
   contains AdMob**. The policy at `/privacy` then discloses Google's ad software and drops the sentences that would otherwise be false
   ("no advertising software", "doesn't use your advertising ID", "we don't use advertising networks"). The server can't see which app
   build a shopper has, so keep the setting matching what is published. The About screen shows its own "Ads from Google" note
   automatically on builds that have a network. Have a lawyer read the new wording.
6. **Google Play.** In Play Console → App content, declare that the app **contains ads**. In the **Data safety** form, add what Google's
   ad software collects (Google publishes the list on its AdMob "Play data disclosure" page; it includes network address, app
   interactions, diagnostics and device identifiers). Keep the target audience general, not children.
7. **Apple.** Answer the App Privacy questions for the data the ad SDK collects. The app deliberately does **not** show the App Tracking
   Transparency prompt, so on iPhone the advertising ID is not used; that lowers what iOS ads earn. Google also recommends adding its
   SKAdNetwork identifiers to Info.plist; they are **not** included here (they could not be fetched), so add the current list from
   Google's iOS quick start.
8. **Consent in Europe.** Google requires a consent message (its UMP SDK) before serving ads in the EEA, UK and Switzerland. **It is not
   built.** Either limit the app's distribution to Pakistan in Play Console and App Store Connect, or add the UMP SDK before
   publishing anywhere those rules apply. This was not researched beyond knowing the requirement exists.

### 8.2 Getting paid

Revenue comes from your **AdMob account**, not from DealRadar's *Ad revenue* screen, which only reports merchant Boosts. Google pays
monthly once your balance passes a threshold (US$100 on Google's help page for payment thresholds, which varies by currency). The payment
methods you are offered depend on your payment address; whether Pakistan is supported for the method you want was **not confirmed**, so
check the *Payments* page of your own AdMob account before you rely on it. From Google's help pages (summarised by a web search, not seen in
a console): once your earnings pass Google's verification threshold it asks you to verify your identity and payee address, and mails a
six-digit PIN to that address; you enter it under **Payments → Verification** (mail can take about three weeks; the PIN must be entered
within 4 months or ads stop, and three wrong entries also stop ads until you request a new PIN). Payments are issued monthly, around the
21st, once the balance passes the payment threshold. Earnings depend on your number of users, how many banners
they see, and advertisers' bids: **none of this is guaranteed**, and with few users the amounts are small.

### 8.3 AdMob policy checklist

AdMob can restrict or disable ad serving in an app that breaks its policies, so this is worth reading before you publish. What follows is
from Google's help pages as a web search summarised them (the policy pages themselves were not readable here), so read the live policy
pages (for example Google's [Think about the user](https://support.google.com/admob/answer/2936217)) before you rely on it.

- **No ads on a screen without content.** Google does not allow ads on screens without publisher content, with low-value content, or under
  construction, and enforces it by restricting or disabling ad serving. The app therefore draws no strip over an empty state: none on
  *No alerts yet*, none over an empty Saved or Watching list, none on Radar when nothing is within range, none on the Deck's *All caught up*
  screen, and none on Compare until a product has loaded. Home's ads sit between sections that exist, and search results carry ads only when
  there are at least 3 results.
- **Not next to buttons.** Banners shouldn't sit right beside interactive elements, since close proximity is a leading cause of accidental
  clicks. The Deck's strip is under the top bar, away from the swipe card and its buttons; the Saved lists end with a strip after the last
  row, away from the swipe-to-remove rows; Me's strips sit between cards, not on a button. The first strip on Alerts, Radar and the Saved
  lists has a gap under the filter chips. These gaps are guesses made without seeing the screen: **look at them on a device.**
- **Every ad is labelled** with the app's own *Ad* label, and a banner Google cannot fill collapses instead of leaving an empty label.
- **No interstitials, app-open ads or rewarded ads** are used, so none can launch unexpectedly.
- **Never click your own live ads**, and don't ask others to (invalid traffic). Debug builds use Google's test ads for this reason.
- **Reserved space.** A banner has a fixed 320x100 size from the moment its slot is drawn, so it doesn't push content down when it loads.
  A slot Google cannot fill collapses, which does move content once; that is by design.

### 8.4 What is not verified

- **The Android and iOS code has never been compiled.** There was no Android SDK, no Mac, and no route to Google's Maven or Apple's
  package index. Expect small fixes on the first build. The Swift code is written for SDK v12 names; check them against the version
  you install. `LARGE_BANNER` (320x100) is a fixed size; adaptive banners can fill better.
- **Google calls `play-services-ads` "legacy"** and offers a successor (the GMA Next-Gen SDK). The code uses the legacy artifact
  because its API is the one known here; plan a migration.
- **Google's sample App IDs** in the build files are from memory of Google's quick start and could not be re-checked. The sample banner unit
  IDs were confirmed on Google's test-ads pages.
- The new Urdu text is a first pass. The EEA consent flow, ATT and SKAdNetwork are not done.
- No ad-network revenue figure exists yet: nothing has run on a device.

## 9. Sources and what is unverified

Used for section 5 (accessed Dec 2026; confirm before relying on any of it):

- State Bank of Pakistan, [Raast P2M](https://www.sbp.org.pk/dfs/Raast-P2M.html) and
  [PSPOD circular 03 of 2025](https://www.sbp.org.pk/circulars/pspod-circular-no-03-of-2025) (the fee subsidy window)
- Bank Alfalah, [Raast P2M QR](https://bankalfalah.com/business-banking/retail-payment-solution/raast-p2m-qr/) (bank marketing page)
- Payoneer, [guide to payment gateways in Pakistan](https://www.payoneer.com/resources/business/guide-to-payment-gateways-in-pakistan/) (vendor blog)
- Punjab Revenue Authority, [rules and schedules](https://reg.pra.punjab.gov.pk/);
  EY, [Punjab services tax notification, Oct 2023](https://taxnews.ey.com/news/2023-1638)
- Google, [AdMob payments help](https://support.google.com/admob/answer/2772208),
  [payment thresholds](https://support.google.com/admob/answer/3001017) (section 8)
- Google, AdMob [test ads (Android)](https://developers.google.com/admob/android/test-ads),
  [invalid traffic policy](https://support.google.com/admob/answer/3342099),
  [Play data disclosure](https://developers.google.com/admob/android/privacy/play-data-disclosure)
- Google Play, [ads declaration](https://support.google.com/googleplay/android-developer/answer/9815348)
- Google Play, [Payments policy](https://support.google.com/googleplay/android-developer/answer/9858738);
  Apple, [App Review Guidelines](https://developer.apple.com/app-store/review/guidelines/)

**Not verified:** gateway fees and settlement times; the current advertising sales-tax rate; whether withholding applies to
you; the AdMob payment methods for Pakistan (the threshold is from Google's help page); whether either app store allows merchants to buy ads inside the app;
anything about running this as a company (registration, FBR obligations, SBP rules for holding customer prepayments). The
last one matters: **holding merchants' prepaid balances may carry regulatory obligations; ask a lawyer before taking real money
into a balance.**
