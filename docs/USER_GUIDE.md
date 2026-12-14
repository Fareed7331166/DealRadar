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
themed collections (e.g. *Under Rs 1,000*, *Buy one, get one*) and **Near you**. A **💳 Card discounts** row (below *Hot for you*) lists the deals that take a bank card's discount, with the cards you ticked in *Me → My bank cards* first and the price you would pay; *See all* opens the **Card offers** page (see below). Up to two cards marked **Ad** may sit between sections (see *Ads* below). There are also shortcuts to the **Radar** and the
**Deal Deck**. When you're offline a banner says deals are cached.

Food offers show a **picture of the dish** (a pizza on a pizza deal, a burger on a burger deal). They are drawings, not photographs.

## Explore (search)

- Type anything; suggestions appear as you type, recent searches are kept (and can be cleared). With an empty box you see *Trending in Lahore*, **Trending card deals** (the most saved deals that take a bank card's discount) and *All live deals*. Try `karhai`, `pitza`, `sasta khana`,
  `mobile`: typos and Roman-Urdu spellings are understood.
- If no deal matches every word, results matching some of them are shown, with a note saying so.
- **Filters:** category, price range (applies to deals that show a price), verified-only, distance, ending window, and **bank card discounts** (switch it on for deals you get by paying with a bank card, then pick the banks, or tap **My cards**). **Sort** is a menu next to the filters (it includes nearest).
- **Card offers page:** every live bank-card discount in one list. Each row is one card on one offer: the percentage, the bank, the card (for example *Visa Infinite · Debit*), the place, the most it takes off, the smallest bill, whether it applies *only with this card* or *extra on top of the offer*, and the time left. Each row also says which days it applies on (*Every day*, *Weekdays*, *Fri–Sun*...). The top card says *Up to N% off* and counts deals, places and banks. Tap a bank (or several) to narrow the list, pick *Credit* or *Debit*, pick a card network such as *Visa*, pick a card level such as *Platinum*, pick a day (*Any day*, or Monday to Sunday with today marked) to see only what applies that day, and sort by *Biggest discount*, *Ending soon* or *Your cards first*. *Clear filters* shows everything again. Open it from Home's *See all*, from **Me → My bank cards → Browse card offers**, or from an offer's card section (that one shows only that place's own offers). Nothing about the cards you hold leaves your phone.
- Type a bank's name (for example `hbl` or `meezan`) or `card` to find the deals that take that bank's card.
- Products show as "same product, every seller" cards with the number of variants; tap through to **Compare**.
- Works offline against what's saved on the device ("Searching deals saved on this device").

## Ads

Some deals are paid promotions. They appear in their own spots on Home (one after every second section, up to five) and after the 3rd, 8th, 13th and 18th result in search, always marked **Ad**
with "Sponsored by {merchant}". They show the same Radar Score as any deal and never change how other deals are ranked. Tap **⋮ → Why this
ad?** to see why you're seeing it, or **Hide this ad** (it stays hidden on this device). Ads are chosen from your city, your search words and the
category filters only. An ad that fails to load is simply absent.

Explore, Offer detail, Radar (list view), Saved (saved and watching), Alerts, Compare, Me and the Deal Deck also carry **ad strips** (two on most of them). On a build with Google AdMob each strip shows a Google banner, the same size as Home's, under the app's own **Ad** label. Where Google has no ad
for a strip, or the build has no AdMob, a merchant's ad takes its place, drawn as the same card Home uses, with the merchant's name and the same ⋮ menu. Two strips on one screen never show the same merchant ad, and an empty screen (no alerts yet, nothing saved, nothing in range) has none. A strip never advertises the offer you are looking at, and there is none on the codes tab,
your pass, sign-in, or any merchant or admin screen.

Some builds of the app show a **banner from Google** in the ad spots (on every page's strip, and in the leftover spots on Home and in search), with its own **Ad** label above it. It is not a deal and has no
Radar Score. These are asked for as non-personalised ads, and Google's ad software can still collect some device information; **About → Ads from Google** and the privacy policy
explain what. A banner Google can't fill simply isn't drawn. Builds that have it show *Ads from Google* in About; builds without it never show a Google banner.

## Offer detail

The deal's artwork, discount, price, the **Radar Score** with its five parts and a note on each, where it comes from, when it
was last checked and whether it was reviewed by DealRadar. Then terms, how to redeem, where it's valid (with **Directions**) and:

- **Get code**: needs sign-in and a connection; gives a one-time code (shown on the **Pass** screen). **View my code** once you have one.
- **Save** (heart), **Share**, **Remind me before it ends** / **Stop reminder**.
- **Offers copied from a bank's page** (the sample has nine, for Bank AL Habib cards at Jade Café, Chinatown, Bar BQ Tonight, Marco Polo, and on or beside MM Alam Road P.F. Chang's, Café Aylanto and Spice Bazaar; their figures are second-hand, so check them with the bank) say *Unverified*, list the outlets and end date the bank gave, and have an **Open offer** button that takes you to the bank's page. Read it before you go: the bank sets the terms and can change them. There is no code, because those restaurants are not on DealRadar.
- **Bank card discounts**, when the offer has them: a card lists each bank, credit or debit, the percentage, the most it takes off and the smallest bill that qualifies. For an *extra* discount it also shows what you would pay with that card (for example *You pay Rs 86,449*). A *card-only* offer says the discount applies only when you pay with one of the listed cards. The banks you hold a card from are marked **Your card**. Under the card, *All card offers at this place* opens the **Card offers** page for that place. A discount that names a card level shows it, for example *Visa Infinite · Debit*.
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
radius, interests, **My bank cards** (tick the banks you hold a card from, then **Browse card offers**; their offers are marked *Your card*; only the bank names are kept, on this device, never a card number; if you filter Explore by bank, the banks you pick are sent with that search like the other filters), notification switches (price drops, new deals nearby, ending soon, quiet hours 22:00–08:00, daily digest), theme
(System / Light / Dark), language (English / اردو, with right-to-left layout), *How DealRadar works*, **Delete my data**, and the demo
tools and merchant/admin entries.

**Privacy policy** (when DealRadar is connected to its real service) opens the policy in your browser. **Delete my data** deletes your account. Signed in, it first asks DealRadar's server to erase your unused codes and the reports you filed, to unlink codes you already used at a shop (the shop keeps its own record, without your name), and to remove your sign-in; then it clears your saved deals, watchlist, alerts and settings from the phone. If the phone can't reach DealRadar, **nothing is deleted** and you're told to try again. Signed out, it only clears the phone. You can also delete your account **without the app**, on the web page `/delete-account` of DealRadar's website: press **Continue with Google**, then tick the box and press Delete. (An Apple account is deleted in the app.) That page does not clear what the app saved on your phone. If you are a merchant's only sign-in, your business stays on DealRadar but is suspended until the team gives it a new owner. It can't be undone.

## Merchant tools (demo)

**Me → Run a business?** (use *Try the demo merchant*: a one-tap button on the merchant screens).

- **Dashboard:** views / saves / redeemed over the last days (tap a number to switch the chart), and your offers grouped as *Needs your
  attention*, *Live*, *In review*, *Drafts*, *Paused*, *Ended*, with Edit / Submit / Pause / Resume. A reviewer's note is shown on offers that
  need changes.
- **New offer / Edit:** title, category, discount type, prices, **bank card discounts** (up to four: bank, credit or debit, card network and level, the days it is valid on, percent, an optional most-off and minimum bill, and *Only with these cards*), start and duration, branches, conditions, redemption steps, artwork (colour plus a picture: for a food or café offer pick a pizza, burger, fries, coffee, dish, karahi, naan, ice cream, cake or wrap; leave the default and the server picks one when the title names the dish), with a
  **live preview** and the honest-discount rules checked as you type ([Product rules §2](PRODUCT_RULES.md)). *Save draft* accepts an
  incomplete offer; *Submit for review* needs everything valid.
- **Advertising (Boost):** the dashboard shows your **ad balance** (*Add funds*) and your boosts with spend, views, taps and tap rate; *Pause*,
  *Resume* or *Stop* (stopping returns the unspent amount to your balance). On a *Live* offer tap **Boost this offer**: choose *Per 1,000 views*
  or *Per tap*, a price, a total budget, how many days and a daily limit; the form shows what the budget could buy (an estimate) and any
  problem in plain words. If your balance is short it offers *Add {amount}* straight to **Ad balance**. **No real money moves in the demo.**
  See [MONETIZATION.md](MONETIZATION.md).
- **Redeem code:** type the customer's code (formatting is automatic); success shows what they saved. Used, expired, unknown or
  other-merchant codes give a clear error.

## Admin screens (need Firebase)

**The demo build has no admin account**, so none of these screens can be opened in it. They appear in **Me → DealRadar team** only when you are signed in as an admin of your Firebase
project: with **no server** (see [NO_SERVER.md](NO_SERVER.md)) your Google email has a `users/{email}` document with `role` set to `admin`, and with a server it is in the server's `ADMIN_EMAILS` list or has that document too ([BACKEND.md](BACKEND.md)). To try them, run the server against the
Firebase emulators with your own email in `ADMIN_EMAILS` ([DEVELOPMENT.md](DEVELOPMENT.md)) and point the app at it. On a real Firestore, run the `set-admin` command to make your email an admin ([BACKEND.md](BACKEND.md), "Making yourself an admin").

**Admin review queue:** pick a submitted offer, read its details, then **Approve and publish**, **Request changes** or **Reject**. The last two need a note of at least 10 characters,
which the merchant sees.

**Ad revenue** shows what the ads have earned, cash collected, and money *held for merchants* (not revenue yet), views, taps, tap rate, revenue per 1,000 views, a 14-day chart and a
per-merchant table. On a server that runs the demo traffic endpoint, **Simulate some traffic** adds made-up views and taps through the real counting rules so the numbers move.

## Adding merchants and products (admin)

**Me → DealRadar team → Merchants** lists every merchant with its branches, offers and owner's number (only admins see that number). **Add a merchant** asks for:

- the shop's **name**, **category** and an optional tagline and public contact number;
- the **owner's Google or Apple email**, which is the account they will sign in with. Once saved, that email signs in as this merchant. One email can own one merchant;
- the first **branch**: name, area, address, opening hours and exact location (type latitude and longitude, or press *Start from the Lahore city centre*). The location must be within 60 km of Lahore.

Every problem is listed in plain words at once; nothing is saved until the form is valid, and a name that already exists is refused. After saving, the screen tells you who signs in and what happens next: the owner opens the app and chooses **Continue with Google** or **Continue with Apple** with that email (if they were already signed in they need to sign out and in again). The owner can then create offers, and you approve each one in the *Admin review queue*.

**Me → DealRadar team → Products → Add a product** takes a name, brand and category, then **variants** (for example "256 GB, Black", up to 8). Each variant has spec lines (one `Name: value` per line, up to 8) and **seller prices** (up to 10): the seller, its kind (online store, local shop or marketplace), the price in rupees, optional delivery and fees, the condition (new, refurbished or used), the warranty and a link. The product then shows up in Compare, and its first price-history point is recorded.

### Posting an offer for a merchant (admin)

Open a merchant (**Merchants →** the merchant) and look at **Offers**. **Post an offer** opens the same form a merchant uses, with a note that you are posting for this merchant, and its branches to pick from (read from the database, so a merchant added a moment ago works). **Publish now** saves it and makes it **live for everyone at once**, with no second review. If anything is wrong, nothing is saved and the problems are listed. Each offer shows its state and has **Edit**, and **Pause** or **Resume**. A suspended merchant cannot be advertised. Every post, pause and resume goes in the activity log.

### Putting the sample data into an empty Firebase (admin, no-server mode only)

When the database is empty, **Merchants** shows **Your Firebase database is empty** with a button **Put the sample data into Firebase**. It writes the built-in sample catalogue (650 documents) and refuses if the database already holds a catalogue. If your database already has data, scroll down to **Add what's new in the sample data** and tap **Add what's new**: it adds only the sample merchants, products and offers that are missing, such as the MM Alam Road restaurants, and never changes or deletes anything that is already there. To bring every sample document up to date (newer card levels and days on offers you loaded earlier), tap **Refresh all sample data** and confirm: it rewrites the sample documents, **including any edits you made to them**, and leaves documents you created yourself alone. Details and the free-plan read limits: [NO_SERVER.md](NO_SERVER.md).

### The activity log

**Me → DealRadar team → Activity log** lists what the team has changed, newest first: merchants, branches, products, review decisions and recorded payments, each with who did it and when (**Show older** loads more). Reads and refused changes aren't listed. A team member who later deletes their account shows as *Former team member*; something DealRadar did by itself, such as suspending a merchant whose owner deleted their account, shows as *DealRadar (automatic)*. It keeps the newest 5,000 entries.

### Changing a merchant

Tap a merchant in the list to open its page.

- **The business:** change the name, category, tagline, contact number or the *Verified* badge, then **Save changes**. Leave *New sign-in email* empty to keep the owner's email. A new email replaces the old one straight away: the old email becomes an ordinary shopper account. An email that already owns another merchant, or is reserved (your own admin emails), is refused.
- **Suspend merchant:** takes all of the merchant's offers off the shop window and stops it from publishing new ones or un-pausing old ones. Its boosts end and the unspent budget returns to its ad balance. Nothing is deleted. **Reinstate merchant** puts back the offers that were live, except any the merchant had paused; boosts that ended stay ended. While suspended you can't approve its offers.
- **Branches:** **Add a branch**, **Edit** or **Remove** one. A merchant always keeps at least one branch, and a branch that is the only place a live or pending offer can be used can't be removed until that offer is dealt with. Offers valid at several branches just lose the removed one.
- **Delete this merchant:** asks you twice, then removes the merchant with its branches, offers and sign-in email. It is refused (with a message) if a customer has ever claimed a code from it or it has ad balance or boosts: suspend it instead.

### Changing a product, and updating prices

Tap a product to open its editor. You can rename it, change its category, edit, add or remove variants, and edit, add or remove seller prices. **A later price update is just this:** change the number and **Save changes**.

- Each price shows when it was last **Checked**; the label turns to a warning colour after 7 days.
- A price you didn't change keeps its old checked time, so the app never claims you re-checked something you didn't. A price you change is marked checked now. If you did go through all of them, tick **I have just checked these prices** and everything is marked checked now.
- The price history gains a point only when a variant's lowest in-stock new price changed.
- Removing a variant removes its prices and its price history.
- **Delete this product** asks you twice. It removes the product, its prices and its price history; offers that mention it stay, without the link.

Every form lists all its problems at once and saves nothing until it is valid. In live mode each change is saved to Firestore before the app is told it worked, so if the save fails nothing has changed and you can just try again. Prices are only as fresh as the last person who updated them: there is no automatic price feed and no bulk import.

## Developer tools (demo)

**Me → Developer tools** drives the mock server so every state can be shown on demand:

| Tool | Effect |
|---|---|
| Go offline | every request fails; the app falls back to its cache and says so |
| Move the server clock (+3 h, +12 h, +24 h, +72 h) | offers really expire, reminders and alerts fire, caches go stale |
| Tick the market | prices move and a flash deal may appear; watchlist alerts follow |
| Replay onboarding | shows onboarding again |
| Wipe local data | clears everything stored on the device |

## When the app is connected to the real backend

A build given a backend address (see [BACKEND.md](BACKEND.md)) behaves differently from the demo. None of this has been run on a device.

- **Sign-in is a real Google or Apple account** (Firebase checks it, and there is no phone number or code). There are no demo merchant or admin buttons, no demo banner and no developer tools.
- **Continue with Google / Continue with Apple.** This is the whole sign-in screen: Android offers Google, iOS offers Apple, with no phone number and no code to type. Closing the sheet changes nothing. Your email is then shown (partly hidden) in **Me**. **A Google account and an Apple account are different accounts**: your codes and saved items do not carry over from one to the other. The demo build shows the same buttons, but they open one sample account and say so; a desktop build with a real backend says signing in is not available there.
- **Your role comes from the server.** The email of your Google or Apple account is a merchant only if the team has linked it to a merchant (by entering it as the owner's email when adding the merchant in the app, or in the database), and an admin only if it is on the admin list. If your role changes, sign out and in again. An account is one role at a time: an admin cannot use the merchant screens, and a merchant cannot use the team's, so someone who is both needs two accounts. A merchant sees only its own business. The full table of who may do what is in [PRODUCT_RULES.md](PRODUCT_RULES.md) §18.
- **Merchants cannot top up their own ad balance.** The ad-balance screen explains how to pay (bank transfer, Raast, JazzCash or Easypaisa) and to send the payment reference to DealRadar support. Once the money arrives, an admin adds it.
- **Admins** get a *DealRadar team* card in **Me**: *Admin review queue*, *Merchants*, *Products* and *Ad revenue*, where **Record a payment** (merchant id, amount, bank reference) credits a merchant. Typing the same reference again adds nothing.
- Reporting an offer needs you to be signed in, and one account counts once per offer.
- If the server cannot save a change it says so and nothing has changed; try again.
- Desktop builds stay in demo mode: Firebase sign-in (Google, Apple) needs a phone or a browser sign-in that the desktop app does not have.

## Five-minute demo script

1. **Onboarding:** Lahore → pick a few interests → *Not now, use the city centre* (or allow location).
2. **Home → Explore:** search `pitza` (typo fixed) and `sasta khana` (Roman Urdu).
3. **Open a deal:** tap the Radar Score to see its five parts; *Get code* → tap **Continue with Google** (or Apple): in the demo this opens a sample account.
4. **Pass:** see the QR code. Then **Me → Run a business? → Try the demo merchant → Redeem code**, type the code: success. Back in the Wallet the
   code now reads *Redeemed*.
5. **Compare:** open a product, set a price alert just under today's price. **Me → Developer tools → Tick the market** until it fires; check **Alerts**.
6. **Go offline** in the dev tools: Home and Search keep working from cache and say so. **Move the server clock +24 h** and watch short offers end.
7. **Admin:** create an offer as the merchant (see the live preview and validation), submit it (it then waits for review: the demo has no admin to approve it, so to see it appear on Home use a backend with an admin, see *Admin screens*).
8. **Ads:** on Home find an *Ad* card, open **⋮ → Why this ad?** and hide it. As the demo merchant tap **Boost this offer** on a live offer, start it
   (add funds if asked). The revenue screen is for admins only, so it needs a backend with an admin.
9. **Me → Language → اردو** to see right-to-left layout.
10. **Catalogue** (needs a backend with an admin): as an admin open **Me → DealRadar team → Merchants → Add a merchant**, fill the form (try leaving fields empty first), save, then sign out and sign in with Google using the owner's email: you land in that merchant's dashboard, where you can create an offer. Add a product under **Products** and find it in Compare.
