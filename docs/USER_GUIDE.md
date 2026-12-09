# User guide

What each part of the app does and how to try it. Also a five-minute demo script.

> **Honesty note.** This guide was written from the code, the view-model tests and the screen sources. The Compose UI has never been
> run in the environment where it was written (see the README status table), so layout, animation and visual details are
> described by intent. Expect to correct small details after the first real run.

## The five tabs

| Tab | What it is for |
|---|---|
| **Home** | Today's live deals around you, built fresh from the catalogue (see [Product rules §8](PRODUCT_RULES.md)) |
| **Explore** | Search and filter every live deal; compare products across sellers |
| **Radar** | What's physically near you: animated radar, stylised map, or list |
| **Saved** | "My deals": three sections: *Saved*, *Watching*, *Wallet* |
| **Me** | Settings, sign-in, merchant and admin entry points, demo tools |

Navigation is a floating pill at the bottom; the selected tab expands to show its name. Back: Android system back, **Esc** on desktop,
a swipe in from the left edge on any platform (needed on iOS).

## Home

A time-of-day greeting, your city and whether distances are exact ("near you") or approximate (city centre), a bell with your unread
count, and a search pill that takes you to Explore. Below that, sections that appear only when they have something to show:
**⚡ Flash deals** (≤ 3 h left), **Hot for you** (ranked by Radar Score, nudged by your interests), a watchlist **Price drops** strip,
themed collections (e.g. *Under Rs 1,000*, *Buy one, get one*) and **Near you**. There are also shortcuts to the **Radar** and the
**Deal Deck**. When you're offline a banner says deals are cached.

## Explore (search)

- Type anything; suggestions appear as you type, recent searches are kept (and can be cleared). With an empty box you see *Trending in Lahore* and *All live deals*. Try `karhai`, `pitza`, `sasta khana`,
  `mobile`: typos and Roman-Urdu spellings are understood.
- If no deal matches every word, results matching some of them are shown, with a note saying so.
- **Filters:** category, price range (applies to deals that show a price), verified-only, distance, ending window. **Sort** is a menu next to the filters (it includes nearest).
- Products show as "same product, every seller" cards with the number of variants; tap through to **Compare**.
- Works offline against what's saved on the device ("Searching deals saved on this device").

## Offer detail

The deal's artwork, discount, price, the **Radar Score** with its five parts and a note on each, where it comes from, when it
was last checked and whether it was reviewed by DealRadar. Then terms, how to redeem, where it's valid (with **Directions**) and:

- **Get code**: needs sign-in and a connection; gives a one-time code (shown on the **Pass** screen). **View my code** once you have one.
- **Save** (heart), **Share**, **Remind me before it ends** / **Stop reminder**.
- **Compare prices across sellers** when the offer is linked to a product, and **More like this**.
- **Report a problem** with a reason and optional details. Three open reports pull an offer from public lists until it's checked; reporting
  is rate-limited (3 per minute).
- Ended, paused or unavailable offers say so plainly instead of offering a code; offline, you see the details saved on the device.

## Compare

Pick a variant (storage/colour/model are never mixed). Each seller shows price, delivery and a **total**; the lowest in-stock new total is
highlighted and "{x} less than the most expensive" is shown. New-only and in-stock-only are on by default, with a count of what's hidden;
unknown delivery says "delivery not stated". The price-history chart is touch-draggable and carries a **Good time to buy / Typical /
Pricier than usual / Not enough history** verdict with lowest / average / highest. **Get a price alert** sets a target (suggested for you);
leave it empty to be alerted on drops of 5 % or more.

## Radar

