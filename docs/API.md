# API contract (`/v1`)

The app talks to a versioned REST contract. It has two hosts, running the **same rules**:

- **Demo mode (default):** `BackendEngine` (`core/.../data/remote/`) served in-process through Ktor's `MockEngine`, with simulated latency.
  The base URL baked into the client, `https://api.dealradar.app/`, is never contacted.
- **Real backend:** the `:server` module serves the same engine over HTTP and stores its data in Firestore. See [BACKEND.md](BACKEND.md).

The contract lives in `Api.kt` (interface `DealRadarApi` and the endpoint table in its KDoc); the URL table (method, path, status codes) is
written once in `ApiRouter.kt` and used by both hosts; the behaviour is in `BackendEngine.kt` and `AdServer.kt`; sample data is in `SeedData.kt`.
Sections below marked *demo only* or *real backend only* say where the two differ.

## Conventions

- **JSON** bodies, `kotlinx.serialization` models from `domain/model` and `Api.kt`.
- **Auth:** `Authorization: Bearer <token>`. In demo mode the token comes from `POST /v1/auth/verify`; against the real backend it is a
  **Firebase ID token** (see "Auth" below), from an SMS code checked by Firebase on the device or, when the server offers it, a WhatsApp code checked by the server (`/v1/auth/whatsapp/*` in "Real backend only"). Roles: `consumer`, `merchant`, `admin`.
- **Errors:** a non-2xx response carries `{"code": "...", "message": "..."}`. The client maps it to `ApiException.Http(status, error)`;
  transport failures become `ApiException.Network` (the UI treats that as "offline").
- **Pagination:** cursor based (`cursor` in, `nextCursor` out). Feed responses include `serverTime`, which the client uses to correct
  its clock.
- **Money** is integer minor units (`Money(minor, "PKR")`): never floats. **Instants** are ISO-8601 UTC.

## Endpoints

### Public

| Method & path | Body → response | Notes |
|---|---|---|
| `GET /v1/feed?city&category&cursor&limit` | → `FeedPage` | Public (live) offers only; unlaunched cities return none |
| `GET /v1/directory?city` | → `Directory` | Merchants, branches, products |
| `POST /v1/search` | `SearchRequest` → `SearchPage` | Filters (including `cardOffersOnly` and `banks[]` for bank-card discounts), sort, typo tolerance, pagination; a bank's name is searchable text |
| `GET /v1/offers/{id}` | → `Offer` | Non-public offers are not fetchable; an ended offer answers **410** |
| `GET /v1/compare/{productId}?variant` | → `ProductComparison` | Prices per seller for one variant, plus price history |
| `POST /v1/reports` | `OfferReport` → 204 | **Rate limited: 429 after 3 per minute.** Three open reports pull an offer from public lists |

### Consumer (auth)

| Method & path | Body → response | Notes |
|---|---|---|
| `POST /v1/auth/otp` | `{phone}` → 204 | 422 `invalid_phone` if fewer than 10 digits |
| `POST /v1/auth/verify` | `{phone, code}` → `Session{token, role, merchantId?}` | 401 `invalid_code`. Demo code `123456` |
| `POST /v1/redemptions` | `{offerId, branchId?}` → `Redemption` | Needs sign-in. Returns the existing active code if the user already has one for this offer |
| `GET /v1/redemptions/{code}` | → `Redemption` | 404 `not_found`; an active code past its expiry is reported `Expired` |

### Merchant (auth, role `merchant`)

| Method & path | Body → response |
|---|---|
| `GET /v1/merchant/offers` | → the merchant's offers (any state) |
| `GET /v1/merchant/stats` | → `MerchantStats` (daily views / saves / redemptions) |
| `PUT /v1/merchant/offers` | `OfferDraftInput` → `Offer` (create or update a draft). `cardOffers[]` (`{bank, kind: Any/Credit/Debit, percent, maxOff?, minSpend?}`, at most 4) and `cardOnly` carry the bank-card discounts; checked at submit (422), see [PRODUCT_RULES §16](PRODUCT_RULES.md) |
| `POST /v1/merchant/offers/{id}/submit` | → `Offer` (runs server-side validation) |
| `POST /v1/merchant/offers/{id}/pause` · `/resume` | → `Offer` |
| `POST /v1/merchant/redeem` | `{code}` → `Redemption` |

