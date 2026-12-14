# Product rules

The trust-first rules that make DealRadar different from a coupon feed. Each rule lives in one place in `core/.../domain/logic/`,
is a pure function of its inputs (time and location are parameters), and has unit tests in `core/src/commonTest`. Numbers below are
copied from the code; if you change a constant, change it here too.

## 1. What shoppers are allowed to see (`OfferRules.kt`)

Visibility is **derived from lifecycle state and time**, never stored as a flag:

| Result | When |
|---|---|
| `Paused` | state is `Paused` |
| `Hidden` | state is not `Approved`/`Active`, **or** the offer has ≥ 3 open reports (`FLAG_SUSPEND_THRESHOLD`). On the **real backend** a report needs a signed-in account and one account counts once per offer, so a single person cannot hide a competitor's offer; reports are also limited to 3 a minute per person |
| `Ended` | now ≥ expiry |
| `Scheduled` | now < start |
| `Live` | everything else |

An admin suspending a merchant sets its live offers to the `Suspended` state, so they are `Hidden` by this rule (§12). Only `Live` offers appear in public lists (`OfferRules.isPublic`). The client re-applies this to its cache, so an offer that expires while
the phone is offline disappears anyway (test: `cachedOffersExpireOnTheClientEvenWithoutANetwork`).

"Valid until 31 Dec" means the end of that day in **Pakistan time** (UTC+5): the instant the next day begins.

## 2. Honest discounts

**Headline percent** (`headlinePercent`) is shown only when it can be stated honestly, otherwise `null` (no big badge):

| Discount type | Headline % |
|---|---|
| Percent | the percent itself |
| Amount off | amount ÷ original price (needs an original price) |
| Fixed price | (original − price) ÷ original (needs an original price above the deal price) |
| Buy X get Y | Y ÷ (X + Y) |
| Free item | none |

**What a merchant may publish** (`OfferValidator.kt`, run in the editor *and* again on the server at submit and approve):

- Title 8–60 characters; no ALL-CAPS titles (≥ 10 characters); banned claims: "guaranteed", "100% free", "risk free",
  "lowest price in pakistan", "no terms".
- Percent discounts between **5 and 90**. At **50 % or more** an original ("was") price is required, so the claim can be checked.
- A fixed price must be below the stated original price; an offer price must be below the original price.
- Must run at least one more hour, end after it starts, last at most **90 days**, and not start more than a day in the past.
- At least one term (each ≤ 140 characters), at least one redemption step, at least one branch.

**Verified means reviewed.** `isVerified` is true only when the source is `Verified` *and* a review timestamp exists; approval by an admin
sets both. Sponsored listings are labelled everywhere. Sponsorship never adds to an offer's score or its rank: the score does not
look at it, and the Home ranking actually docks sponsored offers 5 points.

## 3. The Radar Score (`DealScore.kt`)

A transparent 0–100 heuristic, not a model and not a price guarantee. Every point is shown to the user with a note.

| Part | Max | How |
|---|---|---|
| Discount depth | 40 | headline % capped at 60 % → 0–40 points; 12 points if no % can be stated (e.g. a freebie) |
| Verification | 20 | reviewed by DealRadar 20 · pending 8 · not reviewed 0 (a "verified" flag without a review earns only 8) |
| Freshness | 20 | checked ≤ 6 h ago 20 · ≤ 24 h 10 · older 0 |
| Closeness | 15 | ≤ 1 km 15 · ≤ 3 km 10 · ≤ 5 km 6 · farther 2 · location off 5 (neutral) |
| Popularity | 5 | one point per 40 saves, capped at 5 |

Tiers: **≥ 80 Great deal**, **≥ 60 Good deal**, otherwise **Fair deal**.

## 4. Alerts (`AlertEvaluator.kt`)

- **Price target:** fires when the lowest in-stock total reaches the user's target, and again only if it falls further.
- **Price drop:** fires when the price is ≥ **5 %** below the last notified (or baseline) price.
- **Ending soon:** one reminder per watched offer per day when it is live and ends within 24 h.
- **New nearby:** at most **one per day**, summarising new offers inside the user's radius and interests.
- **Push limits:** at most **4 pushes per day**. No pushes in *daily digest* mode, and none between **22:00 and 08:00 PKT** when quiet hours
  are on. Suppressed alerts still land in the in-app inbox (they are marked "held").
- Each alert type also respects its own preference toggle.

## 4b. Redemption codes

Format `DR-XXXX-XXXX`. Single use, bound to one merchant, expire at the earlier of the offer's expiry and 24 h after creation. The pass
screen renders a **real QR code** from the built-in encoder (`QrCode.kt`: byte mode, error-correction level M, versions 1–3, up to 42
bytes). Its output was checked against an independent decoder (`zxing-cpp`) during development; `QrCodeTests` covers the encoder.
The cashier can also type the code, with automatic formatting.

