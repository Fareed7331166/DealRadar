# Run DealRadar with Firebase only (no server)

This is the main guide. You need **no server, no localhost, no key file and no paid plan**. The app on each phone talks to your own **Firestore** database directly. You add data as an admin inside the app, it is saved in Firebase, and every other phone shows it.

```
Admin's phone ──writes──►  Firestore (your Firebase project)  ◄──reads── every other phone
```

At the end of this guide you will have two devices side by side: you post an offer on one, and it appears on the other.

> **Honest warning.** Everything below was tested against the **Firebase emulators** on a Linux machine, and the app's logic has 16 emulator tests (against the real security rules) and about 45 other tests behind it. It has **not** been run against your real Firebase project, on a real Android phone or on an iPhone. The Android and iOS code was written without being compiled. The screens have never been drawn by me. If a step fails, copy the exact message and send it to me.

---

## What you need

- Android Studio, with an emulator that has the **Google Play** icon (Google sign-in needs Google Play services) or a real Android phone.
- Your Firebase project. The repo's `androidApp/google-services.json` says it is `dealradar-891f6`; open it and check that this is the project you see in the Firebase console.
- A Google account that will be the admin. Use the same Gmail everywhere below, and write it in **lower case**.
- The latest `main` of the repo: `git pull`.

Everything in the Firebase console stays on the free **Spark** plan. Nothing in this guide asks you to upgrade.

---

## 1. Create the Firestore database (once)

1. Firebase console → **Build → Firestore Database → Create database**.
2. Pick a location near you and finish. Production mode is fine, because step 2 replaces the rules.

If you skip this, the app shows *"This Firebase project has no Firestore database yet"*.

## 2. Publish the security rules (once)

These rules are the **only thing protecting your data**, because the apps talk to Firestore directly.

1. In the repo open `firebase/firestore.direct.rules` and copy the whole file.
2. Firebase console → **Firestore Database → Rules** → select everything → paste → **Publish**.

What the rules allow:

| Who | Can do |
|---|---|
| Anyone, even without an account | **Read** the catalogue: merchants, branches, products, offers, prices, price history |
| A signed-in **admin** | **Write** the catalogue and read the admin-only collections |
| Anyone signed in | Read **only their own** `users/<their email>` document |
| Everything else | Nothing. A modified app cannot add other data |

An admin is a person signed in with **Google or Apple**, with a **verified email**, whose `users/<email>` document has `role` = `admin`. Only you can create that document, in the console (step 5).

If the app says *"Firebase refused to let the app read the catalogue"*, the rules are not published yet.

## 3. Turn on Google sign-in (once)

The app has no phone box. Android shows **Continue with Google**.

1. Firebase console → **Authentication → Sign-in method → Google → Enable**, add a support email, **Save**.
2. Get your debug key's fingerprints. In a terminal in the repo run `./gradlew :androidApp:signingReport` (on Windows `.\gradlew.bat :androidApp:signingReport`). Copy the **SHA-1** and **SHA-256** from the `debug` section.
3. **Project settings → Your apps → Android app (`com.dealradar.app`) → Add fingerprint**, once for each value.
4. On the same page **download `google-services.json` again** and replace `androidApp/google-services.json` with it.

Do not skip point 4. The file in the repo has `"oauth_client": []`, which means it was downloaded before Google was enabled. With that file the button says *"Google sign-in isn't set up"*.

## 4. Make your Gmail the admin (once)

1. Firebase console → **Firestore Database → Data → Start collection**.
2. Collection ID: `users`.
3. Document ID: your Gmail address in **lower case**, for example `you@example.com`.
4. Add one field: name `role`, type **string**, value `admin`. Save.

The document ID must match the address character for character. The app asks Firestore for this document when you sign in, each time you open **Me**, and about every five minutes, so a role you add later shows up without signing in again.

The address the app sees is shown, partly hidden, at the top of **Me** (for example `f•••@gmail.com`). If it is not the address you used for the document ID, that is the problem.

## 5. Run the app

1. Open the repo in Android Studio and let Gradle sync.
2. Choose the **androidApp** configuration and an emulator or phone, then **Run**.

You need no Gradle property. With a `google-services.json` in `androidApp/`, the app reads and writes your Firestore. To run on the built-in sample data instead, build with `-Pdealradar.demo=true`.

The first screen will be empty, or show an error, until you put data in (step 7).

## 6. Sign in as admin

**Me → Sign in → Continue with Google**, and pick the Gmail from step 4.

**Me** should now show a **DealRadar team** card (Review queue, Merchants, Products, Ad revenue, Activity log). If it does not, see the table at the end.

## 7. Put data in

Open **Me → DealRadar team → Merchants**. You have two ways, and you can use both.