Shows deals within **1 / 3 / 5 / 10 km** (default 3) of you, optionally by category, in three views: an animated **radar**, a **stylised map**
(drag and pinch), and a **list**. Tapping a blip opens a panel with the deal; several deals at one place are grouped ("+2 more at this
place"). Without location permission it centres on the city and labels everything approximate.

## Deal Deck

Swipe cards like a dating app: **right = save, left = skip** (or use the buttons). Skipped deals don't come back on later visits, **Undo**
reverses the last swipe, and **Bring back skipped deals** resets the deck. When you've been through everything: "You're all caught up".

## Saved

- **Saved:** hearts you've tapped, split into live and ended, with undo after removing. Works offline from a saved snapshot.
- **Watching:** products whose price you follow and deals you want a reminder for. Edit a target, see *Price dropped / rose / no change*,
  stop watching.
- **Wallet:** your one-time codes (*Ready to use* / *Redeemed* / expired) and **total saved with DealRadar** (only codes a merchant confirmed
  count).

## Pass (your one-time code)

A scannable **QR code** and the code in text (`DR-XXXX-XXXX`), the validity window and a **Copy code** button. It updates to *Redeemed* (with
how much you saved) as soon as the merchant confirms it. A code works once and only for that merchant.

## Alerts

An inbox of price targets reached, price drops, ending-soon reminders and "new deals near you", filterable by type, with **Mark all read**.
Tapping an alert opens the thing it's about. Pushes are capped at four a day and held back in quiet hours or digest mode (marked
*held*); the inbox entry is always kept.

## Me

Location (with an in-app explanation before the system prompt), city (only launched cities can be chosen; others offer a waitlist), nearby
radius, interests, notification switches (price drops, new deals nearby, ending soon, quiet hours 22:00–08:00, daily digest), theme
(System / Light / Dark), language (English / اردو, with right-to-left layout), *How DealRadar works*, **Delete my data**, and the demo
tools and merchant/admin entries.

## Merchant tools (demo)

**Me → Run a business?** (use *Try the demo merchant*, or sign in with `+92 300 0000001`, code `123456`).

- **Dashboard:** views / saves / redeemed over the last days (tap a number to switch the chart), and your offers grouped as *Needs your
  attention*, *Live*, *In review*, *Drafts*, *Paused*, *Ended*, with Edit / Submit / Pause / Resume. A reviewer's note is shown on offers that
  need changes.
- **New offer / Edit:** title, category, discount type, prices, start and duration, branches, conditions, redemption steps, artwork, with a
  **live preview** and the honest-discount rules checked as you type ([Product rules §2](PRODUCT_RULES.md)). *Save draft* accepts an
  incomplete offer; *Submit for review* needs everything valid.
- **Redeem code:** type the customer's code (formatting is automatic); success shows what they saved. Used, expired, unknown or
  other-merchant codes give a clear error.

## Admin queue (demo)

**Me → Admin review queue**, *Use the demo admin* (or `+92 300 0000000`). Pick a submitted offer, read its details, then **Approve and publish**,
**Request changes** or **Reject**. The last two need a note of at least 10 characters, which the merchant sees.

## Developer tools (demo)

**Me → Developer tools** drives the mock server so every state can be shown on demand:

| Tool | Effect |
|---|---|
| Go offline | every request fails; the app falls back to its cache and says so |
| Move the server clock (+3 h, +12 h, +24 h, +72 h) | offers really expire, reminders and alerts fire, caches go stale |
| Tick the market | prices move and a flash deal may appear; watchlist alerts follow |
| Replay onboarding | shows onboarding again |
| Wipe local data | clears everything stored on the device |

## Five-minute demo script

1. **Onboarding:** Lahore → pick a few interests → *Not now, use the city centre* (or allow location).
2. **Home → Explore:** search `pitza` (typo fixed) and `sasta khana` (Roman Urdu).
3. **Open a deal:** tap the Radar Score to see its five parts; *Get code* → sign in with any mobile number and code `123456`.
4. **Pass:** see the QR code. Then **Me → Run a business? → Try the demo merchant → Redeem code**, type the code: success. Back in the Wallet the
   code now reads *Redeemed*.
5. **Compare:** open a product, set a price alert just under today's price. **Me → Developer tools → Tick the market** until it fires; check **Alerts**.
6. **Go offline** in the dev tools: Home and Search keep working from cache and say so. **Move the server clock +24 h** and watch short offers end.
7. **Admin:** create an offer as the merchant (see the live preview and validation), submit it, approve it as the demo admin, and see it
   appear on Home.
8. **Me → Language → اردو** to see right-to-left layout.