### Ads: delivery (anonymous allowed)

| Method & path | Body → response | Notes |
|---|---|---|
| `POST /v1/ads/decide` | `AdRequest{placement, city, query, categories, exclude, max}` → `AdResponse{ads, serverTime}` | Contextual only. Each `AdDecision` carries a **token** (`id`) valid 30 minutes. `placement` is `Home`, `Search` or `Banner`; `max` is capped by it (Home 2, Search 2, Banner 2 candidates of which the screen shows one). Search ads are returned only if the same search engine would match their offer to `query` + `categories` |
| `POST /v1/ads/events` | `AdEventBatch{deviceId, events:[{decisionId, type: Impression\|Click}]}` → `AdEventResult{accepted, ignored}` | **This is what is billed.** Ignored (never billed): unknown or expired token, repeat of the same token, device over its daily cap (12 views / 3 taps per campaign), a tap without a prior view, the signed-in merchant's own traffic, an ended or paused campaign |

### Merchant: ads (auth, role `merchant`)

| Method & path | Body → response | Errors |
|---|---|---|
| `GET /v1/merchant/wallet` | → `WalletView{balance, entries}` | |
| `POST /v1/merchant/wallet/topups` | `TopUpRequest{amount, method, idempotencyKey}` → `WalletView` | 422 `bad_amount` (Rs 500 to 200,000), 422 `bad_request` (no key). **Repeating a key never credits twice.** In the mock every method succeeds at once; a real backend credits only after the provider confirms ([MONETIZATION.md](MONETIZATION.md) §5.4) |
| `GET /v1/merchant/campaigns` | → campaigns, newest first | |
| `POST /v1/merchant/campaigns` | `CampaignInput{offerId, model, bid, budget, dailyCap, days}` → `AdCampaign` | 402 `insufficient_funds`, 409 `already_boosted` / `too_many_campaigns`, 404 `offer_not_yours`, 422 `offer_not_live` / `offer_ends_soon` / `bad_bid` / `bad_budget` / `bad_daily_cap` / `bad_days`. Reserves the budget from the balance |
| `POST /v1/merchant/campaigns/{id}/pause` · `/resume` · `/stop` | → `AdCampaign` | 404 `not_found`, 409 `invalid_state`. Stop (and any other end) returns the unspent budget |

### Admin (auth, role `admin`)