**A. The sample data (fastest).** While the database is empty, the list shows **"Your Firebase database is empty"**. Tap **Put the sample data into Firebase**. This writes the built-in sample catalogue: 28 merchants, 19 branches, 60 products, 110 offers, 311 seller prices and 122 price-history points, 650 documents in all. It refuses to run if the database already has a catalogue, so it can never overwrite your own data.

**A2. Your database already has data: add what's new.** The button above works only on an empty database. If you filled it earlier, open **Me → DealRadar team → Merchants** and scroll to **Add what's new in the sample data**, then tap **Add what's new**. It reads Firestore as it is right now, then writes only the sample merchants, products and offers that are missing. It never changes or deletes a document that is already there, so your own edits are safe, and a second tap says **Nothing new**. Use it to get the MM Alam Road restaurants into a database filled before they were added: P.F. Chang's (Signature 30%, Platinum credit 20%), Café Aylanto (Platinum debit 35%, Signature 50%) and Spice Bazaar (Platinum debit 15%), alongside Jade Café, Chinatown, Bar BQ Tonight and Marco Polo. It uses your own admin sign-in, so it needs no key file. It re-reads the sample's collections once (about 630 reads of the 50,000 a day the free plan gives).

**A3. Bring every sample document up to date: refresh.** "Add what's new" only adds what is missing, so documents you loaded earlier keep their old content (for example, no card levels or days on the older sample offers). Under **Add what's new** on the same screen, tap **Refresh all sample data** and then **Refresh** on the warning. It rewrites every sample merchant, product, price and offer that differs from the current sample and brings back any you deleted. **Edits you made to those sample documents are lost.** Anything you created yourself, under an id the sample does not use, is not touched. It writes up to about 650 documents, which counts against the free plan's 20,000 writes a day. It uses your own admin sign-in, so it needs no key file.

**These are not every MM Alam Road restaurant.** Only restaurants whose Bank AL Habib offers could be sourced are included, and the figures are second-hand: they were taken from web-search results that quote the bank's pages, because the bank's site could not be opened here. Each offer is marked *Unverified*, shows the outlet the bank names and ends on the date the bank prints (28 Feb 2027 to 30 Jun 2027), and opens the bank's page. The bank's “Signature” pages do not say whether that is a credit or a debit card, so those offers accept any kind and say so. Check the bank's page before you rely on one, and add the other restaurants yourself with **Add a merchant** and **Post an offer**. The sample restaurants have no branches, so they appear in the lists and in search but not on Radar.

**B. Your own data.**
- **Merchants → Add a merchant** → fill in the form → save. Open the merchant to add branches.
- **Post an offer:** open the merchant → **Offers → Post an offer** → fill in the form → **Publish now**. An offer an admin posts is **live at once** with no second review.
- **Products → Add a product** with its variants and seller prices.

Everything you save is written to Firestore. Open the console's **Firestore Database → Data** and you will see the `merchants`, `offers`, `products` and other collections. Each document holds one item as JSON text in a field named `json`.

## 8. See it on a second device

1. Run the app on a **second** emulator or phone. Nobody needs to sign in there. A normal shopper only browses.
2. On the admin device, post an offer (step 7B). Pick a distinctive title, for example `Test offer 123`.
3. On the second device, wait about a minute, or tap the **refresh** icon at the top of **Home**. Search for the title, or look in the feed. The offer is there.

What happens behind this:
- Each phone asks Firestore at most every **30 seconds**: "has anything changed?" That is one small read of a document named `meta/catalog`.
- The app also syncs by itself about **every minute** while it is open.
- If the marker moved, the phone reads the whole catalogue again and shows it.

Pause the offer on the admin device (**Merchants → the merchant → the offer's Pause button**) and it disappears from the second device the same way.

## 9. Check that the data really comes from Firebase

Do at least one.

1. **Me → About.** If it has an **About this build** row saying *"This is a demonstration build…"*, the app is still on the built-in data: it has no `google-services.json`, or it was built with `-Pdealradar.demo=true`. Connected to Firebase, that row is absent.
2. **The console.** Add a merchant in the app, then find it in **Firestore Database → Data → merchants**.
3. **The strongest proof.** In the app change a product's price (**Products → the product → change a seller's price → Save**). In the console open that product in `products`: its `json` field now holds the new price. Nothing built into the app could do that.
4. **Offline.** Switch on airplane mode and restart the app. It still shows the last catalogue it read.

---

## What is shared between phones, and what is not

| Shared through Firestore | Stays on each phone only |
|---|---|
| Merchants, branches, products, offers | Saved deals, watchlist, alerts, your cards, settings |
| Seller prices and price history | Redemption codes ("claim this offer") |
| Who owns which merchant, and the admin activity log (admins only) | Reports of wrong offers |
| | Ad billing, wallet and campaigns |