## 5. Search (`SearchEngine.kt`)

- Text is normalised and tokenised; matching is scored per field (exact > prefix > fuzzy).
- **Typo tolerance by word length:** ≤ 3 letters none, 4–6 letters one edit, 7+ letters two edits. The engine can also suggest a corrected query.
- **Roman-Urdu and spelling variants** expand a token to extra tokens (OR-ed with the original): e.g. *khana* → food, dinner, lunch,
  restaurant; *sasta* → sale, deal, discount; *chai* → tea, cafe; *karhai/kadai* → karahi; *pitza* → pizza; *mobile* ↔ phone, smartphone;
  *salon* → beauty, hair, spa; *gym* → fitness, workout.
- If no offer contains every word, results that match some of them are returned and the UI says so.
- Filters: category, price range, verified-only, distance, expiry window, bank-card discounts (any, or for chosen banks; §16). Sorts include nearest. Results are paginated.
- A bank's name is searchable (*hbl*, *meezan*), and so is *card*, for offers that have a card discount.
- Works **offline** against the cached catalogue.
- Suggestions as you type, plus de-duplicated, capped, clearable recent searches.

## 6. Product matching and comparison (`ProductMatcher.kt`)

Conservative by design: **never merge near-identical models**.

- A title is parsed into model words, storage, RAM and colour; marketing noise ("official", "PTA approved", "sealed", "free delivery", …)
  is ignored. A single size ≥ 64 GB is storage, a smaller one is RAM; with two sizes the smaller is RAM and the larger storage.
- Two listings are `Same` only when model **and** storage/RAM **and** colour all agree. Different storage/colour/RAM is a
  `DifferentVariant`; anything else is a `DifferentModel`. A *missing* attribute is never assumed equal.
- Comparison totals include delivery (`price + delivery`); unknown delivery is shown as "delivery not stated", not as free.
  Refurbished and out-of-stock listings are hidden by default, with a note saying how many.

## 7. "Good time to buy" (`PriceInsights.kt`)

An honest description of the past, deliberately **not a forecast**.

- Needs **≥ 7 price points over ≥ 14 days**; otherwise the verdict is *Not enough history*.
- Compares today with the lowest, average and highest price seen.
- **Good time to buy:** today is within 2 % of the lowest *and* the price has moved at least 5 % between its low and high, **or** today is at
  least 5 % below the average.
- **Pricier than usual:** today is at least 5 % above the average. Otherwise **Typical price**.
- **Suggested alert target:** 5 % below today (whole rupees), but never below the lowest price seen before today when that is lower
  than today's price. Always below the current price.

## 8. Deal ranking and the Radar

- **Home** uses live deals only and builds its sections from them:
  - *For you*: the top 8 by `Radar Score + 15 if the category is one of the user's interests − 5 if sponsored`.
  - *Flash deals*: ≤ 3 hours left, soonest first.
  - *Near you*: inside the chosen radius, nearest first.
  - Category chips (only categories that have live deals) and rule-based collections (e.g. "Buy one, get one", "Under Rs 1,000",
    "Free extras", "Half price or better"), each shown **only when it has content**, never padded with weak deals.
  - When offline it says it is showing cached data.
- **Radar** lists one blip per branch of every live offer inside the radius (1 / 3 / 5 / 10 km, default 3), optionally filtered by
  category, nearest first, on an animated radar, a stylised map or a list. Without location it uses the city centre and says so
  ("approximate").

## 9. Privacy rules the UI follows

- Location is optional; the OS prompt is preceded by an in-app explanation of why, what happens to it, and how to turn it off.
- Browsing never requires an account; sign-in is asked for only when getting a one-time code.
- **Me → Delete my data** wipes every user table and the session on the device. That includes the hidden-ads list, ad frequency counts, the
  pending ad-event queue and the random ad id. Signed in, it first deletes the account on the server (§13); if that fails, nothing is deleted.

- Against a real backend, **Me → Privacy policy** opens the policy (a web page on the same site as the API) in the browser; the demo build has no website, so the row is not shown. The same site has a delete page that works without the app (§15).

## 10. Ads ("Boost")

The numbers below are in `AdPolicy` and `AdPricing` (`domain/logic/AdEngine.kt`) and are **launch placeholders**. Rationale and money flow:
[MONETIZATION.md](MONETIZATION.md).