| Method & path | Body → response |
|---|---|
| `GET /v1/admin/review-queue` | → submitted offers |
| `POST /v1/admin/review/{id}` | `{decision: Approve\|Reject\|RequestChanges, note}` → `Offer` |
| `GET /v1/admin/revenue` | → `RevenueReport{cashCollected, adRevenue, heldForMerchants, impressions, clicks, activeCampaigns, days[14], merchants[]}` |
| `POST /v1/admin/wallet/credits` | `AdminCreditRequest{merchantId, amount, method, reference}` → `WalletView` (that merchant's wallet). Records a payment DealRadar **actually received**. Idempotent on `reference`: repeating it credits nothing more. 404 `not_found` (no such merchant), 422 `bad_amount` (Rs 500 to 200,000) / `bad_request` (no reference) |
| `GET /v1/admin/audit?limit=&before=` | → `AuditPage{entries[AuditEntry{id, seq, at, actor, action, target, summary}], hasMore}`, newest first. `limit` 1 to 500 (default 100); pass the last entry's `seq` as `before` for the next page. See "The activity log" below |
| `DELETE /v1/me` | any signed-in role → `AccountErasure{codesRemoved, usedCodesUnlinked, reportsRemoved, merchantSuspended?}`. Erases what the server holds about the caller; the real server then also deletes their Firebase user. 401 `unauthenticated`; on the real server also 502 `erase_incomplete` (see "Deleting an account" below). Safe to repeat |
| `GET /v1/admin/merchants` | → `[AdminMerchant{merchant, branches[], ownerPhones[], offers, liveOffers}]`, sorted by name. `ownerPhones` are private: only this endpoint returns them |
| `POST /v1/admin/merchants` | `MerchantInput{name, category, tagline, contactPhone?, ownerPhone, verified, branch: BranchInput{name, area, address, lat, lon, hours}}` → `AdminMerchant`. Creates the merchant, its first branch, and the owner's sign-in. 422 `validation_failed` (the message lists every problem), 409 `duplicate_merchant`, 409 `owner_in_use` (the number already owns a merchant, or is a demo or admin number) |
| `PUT /v1/admin/merchants/{id}` | `MerchantUpdate{name, category, tagline, contactPhone?, ownerPhone, verified}` → `AdminMerchant`. A blank `ownerPhone` leaves the sign-in numbers as they are; a different number **replaces** every number the merchant had. 404 `not_found`, 422 `validation_failed`, 409 `duplicate_merchant`, 409 `owner_in_use` |
| `POST /v1/admin/merchants/{id}/suspend` | → `AdminMerchant` (`merchant.suspended = true`). Takes every live or approved offer of the merchant to `Suspended`, so it leaves the public feed; the merchant can no longer submit offers or resume paused ones (403 `merchant_suspended`), and approving one of its offers answers 409 `merchant_suspended`. Boosts of those offers end by themselves and the unspent budget returns to its balance. Idempotent |
| `POST /v1/admin/merchants/{id}/reinstate` | → `AdminMerchant`. Puts those offers back to `Approved` (live once their start time has passed). Boosts that ended while it was suspended do not restart; the merchant launches a new one. Idempotent |
| `DELETE /v1/admin/merchants/{id}` | → `204`. Removes the merchant, its branches, its offers and its sign-in numbers. 409 `merchant_has_history` if customers have already claimed codes for its offers or it has ad balance or boost history (suspend it instead); 404 `not_found` |
| `POST /v1/admin/merchants/{id}/branches` | `BranchInput{name, area, address, lat, lon, hours}` → `AdminMerchant`. At most 20 branches; the location must be within 60 km of a launched city. 422 `validation_failed`, 409 `duplicate_branch` (same name, ignoring case and spacing, at the same merchant) |
| `PUT /v1/admin/branches/{id}` | `BranchInput` → `AdminMerchant` (the owning merchant). 404, 422, 409 `duplicate_branch` |
| `DELETE /v1/admin/branches/{id}` | → `AdminMerchant`. Offers valid at several branches simply lose this one. 409 `last_branch` (a merchant keeps at least one), 409 `branch_in_use` (a submitted, approved, live or paused offer is valid only here) |
| `GET /v1/admin/products` | → `[AdminProduct{product, sellerPrices}]`, sorted by brand then name |
| `GET /v1/admin/products/{id}` | → `AdminProductDetail{product, prices[SellerPrice]}`: everything the edit screen needs, including each price's `id`, `checkedAt` and `source`. 404 `not_found` |
| `POST /v1/admin/products` | `ProductInput{name, brand, category, variants[VariantInput{label, specs{}, prices[SellerPriceInput{sellerName, kind, priceRupees, deliveryRupees?, feesRupees?, condition, warranty?, inStock, url?}]}]}` → `AdminProduct`. Up to 8 variants and 10 prices each; also records the first price-history point. 422 `validation_failed`, 409 `duplicate_product` |
| `PUT /v1/admin/products/{id}` | `ProductInput` (the same shape as creating; add `markAllChecked: true` to re-stamp every price as checked now) → `AdminProduct`. Existing variants and prices are matched by their `id` (a `VariantInput` or `SellerPriceInput` with no `id` is new; one left out is removed with its price history). An unchanged price keeps its old `checkedAt` and source; a changed one is stamped now. A new price-history point is added for a variant only when its lowest in-stock New total changed. 404 `not_found`, 422 `validation_failed`, 422 `unknown_variant` / `unknown_price` (an id that doesn't belong to this product: reload and retry), 409 `duplicate_product` |
| `DELETE /v1/admin/products/{id}` | → `204`. Removes the product, its prices and its price history. Offers that pointed at it stay, without the link. 404 `not_found` |

### Real backend only

| Method & path | Body → response | Errors |
|---|---|---|
| `POST /v1/auth/session` | no body; `Authorization: Bearer <Firebase ID token>` → `Session{token, role, merchantId?}` (the token echoed back) | 401 `unauthenticated` (missing, forged, expired or wrong-project token), 401 `phone_required` (a valid token that has no phone number) |
| `GET /v1/auth/channels` | → `{whatsapp: bool}`. Public. Whether this server can send sign-in codes through WhatsApp (SMS always works). The app asks once on the sign-in screen and shows the WhatsApp choice only on `true`. | |
| `POST /v1/auth/whatsapp/send` | `{phone}` → `{resendInSeconds, expiresInSeconds}`. Public (it is how you sign in). Sends a 6-digit code to the number as a WhatsApp message. The number is normalised like everywhere else (`0300 1234567` and `+923001234567` are the same). | 422 `invalid_phone`; 422 `not_on_whatsapp` (use SMS); 429 `rate_limited` with `Retry-After` (one a minute and five an hour per number); 503 `whatsapp_unavailable` (not set up, or the server's daily cap is reached); 502 `whatsapp_failed` (Meta refused or could not be reached) |
| `POST /v1/auth/whatsapp/verify` | `{phone, code}` → `WhatsAppTokens{idToken, refreshToken, expiresInSeconds, newAccount}`. Public. On the right code it finds or creates the Firebase user for the number and returns a real Firebase sign-in; the `idToken` then goes in `Authorization: Bearer` exactly like an SMS sign-in's, and `POST /v1/auth/session` gives the role. `newAccount` is true when the number had no account and no merchant or admin role before. | 422 `invalid_code` (the message says how many tries are left); 422 `code_expired` (never asked for, expired, used, or burnt by five wrong tries); 429 `too_many_attempts` (five wrong tries on this code, or ten an hour on this number); 502 `sign_in_failed` (the code was right but Firebase could not finish; the code is used up, ask for a new one) |
| `POST /v1/auth/whatsapp/refresh` | `{refreshToken}` → `WhatsAppTokens` (a new `idToken`; Firebase may also return a new `refreshToken`, which replaces the old one; `newAccount` is always false). Public. | 401 `refresh_rejected` (Firebase refuses it for good: revoked, or the account was deleted, so the person signs in again); 502 `refresh_failed` (try again; keep the tokens) |
| `GET /healthz` | → `ok` (not under `/v1`; for health checks) | |
| `GET /privacy` | → HTML | The privacy policy. Public, no sign-in. Served by `:server` from `resources/web`, filled in from `OPERATOR_NAME` and `CONTACT_EMAIL`. Cacheable (`public, max-age=300, s-maxage=900`); never framed (`X-Frame-Options: DENY`); `noindex` until the operator is set. |
| `GET /delete-account` | → HTML | The web "delete my account" page. It signs the person in itself (Firebase phone code, in the browser), then calls `DELETE /v1/me` with their ID token. Same headers as `/privacy`. |
| `GET /assets/delete-account.js` | → JavaScript | The page's script. |

### Demo only

`POST /v1/auth/otp`, `POST /v1/auth/verify` (fixed code `123456`), `POST /v1/dev/tick` (moves prices, may add a flash deal) and `POST /v1/dev/ad-traffic` (pushes simulated views and taps through the real metering path; behind *Ad revenue → Simulate some traffic*) exist for the demo. **The real server answers 404 for all four**, and it refuses `POST /v1/merchant/wallet/topups` with **403 `payments_manual`**: against the real backend only an admin can add money (`POST /v1/admin/wallet/credits`).

## Behaviour worth knowing

**Offer lifecycle.** `Draft → Submitted → (Active | Approved | ChangesRequested | Rejected)`, then `Paused` / `Expired` / `Suspended`.
Approving gives `Active` if the offer has already started, otherwise `Approved` (live once its start time passes), and stamps the
offer as verified by the review team. Editing a live offer sends it back to `Draft` (it re-enters review). Public visibility is
*derived* (see [Product rules](PRODUCT_RULES.md)), never stored as a flag.

**Ownership and roles.** A merchant sees only their own offers: submitting someone else's answers **404**, saving over it **403**
`forbidden`. Calling an endpoint for another role is **403** `forbidden`; calling without a token is **401**.

**Review rules.** Only `Submitted` offers can be reviewed (else **409** `invalid_state`). Approve re-validates the offer (else **422**
`validation_failed`). Reject / request-changes without a note get a default note; the admin UI requires one of 10+ characters.

**Server-side validation.** `submit` re-runs the same `OfferValidator` the editor uses client-side; the client check is for fast feedback,
not trust.

**Redemption codes.** Format `DR-XXXX-XXXX`. Single use; scoped to the offer's merchant; expire at the earlier of the offer's expiry and
24 hours after creation. Redeeming errors: 404 `code_not_found`, 403 `wrong_merchant`, 409 `already_redeemed`, 409 `expired`. Anonymous
callers cannot create or redeem codes.

**Ads and money.** Money is integer paisa everywhere, but ad **spend is metered in milli-paisa** (`MILLI = 1000`) so a per-view price is exact; a campaign's `spentMilli` is the source of truth and the `Money` fields are derived. The invariant `cash collected = free balance + unspent running budget + spend` holds after every operation. A campaign ends on its schedule, when its budget cannot cover one more billable event, when its offer ends or is removed, or when stopped; ending releases the whole unspent budget (a sub-paisa remainder stays with the platform). An offer that is merely paused or back in review only stops serving. Full rules: [Product rules §10](PRODUCT_RULES.md).

**Auth, demo mode.** Phone numbers are normalised client-side to `+923XXXXXXXXX` (accepts `0300 1234567`, `+92 300 1234567`, `923001234567`).
The demo merchant phone `+92 300 0000001` yields a `merchant` session, and the owner phone of any merchant created through
`POST /v1/admin/merchants` a `merchant` session for that merchant; anything else is a `consumer`. **The demo has no admin account**: `EngineConfig.demoAdminPhones`
is empty, so no number signs in as an admin through this path (only tests set one). On a real server an admin is a number in `ADMIN_PHONES` or a `users/{phone}` document.

**Auth, real backend.** Firebase Authentication sends and checks the SMS code on the device and issues an ID token. The app sends that token as the
Bearer token on every request (fetched fresh each time, so refreshes apply). The server verifies it with the Firebase Admin SDK on every request; a missing,
forged, expired or wrong-project token is treated as **anonymous**, and so is a valid token with no `phone_number`. The role comes from the server only: a phone in
the `ADMIN_PHONES` environment variable, or the Firestore document `users/{E.164 phone}` (`{role, merchantId}`), or the owner phone an admin gave a merchant when creating it
(the `merchantOwners` collection, checked on every lookup rather than cached), else `consumer`; a `merchantId` naming no merchant grants
nothing. Lookups are cached for up to a minute, and the app caches the role in its session, so a role change shows after the person signs out and in again.

**Creating merchants and products.** Only admins can (anyone else gets **401**/**403**). The same `CatalogValidator` rules run in the app for quick feedback
and again on the server, which is the one that counts: the branch location must be within 60 km of a launched city, prices are whole rupees from 1 to 10,000,000,
and there are limits on variants, prices and specs. Names are compared ignoring case and spacing. Each seller price is stored with source `Editorial` and
`checkedAt` = the time of creation.

**Changing and deleting them.** The same admin-only rules and validator apply to every change below, and a rejected request changes nothing. A merchant can be edited,
suspended and reinstated, and deleted only while nothing money- or customer-related points at it; branches can be added, edited and removed one at a time; a product
is edited as a whole (see `PUT /v1/admin/products/{id}`), so a later price update is just an edit with the new numbers. Every change is saved the same way as any
other write: with the real backend, a failed Firestore write answers 503 and nothing changed, and deleted merchants, branches, offers and products are removed from Firestore too, so they don't come back after a restart.

**Deleting an account.** `DELETE /v1/me` removes the caller's unused and expired redemption codes, the reports they filed, and the link between them and any code they already used at a shop (that
record stays for the merchant, without a person attached). If the caller is the only sign-in number of a merchant, the number is removed and the merchant is **suspended** (so nothing stays live
with nobody able to manage it); an admin can give it a new owner and reinstate it. In the admin activity log the caller's number is replaced by "former team member". What stays: the
money records, ad statistics, and each offer's report count (an aggregate, not about anyone). The request is idempotent: calling it again finds nothing and succeeds. On the real server the engine's records are erased and saved first;
only then are the `users/{phone}` role document and the Firebase user deleted. If the database can't save, the answer is **503** `storage_unavailable` and nothing at all has changed (the Firebase user is not touched); if removing the sign-in
fails after the records are gone, the answer is **502** `erase_incomplete` and asking again finishes the job. The app calls this first when someone is signed in, and wipes the device only after it succeeds.

**The activity log.** Every admin action that changes something is recorded by the server: creating, editing, suspending, reinstating and deleting merchants, adding, editing and removing branches,
creating, editing and deleting products, review decisions (approve, reject, request changes) and recorded payments. Reads, refused requests, a repeated suspension and a repeated payment reference add nothing, and a change
that failed to save leaves no entry either. An entry has the admin's number (or `system` for something the server did itself, such as suspending a merchant whose owner deleted their account), a machine-readable `action`
(`merchant.suspend`, `product.update`, `offer.approve`, `wallet.credit`, ...), a `target` (`merchant:m_1`), and a one-sentence `summary` with names and never a phone number. The newest 5,000 entries are kept. It is a team record, not tamper-proof evidence: anyone who can edit the database can edit it.

**Differences on the real backend.** Reports (`POST /v1/offers/{id}/report`) need a signed-in phone, count once per person per offer, and are limited to 3 a minute per
person. Redemption codes and ids come from a cryptographic random source. Requests over 64 KB get 413 `too_large`. Responses carry `Cache-Control: no-store`.
If a write to Firestore fails the server answers **503 `storage_unavailable`** and nothing has changed, so retrying is safe. Ad views and taps are saved within about two
seconds rather than per request.

## Going to a real backend

The repository now includes one: the `:server` module (Ktor on Cloud Run behind Firebase Hosting, Firestore for data, Firebase phone sign-in). Setup, deployment, roles,
onboarding data and the untested parts are in [BACKEND.md](BACKEND.md). To point an app build at it, give Android the property
`-Pdealradar.backendUrl=https://<project>.web.app` (plus `google-services.json`), or give iOS `DealRadarBackendURL` (plus `GoogleService-Info.plist`); without them the app stays in demo mode.

To write a **different** backend instead, keep to the contract above: the tests in `core/src/commonTest/.../ApiTests.kt` and `server/src/test/.../ContractTests.kt` read as an executable spec
(rate limits, lifecycle, single-use codes, ads and money). What is still open either way:

1. Alert evaluation is on the device; move it server-side with push notifications (see [Architecture](ARCHITECTURE.md)).
2. The session token is stored in the app database; move it to the Keystore/Keychain.
3. Ad events from anonymous devices are trusted by `deviceId`; add App Check or signed delivery and invalid-traffic detection (see [MONETIZATION.md](MONETIZATION.md) §5 and §7).
4. Real payment collection (see [BACKEND.md](BACKEND.md), "Limits and not built yet").