**Why the right-hand column is not shared:** these need a server that can be trusted, because a phone could cheat. Without one, they work only in that phone's memory.

**Merchants cannot publish by themselves in this mode.** A merchant account can open its own screens, but what it saves is kept only in that phone's memory and is **not** written to Firestore. The admin posts offers for merchants. The merchant ad-boost feature (wallet, campaigns) does not work here either.

## Free-plan limits (read this before you invite many people)

The free plan allows **50,000 reads and 20,000 writes a day** and 1 GiB stored, per the [Firestore quotas page](https://firebase.google.com/docs/firestore/quotas).

- **A restart costs 1 read** while nothing has changed, because each phone keeps a copy of the catalogue and only asks for the marker.
- **A first install, or a restart after a change, costs 650 reads** with the sample catalogue.
- **Every change an admin makes makes every phone that is open read all of it again, once.** With 5 phones and 10 admin changes a day that is about 30,000 reads. With 50 phones it is over the free limit.
- **The app keeps working after the limit is hit:** reads then fail, and a phone shows the copy it already has.

So this setup suits **testing and a small group**. For a public launch, tell me and I will build a sync that reads **only the documents that changed**. I have not built that yet.

## What this mode cannot do

- **No trusted server.** The rules inside the app can be bypassed by anyone who modifies it. Only the Firestore rules from step 2 hold, and they protect the catalogue, not the phone-only features in the table above.
- **Edits made in the Firebase console** do not move the marker, so phones do not notice them until they restart or an admin changes something in the app. To edit by hand, change the console document and then post or pause something in the app.
- **Deleting an account** removes the data on that phone only. It does not delete the person's Firebase sign-in.
- **No hosted privacy-policy page.** The page comes from the server code in `:server`, so the **Privacy policy** row in **Me** is hidden. Google Play will need a public URL for it before you publish. Hosting a static page on Firebase Hosting is possible and free, and I have not set it up.
- **Apple devices:** the iOS code for Sign in with Apple and for direct mode was written without a Mac and has never been compiled.

---

## If something does not work

| What you see | Usual cause |
|---|---|
| "This Firebase project has no Firestore database yet" | Step 1 not done |
| "Firebase refused to let the app read the catalogue" | The rules in step 2 are not published, or the API key is restricted (see below) |
| "Couldn't reach Firebase" | No internet, or a blocked network |
| The app is empty | The database is empty: step 7A. Also tap the refresh icon on Home |
| **Me → About** shows "About this build" (a demonstration build) | No `google-services.json` in `androidApp/`, or `-Pdealradar.demo=true` is set. Sync Gradle, clean the build and run again |
| "Google sign-in isn't set up" | You are using the old `google-services.json`: repeat step 3, point 4 |
| An error after choosing a Google account | A SHA-1 or SHA-256 is missing in the console, or the app was built with a different keystore. Use an emulator image with Google Play |
| **Me** says "Signed in · consumer" and **DealRadar team** is missing | Open **Me** again: it rechecks your role every time. If a red message appears, read it: "Firebase would not let the app read your account's role" means the rules in step 2 are not published. Otherwise the email is not the document ID in `users` (it must be your Google address in lower case), or the field is not a **string** called exactly `role` with the value `admin`. As a last step, sign out and in again |
| "Only an admin can change the catalogue" | Same cause as the line above, or the rules are not published |
| 403 even though the rules are published | The Firebase **API key is restricted**. Google Cloud console → **APIs & Services → Credentials**: either remove the restriction, or make sure **Cloud Firestore API** is allowed and, for an Android-restricted key, that your package name and SHA-1 are listed. The app sends them with each request |
| The second device does not show new data | Wait a minute, then tap the refresh icon on Home. Check that the admin's save succeeded (the console shows the new document) |
| "The database already has a catalogue" | **Put the sample data** works only on an empty database. Delete the collections in the console to start again |

**To start again from nothing:** in the console delete every collection except `users`, then use step 7A again.

---

## When you go public

- Replace the free-plan reads problem (above) before many people install.
- Add the Sign in with Apple capability for iOS, and the Android release signing key's SHA fingerprints in Firebase.
- Publish a privacy-policy page and fill in Google Play's data-safety form. [PRODUCT_RULES.md](PRODUCT_RULES.md) and [BACKEND.md](BACKEND.md) have the details.
- If you later want merchants to publish for themselves, ad billing or a wallet, you need a server. [BACKEND.md](BACKEND.md) and [RUN_BACKEND.md](RUN_BACKEND.md) describe that path. It is the advanced option, and this guide does not need it.