- **What can be advertised:** one **live** offer (public per §1) with at least an hour left. No free-form creative: the ad *is* the offer.
- **Where:** Home shows at most 5 ad cards, **one after every second section** (a section is a headed row or list: Flash deals, Hot for you, Card discounts, Price drops, each collection and Near you; the tiles and the category chips don't count), so after the 2nd, 4th, 6th, 8th and 10th section, and none when Home has fewer than two (`AdPolicy.adIndexAfterSection`); search shows at most 4,
  after the 3rd, 8th, 13th and 18th organic result, never first, and none when there are fewer than 3 results. Other consumer screens carry **ad strips**, which show the Google banner at Home's size and fall back to a merchant's ad, drawn as the same card Home uses (see "Network fill"): Explore's idle page one; Offer detail, Compare, Alerts, Radar (list view) and Saved (saved and watching tabs) two each; Me one after every second settings card (after Interests, after Notifications and after About & privacy: three, and none for a card pair that has no ad to show); the Deal Deck one, under the top bar, away from the swipe
  card and its buttons. The server offers up to 4 candidates and the strips on a screen share them (each takes a different one), so a screen can also skip one it already shows, such as the detail page of that very
  offer. No ad strip over an **empty state** (no alerts, an empty Saved or Watching list, nothing in range on Radar, an empty Deal Deck): AdMob forbids ads on screens without content (MONETIZATION.md §8.3). No ads on: the Saved codes tab, pass, sign-in, onboarding, About, city picker, developer tools, and every merchant, admin, boost, ad-balance and revenue screen. At most one ad per merchant per response. An offer already listed organically on the same screen is not also shown as an ad.
- **Network fill (Google AdMob), strips:** on every strip (every consumer page except Home's cards and search results) the Google banner comes first, at the same 320x100 size
  as Home's (`AdPolicy.stripFill`). A merchant's ad (the same card Home uses) takes the strip only when the build has no AdMob or Google reported no fill for that strip, and two strips on a page take
  different merchant ads. Only the first **3 strips** of a screen can be banners. A merchant's Boost therefore reaches shoppers on Home and in search; the strips serve a merchant only as a fallback.
- **Network fill (Google AdMob), Home's cards and search results:** a merchant ad is always preferred (`AdPolicy.fill`). A position **no merchant ad is available for** is filled by an AdMob banner,
  but only once the merchant ads have loaded, only on a build that has a network, and for at most **3 positions per screen** (`NETWORK_MAX_PER_SCREEN`). A banner the
  network cannot fill collapses (no empty label). Each carries the app's own **Ad** label. Network banners follow the same screen rules as merchant ads (none on the
  codes tab, pass, sign-in, onboarding, About, city picker, developer tools, merchant, admin, boost, ad-balance or revenue screens), and they do not take part in
  merchant billing, caps or the Radar Score. They ask for non-personalised ads. **A build with a network collects more than a build without one, so the privacy policy and
  the About screen must say so** (§15). Details and setup: [MONETIZATION.md](MONETIZATION.md) section 8.
- **Labelling:** every ad carries an **Ad** label and the merchant's name ("Sponsored by {merchant}" on cards and in the *Why this ad?* sheet), has a *Why this ad?* sheet and a *Hide this ad* action. Hidden
  campaigns stay hidden on that device.
- **Never:** ads do not change organic order, any Radar Score, or the search results themselves. They show the score the offer already has.
  (Separately, an offer flagged `sponsored` by its source still gets the 5-point Home ranking penalty in §8; Boost does not set that flag.)
- **Targeting:** the city, the search words and the category filter only. No personal data. The only identifier is a random per-install id for caps.
- **Frequency:** at most 6 counted views per campaign per Pakistan day on a device; the server backstop is 12 views and 3 taps.
- **Counting:** a view counts after 1 second on screen; a tap counts only on an ad already counted as viewed; each decision token (valid
  30 minutes) bills at most one view and one tap. A merchant's own traffic is never billed.
- **Selection:** by expected revenue per view (CPM bid as is; CPC bid × smoothed tap rate, prior 2 taps in 100 views), × quality `0.6 + 0.4 × Radar Score / 100`,
  × pacing `1 − spentToday / dailyLimit` (floored at 0.25). Ties break by campaign id.
- **Campaign limits:** CPM Rs 100 to 1,000 per 1,000 views (default 250); CPC Rs 5 to 100 per tap (default 15); budget Rs 500 to 100,000;
  daily limit at least Rs 100 and at most the budget; 1 to 30 days and never past the offer's end; at most 3 running boosts; one boost per offer.
  Top-ups Rs 500 to 200,000.
- **Money:** a boost reserves its budget from the prepaid balance; an end of any kind (schedule, budget, offer ended or removed, stop) returns the
  unspent part. `cash collected = free balance + unspent running budget + spend`. Revenue is *earned* only as ads are delivered.
- **Estimate shown to merchants:** assumes 2 % of views are tapped, and says so.

## 11. Adding merchants and products (admin only)

Rules in `CatalogValidator` (`domain/logic/CatalogValidator.kt`), enforced on the server and mirrored on the device.

- **Who:** DealRadar admins only. Nothing a merchant or shopper does can create a merchant or product.
- **Merchant:** a name (not already used, ignoring case and spacing), a category, the owner's Google or Apple email address, an optional valid contact number, and one branch with a name, area, address and opening hours. The branch location must be within 60 km of a launched city.
- **Owner's email:** the Google or Apple address the owner will sign in with; it becomes that merchant's sign-in (lower-cased and checked for a plausible address; a phone number is refused). One email owns one merchant. One of the operator's admin emails can't be used, because the role would not be what the admin intended. Owner emails are shown to admins only, never in the public directory or feed. An owner recorded by phone before sign-in became Google and Apple only still works; give that merchant a new owner email to move it over.
- **Product:** a name and brand (the pair must be new), a category, 1 to 8 variants, each with a label, up to 8 spec lines and 1 to 10 seller prices. At most one price per seller per variant.
- **Seller price:** from Rs 1 to Rs 10,000,000; delivery and fees optional, each up to Rs 100,000; a seller name; an optional warranty and link. It is stored as an *editorial* price, checked now.
- **New merchants start unverified** unless the admin ticks *Verified*. Their offers still go through the normal review before anyone sees them (§1).
- **All or nothing:** a rejected form changes nothing; on the real server a failed save rolls back and answers 503.

## 12. Changing and removing merchants and products (admin only)

The same validator and the same "admin only, all or nothing" rules apply as when adding.

- **Edit a merchant:** name (still unique, ignoring case and spacing; keeping its own name is fine), category, tagline, contact number, *Verified*. A blank owner email keeps the current sign-ins; a different email **replaces** all of them at once, so the old email stops being this merchant's sign-in and becomes an ordinary shopper account (the server stops treating the old email as that merchant at once; an app that is already signed in keeps showing the old role until the person signs out and in). Reserved emails and emails owning another merchant are refused.
- **Suspend and reinstate:** suspending a merchant sets every live or approved offer of theirs to `Suspended` (so none is public), refuses the merchant's attempts to submit offers or resume paused ones (403), and refuses an admin's approval of one of its offers (409) until it is reinstated. Its boosts end through the normal rule that a campaign ends when its offer ends, so the unspent budget returns to its balance (§10). Offers the merchant had paused stay paused. Reinstating restores exactly the offers that suspending took down; boosts that ended do not restart. Both are idempotent.
- **Delete a merchant:** only when nothing customer- or money-related points at it: no customer has claimed a code for its offers and it has no ad balance, ledger entries or campaigns. Otherwise it is refused (409) and suspending is the way. A deleted merchant takes its branches, offers and sign-in numbers with it.
- **Branches:** at most 20 per merchant, the same location and field rules as the first branch, and a name unique within the merchant. A merchant always keeps at least one branch. A branch can't be removed while a submitted, approved, live or paused offer is valid only at that branch (409); an offer valid at several branches just loses it.
- **Edit a product:** the whole product is submitted again, with existing variants and prices identified by their ids. Variants and prices that are left out are removed (with a variant's price history); ones with no id are added; an id that doesn't belong to this product is refused (422), so a stale form can't overwrite another product.
- **Price updates:** a price whose numbers are unchanged keeps its old *checked* time and source; a price that changed is stamped as checked now; the admin can instead say "I have just checked these prices" to re-stamp all of them. A variant gets a new price-history point only when its lowest in-stock *new* total (price plus delivery plus mandatory fees) differs from its latest point.
- **Delete a product:** removes it, its prices and their history. Offers that referred to it stay, without the link.
- **What is not covered:** nothing records who changed what, there is no undo, and a deleted entity is gone for good (the exception being that a merchant with history can't be deleted at all).

## 13. Deleting an account (server)

`DELETE /v1/me`, called by **Me → Delete my data** for anyone signed in, in any role.

- **Erased:** the person's unused and expired redemption codes; the reports they filed; their link to codes they already used; their sign-in if they own a merchant; on the real server also their role document and their Firebase user.
- **Kept, because it is not about them:** a used code's record for the merchant (so "customers have claimed codes" and daily redemption counts stay true), each offer's report count, ad statistics, and money records.
- **A merchant's only owner:** the sign-in is removed and the merchant is suspended (§12), because nothing should stay live with nobody to manage it. The team can assign a new owner and reinstate it. If the merchant has another sign-in it is left alone.
- **The activity log:** entries keep what was done, but the person's number becomes "former team member". Summaries never contain phone numbers.
- **Order and failure:** the device is only wiped after the server confirms. Offline, or a failed save, deletes nothing and the person is told. It is safe to repeat: a second call finds nothing and succeeds.
- **Not covered:** database backups you keep yourself, Google's own logs, and the ID token the person held (it may verify until it expires on a live project).

## 14. The admin activity log (server)

- **Recorded:** merchant create, edit (naming a sign-in number change without the number), suspend, reinstate and delete; branch add, edit and delete; product create, edit and delete; review approve, reject and request-changes; a recorded payment. A suspension that was already in force and a payment reference already credited are not recorded again.
- **Not recorded:** reads, refused or failed requests, and merchants' own offer edits (those have their own lifecycle).
- **Who:** the admin's number; `system` for what the server did itself; "former team member" after that admin deleted their account.
- **Access:** admins only. Newest first, up to 500 per page, with a `before` cursor.
- **Retention:** the newest 5,000 entries; older ones are dropped and deleted from the database.

## 15. The privacy policy and the web delete page (server)

Two public pages, `/privacy` and `/delete-account`, served by `:server` (`LegalPages.kt`, text in `server/src/main/resources/web`).

- **The policy states what the code does, nothing more.** It is a list of facts that must stay true: the email of a Google or Apple sign-in (and a phone number, for anyone who signed in by phone in an earlier version) is collected only at sign-in, and the app asks for no phone number; codes and reports are
  linked to it; the ad request carries only the city, the search words, the categories and a random install id; location never leaves the phone; the banks a person holds cards from stay on the phone (only banks picked in a search filter are sent, with that search), and no card number is ever asked for; merchants see a code and an offer
  but never a phone number; owner emails are visible to admins only; the database can be reached only through the server; the Android and iOS apps contain no analytics, advertising or crash-reporting
  software of other companies **unless the server has `ADMOB_ENABLED=true`**, in which case the policy instead discloses Google's ad software (§10 "Network fill") and
  drops the sentences that would be false ("no advertising software", "doesn't use your advertising ID", "we don't use advertising networks"). **If you change any of these, change the policy and `LegalPages.POLICY_UPDATED` in the same pull request**, and re-check Google Play's Data safety form.
- **Who runs the service is not guessed.** `OPERATOR_NAME` and `CONTACT_EMAIL` fill it in. Missing, the page shows a red "not set" marker and tells search engines not to index it.
- **The delete page does exactly what the app's button does** (§13), after the person signs in with Google: it shows the email back, needs a ticked box, and calls `DELETE /v1/me`. It never deletes
  on a page load, never from a link, and cannot be framed by another site. It does not touch the phone's own data, and says so. It has no phone step, so an account made by phone in an earlier version cannot be deleted there.
- **Not covered:** a person who cannot sign in with Google (or an earlier phone account) can only email the operator; there is no admin tool to delete someone else's account (docs/BACKEND.md, "Limits").

## 16. Bank-card discounts (`CardOffers.kt`, `OfferValidator.kt`)

An offer can carry up to four **card discounts**: "pay with this bank's card and get this much off".

- **What a card discount is:** a bank from the app's list (`Banks.all`: 21 issuers, 15 banks plus HBL Islamic, MCB Islamic, Al Baraka, BankIslami, Easypaisa and PayPak), credit, debit or either, an optional card **network** (Visa, Mastercard, UnionPay, PayPak) and **level** (Classic, Gold, Platinum, Titanium, Signature, Infinite), a percentage from 5 to 50, an optional **most off**, an optional **minimum bill** and the **days of the week** it applies on (none ticked means every day; all seven is the same). Network, level and days are information for the shopper; the card price does not depend on them, so a day-limited discount's *you pay* price holds only on its days, and the row says which days those are. The days are counted in Pakistan time.
  The same card can be listed once: the checks compare the bank, the card type, the network, the level and the days together, so *Platinum 20%* and *Infinite 30%* from one bank can sit on one offer, and so can *40% on Friday* and *15% on Sunday*; listing exactly the same card twice is refused. The merchant enters them in the offer editor; the same checks run on the device and again when the offer is submitted (422 with the reason).
- **Two meanings, set by one switch (`cardOnly`).** Off: the discount is *extra*, on top of the offer, for anyone paying with that card. On: the offer's own discount applies *only* when paying with one of the listed cards.
  Switching it on with no card listed is not kept.
- **The card price** (extra discounts only): the offer price, minus the percentage rounded down to a whole paisa, but never more than *most off*, and none at all if the bill is under the minimum.
  With no offer price to start from, or on a card-only offer (whose own price is already the card price), no card price is shown.
- **Reviewed like everything else a merchant writes.** Card terms go to the admin with the offer; editing a live offer's card discounts pulls it back to draft, like any other change to its terms.
- **DealRadar does not check with the bank.** The merchant states the card discount and the usual reporting and review rules apply; nothing says a bank agreed to it.
- **"Your card" is private.** Which banks a person holds a card from is kept on their phone only (`UserPrefs.myBanks`); the list itself is never sent. Banks picked in the Explore filter are sent with that search, like the other filters (the policy says so). No card number, expiry or name is ever asked for or stored.
- **The sample catalogue's card discounts are made up, except eighteen.** For 18 offers the bank names are real because the list is, but no bank offers those deals. The other eighteen are Bank AL Habib card discounts at fifteen real Lahore restaurants (Jade Café, Chinatown, Bar BQ Tonight, Marco Polo, on or beside MM Alam Road P.F. Chang's, Café Aylanto and Spice Bazaar, and Mandarin Kitchen, Tayto Café, Kitchen Cuisine, Asian Wok, Eggspectation, The Carnivore, Loafology and Monal). **Their figures are second-hand**: they were taken on 10 December 2026 (the last nine on 14 December) from web-search results that quote the bank's pages, because the bank's site could not be opened. They are marked *Unverified*, name that page as their source (source type `WebPage`, shown as “Copied from a web page”, never as “Checked by our team”, because nobody at DealRadar checked them), show the outlets the bank lists, end on the date the bank prints, carry no invented rating, saves, coordinates or branches, and open the bank's page instead of giving a code (a restaurant that is not on DealRadar cannot confirm one). Where a bank page says only “Signature card” the offer accepts any kind of card and says the page does not say which. DealRadar has not checked any of them with the bank or the restaurant, and the bank can change or withdraw them. They are not every MM Alam Road restaurant, only those whose bank offers could be sourced. Do not put the sample into a real, public database.
- **“Add what's new” never overwrites.** An admin can add the sample documents a database is missing (`POST /v1/admin/sample-data?missing=1`). It re-reads Firestore first, writes only documents that are not there, and never changes or deletes one that is. A shopper or a signed-out caller is refused (403 / 401) and nothing is written.
- **“Refresh all sample data” does overwrite, and says so first.** An admin can rewrite every sample document with the current sample (`POST /v1/admin/sample-data?refresh=1`), so a database filled earlier gets the newer card levels, days and restaurants. It overwrites edits made to those sample documents and re-creates sample documents that were deleted, but never touches a document under an id the sample does not use (anything the admin created). The screen shows a confirm step that says this and that it can use up to about 650 of the free plan's 20,000 daily writes. A shopper or a signed-out caller is refused and nothing is written.

### 16.1 The Card discounts row on Home and Trending card deals in Explore (`CardOffers.forYou`, `CardOffers.trending`)

- **Home** shows up to **10** live offers in the person's city that carry at least one card discount, under **Card discounts**. They are ordered by: a card the person holds first, then the biggest percentage on one of *their* cards, then the biggest percentage on any card, then most saved, then id. With no cards ticked in Me it is simply the biggest percentages first.
- **Explore's idle page** shows up to **10** under **Trending card deals**, ordered by most saved, then the biggest percentage, then id.
- **Neither row lifts a sponsored offer.** A boosted offer sits in these rows only where it would sit anyway, and is marked as an ad like everywhere else. Only live, public offers appear, and the rows follow the same city and time rules as the feed.
- **Each card shows** the picture, the discount badge, the title, the merchant, the best bank and percentage, a *Your card* mark when it is one the person holds, and the price they would pay (only when the offer has a price and is not card-only; see above).
- **Home's *See all*** opens the Card offers page (§16.2). The Trending row has no *See all* because the page is one tap away from Home, from Me and from an offer.
- **No new data leaves the phone.** The banks a person holds only reorder the row on the device. The Trending row is the same for everyone.

### 16.2 The Card offers page (`CardBrowser.kt`, `CardOffersViewModel`)

- **What is listed:** every card discount on a live, public offer, one row per card (an offer with two cards is two rows). Expired, draft, unreviewed and card-less offers add nothing. The page can be limited to one place.
- **Filters:** *bank* (tick several: a row passes if its bank is any of them), *card type* (credit or debit), *card network* (one at a time: Visa, Mastercard, UnionPay or PayPak), *card level* (tick several) and *day* (one at a time: Monday to Sunday, with today's chip marked, or *Any day*). A deal with no days listed, or all seven, passes any day; a deal limited to some days passes a day only if it is one of them. Tapping the chosen day, or *Any day*, turns the day filter off. Each row says its days (*Every day*, *Weekdays*, *Weekends*, *Fri–Sun*, *Mon, Wed*). A row that takes any type, any level or any network also passes a narrower choice, because it applies to those cards too. Clearing the filters keeps the sort and the place.
- **Sorts:** *biggest discount* (default; a tie goes to the one ending sooner), *ending soon* (nearest end first, then the bigger discount), *your cards first* (banks ticked in Me first, then the rest by discount). The order never depends on the order the offers arrive in.
- **Headline:** *Up to N% off* with the number of deals, places and banks in what is shown. Bank chips lead with the bank that has most deals; level chips run lowest first and network chips run in a fixed order, and both only list levels and networks that some live deal names (a network row with no chips is not shown). Tapping the network that is already chosen, or *Any network*, turns the network filter off.
- **Your cards stay private.** Which banks a person holds only reorders the list on the device. The page reads the same catalogue as Home and makes no extra request, and no card number is ever asked for.
- **Source of the idea.** The page follows what a Lahore bank-card deals site shows (venue, bank, card level, percentage, validity), which was reviewed only through web-search summaries because the site could not be opened. None of its offers were copied. The sample catalogue's offers are unchanged except that some now name a network, a level and days. The bank's own pages carry no day limits, so the real offers are every day; four made-up offers (a Monday-to-Thursday karahi, a Sunday brunch, weekday pastries and a Friday-to-Sunday burger) show the filter.

## 17. Food pictures (`art/FoodArt.kt`)

- An offer's art is a gradient (`palette`) and a **glyph**. Ten glyphs are *pictures*: `pizza`, `burger`, `fries`, `coffee`, `plate` (a dish), `flame` (a karahi pan on flames), `bread` (naan), `icecream`, `cake` and `wrap`. They are hand-drawn vector illustrations, not photographs, and are drawn on the device from path data, so nothing is downloaded and no licence is involved. Every other glyph keeps the old faint icon.
- **A merchant picks the picture** in the offer editor's artwork row. The pictures are meant for food, café and grocery offers; a shirt or a phone is not given a burger.
- **The server suggests one** when a Food or Café draft is saved with the default icon (`tag`): it looks at the title and subtitle for a dish name (`FoodArt.suggest`). It matches whole words only (plurals allowed), so "team" is not tea, "chipset" is not chips and "steam room" is not steam. It never replaces a glyph the merchant chose, and does nothing for other categories.
- **The sample catalogue's pictures match what is sold.** A test fails if a food picture is on a non-food offer, if a Food offer's title names one dish and shows another, or if a picture is used by no sample offer.
- **Where the picture is not drawn:** on the one-time code (Pass) screen, where white text sits straight on the art, the faint icon is kept so the code stays readable.

## 18. Who may do what: shoppers, merchants and admins (`Principal`, `BackendEngine.require`, `server/Auth.kt`)

**Sign-in proves an account: a Google or Apple email (or, for an account made by phone in an earlier version, a phone number). The server decides what that account may do.** The account never says what it is: the app asks the server (`POST /v1/auth/session`) and shows the role it gets back, and every later request is checked again on the server. Nothing in the app, in a token or in Firestore lets a person promote themselves: Firestore's rules deny every read and write from an app, so only the server can read the roles.

### 18.1 How an account gets its role (checked in this order)

1. **Admin:** the account is in the `ADMIN_EMAILS` (or, for a phone account, `ADMIN_PHONES`) setting of the server (always wins, whatever else is stored for it), **or** its Firestore document `users/you@example.com` (or `users/+923001234567`) says `{ role: "admin" }`.
2. **Merchant:** its document says `{ role: "merchant", merchantId: "m_..." }` and that merchant exists (a missing or unknown `merchantId` grants nothing), **or** it is the *owner email* an admin entered when adding the merchant in the app (stored in `merchantOwners`; it signs in as that merchant at once, with no `users` document).
3. **Shopper:** every other signed-in account.
4. **Visitor:** not signed in. A token that is missing, forged, expired, issued for another Firebase project, or without a phone number or a verified Google/Apple email also counts as a visitor. A visitor can browse and nothing else.

A document or owner email never outranks the admin list, and an owner email never outranks a document. The account must match **exactly as Firebase reports it**: an email in lower case (`you@example.com`), a phone number as `+923001234567`; `ADMIN_EMAILS`, `ADMIN_PHONES` and the `users` document names are compared as written, so `+92 300 1234567` or `0300 1234567` will not match. The server checks the token and looks the role up on every request. A changed `users` document takes effect within about a minute (answers are cached for 60 seconds); a new owner email takes effect at once; `ADMIN_EMAILS` and `ADMIN_PHONES` are read when the server starts, so changing it needs a redeploy. The app shows the new role after the person signs out and in.

**Google and Apple.** The account key of someone who continues with Google or Apple is their **email address, lower-cased**, and it works exactly like a phone number above: `ADMIN_EMAILS` and a `users/you@example.com` document replace `ADMIN_PHONES` and `users/+92...`. The server trusts an email only when Firebase says the sign-in came from `google.com` or `apple.com` **and** the provider marked the address verified; a token from any other Firebase method (email and password, for one) is a visitor, so nobody can register an admin's address on their own and inherit the role. A phone claim, when the token has one, wins over an email. **A phone account and an email account are different accounts**: the same person signing in with their number and with Google gets two shopper accounts with separate codes, and nothing links them. Apple may hand the app a private relay address (`...@privaterelay.appleid.com`); that is that person's account key, and an admin or merchant document would have to use it.

### 18.2 What each role may do

| | Visitor | Shopper | Merchant | Admin |
|---|:-:|:-:|:-:|:-:|
| Browse the feed, search, directory, offer pages, price comparisons (`GET /feed`, `/directory`, `/offers/{id}`, `/compare/{id}`, `POST /search`) | yes | yes | yes | yes |
| Ad delivery and ad views and taps (`POST /ads/decide`, `/ads/events`; capped per device) | yes | yes | yes | yes |
| Look up a code's status (`GET /redemptions/{code}`) | yes | yes | yes | yes |
| Report an offer (`POST /reports`) | no (401) | yes | yes | yes |
| Get a one-time code (`POST /redemptions`) | no (401) | yes | yes | yes |
| Delete your own account (`DELETE /me`) | no (401) | yes | yes | yes |
| Your offers, stats, drafts, submit / pause / resume, redeem a customer's code, ad balance and campaigns (`/merchant/...`) | no (401) | no (403) | **its own only** | no (403) |
| The review queue, revenue, activity log, recording a payment, merchants, branches and products (`/admin/...`) | no (401) | no (403) | no (403) | yes |
| Post an offer for a merchant (live at once, no second review), and pause or resume one (`POST /admin/merchants/{id}/offers`, `.../{offerId}/pause\|resume`) | no (401) | no (403) | no (403) | yes |

- **Roles do not stack.** An admin is refused on `/merchant/...` and a merchant on `/admin/...` (403). A person who is both needs two accounts. An admin or merchant *can* use the shopper features (they are signed in), such as getting a code.
- **A merchant reaches only its own business.** Which merchant it is comes from the account, never from the request: another merchant's offer is refused (403) or not found (404), and a merchant cannot read another's wallet or campaigns.
- **`401 unauthenticated`** means "sign in"; **`403 forbidden`** means "signed in, but your account can't do that". A `403` with another code (for example `payments_manual` on a self-serve top-up) is a different rule, not the role check.
- **Not role checks, but limits that apply to everyone:** per-device ad caps, report and code rate limits, the honest-discount rules and the review queue.

### 18.2a No-server mode

With no server (docs/NO_SERVER.md) the same rules run inside the app, and **Firestore's security rules are the only real protection**. The role comes from the person's verified Google or Apple email and `users/{email}`. It is looked up at sign-in, each time Me opens, and about every five minutes, so a role given after sign-in shows up without signing in again. A lookup that fails is never taken to mean "shopper": sign-in says why (usually: the security rules are not published), a refusal by Firestore leaves the person a shopper until it answers, and having no answer at all (offline) keeps the last known role. Anyone may read the catalogue; only an admin may write it; `users` documents cannot be written from an app at all. A merchant account can use its screens, but what it saves is not written to Firestore, and ad billing, the wallet and single-use codes are not shared between phones. An admin's post requires every chosen branch to belong to that merchant (422 otherwise): this also applies to a merchant's own drafts.

### 18.3 Making someone an admin or a merchant

- **Admin by email (Google or Apple sign-in):** add the address to `ADMIN_EMAILS` (comma separated) and redeploy, **or** run `./gradlew :server:run --args="set-admin you@example.com"` on your own computer (it writes `users/you@example.com` with `role` = `admin`), **or** create that document by hand. The address is lower-cased, and the person must then sign in with Google or Apple using that address.
- **Admin by number:** add the number to `ADMIN_PHONES` (comma separated, `+923001234567`) and redeploy, **or** run `./gradlew :server:run --args="set-admin 03001234567"` on your own computer (it writes the Firestore document `users/+923001234567` with `role` = `admin`, normalising the number; it refuses a number that is a merchant in `users` unless you add `--force`; see [BACKEND.md](BACKEND.md) "Making yourself an admin"), **or** create that document by hand in the console. Prefer `ADMIN_PHONES` for the one or two owners: it also stops that number being used as a merchant's sign-in number.
- **Merchant:** in the app, as an admin: Me → DealRadar team → Merchants → Add a merchant, and enter the owner's Google or Apple email. Or create `users/owner@example.com` (or `users/+923001234567` for an earlier phone account) with `role` = `merchant` and `merchantId` = the id of a merchant that exists.
- **Remove access:** delete the `users` document (it applies within a minute), or remove the number from `ADMIN_PHONES` and redeploy; for an app-created merchant, change the owner email or suspend or delete the merchant.
- The demo build (no server) has one fixed demo account, a demo merchant (`+92 300 0000001`, code `123456`), so the merchant screens can be tried; the real server has none.
  **The demo has no admin account at all**, and nothing signs anyone in as an admin by a tap, in any build: an admin exists only on a real server, and the admin screens are listed in **Me** only for a signed-in admin
  (the demo build's *Developer tools* are listed for everyone; they change nothing on a server). A merchant or shopper session never opens an admin screen. The demo merchant keeps a one-tap button on the merchant screens.

### 18.4 What is not covered

- No finer roles (read-only admin, a second user for a merchant, staff who can redeem but not edit): a merchant is one account (an email, or a phone number from an earlier version, through a `users` document).
- Nothing records a role change made by hand in Firestore. The activity log covers admin actions inside the app.
- A Firebase sign-in token stays valid for up to an hour; the role is looked up on each request, so a removed admin loses access within the cache time even while the token is still valid.
- Tested on the emulators and with fakes, never against a live Firebase project.

