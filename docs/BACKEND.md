# The real backend: Firebase Hosting, Cloud Run, Firestore and phone sign-in

The app can run in two modes:

| | Demo mode (default) | Real backend |
|---|---|---|
| API | built-in mock server, inside the app | `server/` (Kotlin, Ktor) on Cloud Run, fronted by Firebase Hosting |
| Database | the app's own SQLite cache only | Firestore (the server's copy of the truth) |
| Sign-in | fixed code `123456`, no SMS | Firebase Authentication: a real SMS code to the person's phone |
| Money | top-ups "succeed" instantly | no self-serve top-up; an admin records payments that really arrived |
| Platforms | Android, iOS, desktop | Android and iOS (desktop stays demo-only: Firebase's phone check needs a phone) |

The server is not a second implementation. It runs the **same rules** as the demo (`BackendEngine` in `:core`: offer
visibility, review, ownership, single-use codes, ad billing) behind real HTTP. The `/v1` URL table is written once
(`ApiRouter`) and used by both, so they cannot drift apart.

## How it fits together

```
 phone app ── Firebase Auth SDK ──► Firebase Authentication   (sends the SMS, checks the code, issues an ID token)
     │
     │  HTTPS  https://<project>.web.app/v1/...   Authorization: Bearer <Firebase ID token>
     ▼
 Firebase Hosting ──rewrite /v1/**──► Cloud Run: dealradar-api (server/)
                                          │  verifies the token with the Firebase Admin SDK
                                          │  looks up the role in Firestore users/{phone}
                                          │  runs the rules in memory, writes changes to Firestore
                                          ▼
                                      Firestore  (merchants, offers, redemptions, campaigns, ledger, users, ...)
```

**Sign-in flow.** The app asks Firebase to text a code (`PhoneAuth.sendCode`), the person types it
(`PhoneAuth.confirmCode`), Firebase signs them in on the device, and the app then calls `POST /v1/auth/session`. The
server checks the Firebase ID token, looks up what that phone number is allowed to do, and answers with the role
(`consumer`, `merchant` or `admin`). Every later request carries a fresh ID token (the Firebase SDK refreshes it; the
server checks it every time). The server never sends or checks SMS codes itself: Firebase does, and it proves the
app is genuine (Play Integrity on Android; silent push or reCAPTCHA on iOS) before it sends anything.

**Roles.** Sign-in proves a phone number. What it may do comes from the server only:

- **admin**: any number listed in the `ADMIN_PHONES` environment variable (comma separated, `+923001234567` form), or a
  Firestore document `users/+923001234567` with `{ role: "admin" }`.
- **merchant**: a document `users/+923001234567` with `{ role: "merchant", merchantId: "m_karahi" }`, where
  `merchants/m_karahi` exists. A `merchantId` that names no merchant grants nothing.
- **merchant, added in the app**: the owner number an admin enters in **Me → DealRadar team → Merchants → Add a merchant** is stored in the
  `merchantOwners` collection and signs in as that merchant at once, with no `users` document. An admin number always stays an admin,
  so the app refuses to use one as an owner number.
- everyone else who signs in is a **consumer**. Anonymous visitors can browse.

**The quickest way to make your own number an admin** is the `set-admin` command, which writes that `users` document for you from your own computer (see "Making yourself an admin" below).

The number must be written exactly as Firebase reports it (`+923001234567`, no spaces): `ADMIN_PHONES` and the `users` document names are compared as written (the `set-admin` command does that conversion for you). The order the rules apply in, what each role may call, and how to add or remove an admin or merchant are in [PRODUCT_RULES.md §18](PRODUCT_RULES.md).

Firestore rules deny every direct read and write from apps, so nobody can promote themselves. Role changes take effect
within about a minute, and the app shows the new role after the person signs out and in again.

## What you need to provide

I could not create any of these for you: they live in your Google account.

1. A **Firebase project** on the **Blaze** (pay as you go) plan. Cloud Run, Cloud Build and Firebase phone sign-in all need it. SMS
   codes are billed per message and Firebase limits how many can be sent; check the current numbers on
   [Firebase's limits page](https://firebase.google.com/docs/auth/limits) and [pricing page](https://firebase.google.com/pricing).
2. `google-services.json` (Android) and `GoogleService-Info.plist` (iOS) from that project.
3. For iOS: an Apple developer account (APNs key, signing). For Android: your app's SHA-1 and SHA-256 fingerprints.
4. The phone numbers of the people who should be admins.
5. For the privacy policy and the web delete page (step 6): the **name** of the person or business that runs DealRadar, a **contact email**, and
   the **API key of a Firebase web app**. Nobody but you can say who runs the service, so the policy shows a red "not set" marker until you do.
6. Optional, for sign-in codes through WhatsApp (step 7): a Meta WhatsApp Business account with a phone number, an approved *authentication* message template and a permanent access token. Meta bills per message.

## What it costs, and the free plan

Firestore, the database, **is free at small scale** on Firebase's no-card **Spark** plan. Most of the rest of this guide is not: it needs a billing account (the **Blaze**,
pay-as-you-go plan). Check the live pages before you decide ([Firestore quotas](https://docs.cloud.google.com/firestore/quotas), [Firebase pricing plans](https://firebase.google.com/docs/projects/billing/firebase-pricing-plans),
[Authentication limits](https://firebase.google.com/docs/auth/limits)); prices and quotas change.

| Piece | On the free plan (Spark) | Notes |
|---|---|---|
| **Firestore** (the database) | **Yes.** No-cost quota per day: 1 GiB stored, 50,000 document reads, 20,000 writes, 20,000 deletes, for one database per project. | The server reads **every document each time it starts**, so each restart costs as many reads as there are documents (the sample catalogue is 342). Writing the sample catalogue once is 342 writes. |
| **Phone sign-in with real SMS** | **No.** Google's limits page says verification SMS is on the Blaze plan only. | **Fictional test numbers** (Authentication → Sign-in method → Phone → *Phone numbers for testing*) send no SMS, and Firebase suggests them for testing. I could not check in a console whether they are offered on Spark. |
| **Cloud Run** (the server) and Cloud Build | **No: it needs a billing account.** Its own free tier is generous at low traffic. | I did not find Google's page stating this in my search; confirm it on the Cloud Run and Firebase pricing pages. |
| **Hosting** | Has a free quota; the rewrite to Cloud Run in `firebase.json` is a Cloud Run feature. | |
| **WhatsApp sign-in codes** (optional, step 7) | **No.** Meta's WhatsApp Business Platform, not Google, bills per authentication message. | I found no Meta price for Pakistan, only secondary sources saying about US$0.010 to 0.015 a message; `WHATSAPP_DAILY_CAP` bounds the daily cost. |

**What step 2 below costs.** The deploy command in step 2 keeps one instance always running with its CPU always on and 1 GiB of memory (`--min-instances 1 --no-cpu-throttling --memory 1Gi`).
That is outside Cloud Run's free tier and **costs money every month**, however few people use the app. A cheaper (untested) variant for a first launch is `--min-instances 0 --memory 512Mi`
without `--no-cpu-throttling`, still with `--max-instances 1`. The cost: the first request after a quiet spell is slow (the server restarts and reads every document), and ad views and
taps are held in memory for up to 2 seconds before they are written, so while the CPU is throttled between requests they wait for the next request or for the shutdown flush. Set a budget
alert in Google Cloud (Billing → Budgets & alerts) either way.

**The app cannot read Firestore by itself.** Firestore's rules deny every direct read and write (`firebase/firestore.rules`), on purpose: money, codes and ad billing are decided by the
server. So "use Firestore for free" still means the server runs somewhere. You can fill Firestore on the free plan (next section) and run the server on your own computer against it
(`FIREBASE_PROJECT_ID` and `GOOGLE_APPLICATION_CREDENTIALS` set, and no `*_EMULATOR_HOST` variables), but pointing a phone at your computer is not set up: Android blocks plain `http://`
addresses by default and the app has no debug exception for it. I have not built or tried that.

## Setup, step by step

### 1. Firebase console

1. Create the project; upgrade to **Blaze**.
2. **Build → Authentication → Sign-in method → Phone → Enable.** Optionally add **phone numbers for testing** (a fake
   number with a fixed code, no SMS sent): useful for store review and for your own testing.
3. **Build → Firestore Database → Create database** in **production mode**. The location **cannot be changed later**. For
   Lahore, `asia-south1` (Mumbai) is the nearest I know of; check it is available to you.
4. **Project settings → Your apps**: add an Android app (`com.dealradar.app`) with your SHA-1 and SHA-256, and an iOS app
   (`com.dealradar.app`). Download `google-services.json` into `androidApp/` and `GoogleService-Info.plist` into
   `iosApp/iosApp/` (add it to the Xcode target). Neither file is a secret, but keep them out of public repos if you prefer.
5. **Project settings → Your apps → Add app → Web.** Register a web app (any nickname) and copy its `apiKey`; the delete page needs it
   (step 6). It is not a secret: it only tells Google which project the page belongs to. (Use this web key, not the Android key: the Android
   key may be restricted to your app and would be refused in a browser.) Then **Authentication → Settings → Authorized domains** and check that
   the domain the pages are served from is listed (`YOUR_PROJECT_ID.web.app` and `.firebaseapp.com` are by default; add a custom domain yourself).
   Also consider **Authentication → Settings → SMS region policy**: allow only Pakistan, so the page can't be used to send codes abroad.
6. Follow Firebase's phone-auth pages for each platform for the parts only the console can do: on Android enable the
   **Play Integrity API** for the project; on iOS upload an **APNs authentication key** (Project settings → Cloud
   Messaging) and add the `REVERSED_CLIENT_ID` from the plist as a URL scheme (`iosApp/project.yml`).

### 2. Deploy the server (Cloud Run)

You need the [`gcloud` CLI](https://cloud.google.com/sdk/docs/install) signed in as someone who owns the project.

```bash
gcloud config set project YOUR_PROJECT_ID
gcloud services enable run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com firestore.googleapis.com

gcloud run deploy dealradar-api --source . --region asia-south1 \
  --allow-unauthenticated \
  --min-instances 1 --max-instances 1 --no-cpu-throttling --memory 1Gi \
  --set-env-vars "^@^FIREBASE_PROJECT_ID=YOUR_PROJECT_ID@ADMIN_PHONES=+923001234567@OPERATOR_NAME=Your Name or Business@CONTACT_EMAIL=privacy@example.com@FIREBASE_WEB_API_KEY=YOUR_WEB_API_KEY"
```

(The `^@^` makes `@` the separator between variables, so a business name with a comma in it is safe. `OPERATOR_NAME`, `CONTACT_EMAIL` and
`FIREBASE_WEB_API_KEY` are for the privacy policy and the delete page: see step 6. `FIREBASE_AUTH_DOMAIN` is optional and defaults to
`YOUR_PROJECT_ID.firebaseapp.com`.)

Why those flags:

- `--allow-unauthenticated`: the app calls the service directly; the server does its own sign-in checks.
- `--max-instances 1`: the server keeps its working copy in memory and writes changes to Firestore, so **exactly one
  instance must run** (see "Limits" below). `--min-instances 1` keeps it warm and avoids reloading the database on every cold start.
- `--no-cpu-throttling`: the server writes ad-metering changes in the background every couple of seconds, and flushes
  on shutdown. Cloud Run would otherwise pause the CPU between requests.
- It uses the service's default account to reach Firestore. For a tighter setup, create a service account with only
  `roles/datastore.user` and pass `--service-account`.

The build uses the `Dockerfile` in the repo root (Gradle builds `:server:installDist`, then a slim Java 17 image runs it).
I could not run Docker here; I ran the same `installDist` output directly (see "What was verified").

### 3. Deploy Hosting and the Firestore rules

```bash
npm install -g firebase-tools && firebase login
# edit .firebaserc: put your project id in place of "your-firebase-project-id"
firebase deploy --only hosting,firestore
```

`firebase.json` sends `/v1/**`, `/healthz`, `/privacy`, `/delete-account` and `/assets/**` on your site to the `dealradar-api` Cloud Run service in `asia-south1`.
Two things to check on first deploy, because I could not test them:

- **Region.** Hosting only rewrites to Cloud Run services in certain regions. Check
  [the current list](https://firebase.google.com/docs/hosting/full-config) for `asia-south1`; if it is missing, deploy the service
  in a listed region and change `region` in `firebase.json`.
- **The `Authorization` header** must reach the server through the rewrite. Test it (step 5). If it does not, point the
  app straight at the Cloud Run URL instead: use that URL as the backend address below. Nothing else changes.

### 4. Point the apps at it

- **Android:** put `google-services.json` in `androidApp/`, then build with
  `./gradlew :androidApp:installDebug -Pdealradar.backendUrl=https://YOUR_PROJECT_ID.web.app` (or put the property in
  `~/.gradle/gradle.properties`). Without that property the app stays in demo mode.
- **iOS:** set `DealRadarBackendURL` in `iosApp/project.yml`, add `GoogleService-Info.plist` to the target, regenerate
  with XcodeGen. Without the plist and URL the app stays in demo mode.

### 5. Check it works

```bash
curl https://YOUR_PROJECT_ID.web.app/healthz                       # ok
curl "https://YOUR_PROJECT_ID.web.app/v1/feed?city=lahore"          # JSON (empty until you add data)
curl -i https://YOUR_PROJECT_ID.web.app/v1/merchant/wallet          # 401 unauthenticated
```

Then sign in from the app with your admin number (a real SMS arrives; or a Firebase test number). **Me → DealRadar team**
should appear.

### 6. The privacy policy and the web "delete my account" page

Google Play requires a privacy policy, and, for an app with accounts, a **web page where people can ask for their account and data to be
deleted without installing the app**. The server serves both, so there is nothing more to host:

| Address | What it is |
|---|---|
| `https://YOUR_PROJECT_ID.web.app/privacy` | The privacy policy. |
| `https://YOUR_PROJECT_ID.web.app/delete-account` | Delete my account: confirm the number with a one-time code, tick a box, delete. |

How the delete page works: it loads Firebase's own phone sign-in (the same SMS code as the app), shows the number back, and only after the person ticks
*I understand this cannot be undone* calls `DELETE /v1/me` with their sign-in token: the same call, with the same rules, as **Me → Delete my data** in the
app (see "Limits"). It then shows what was removed. If the Firebase scripts can't load, or `FIREBASE_WEB_API_KEY` isn't set, the form is replaced by an
"email us" notice.

**Fill in the settings.** They are environment variables on the Cloud Run service (step 2):

| Variable | What to put | If missing |
|---|---|---|
| `OPERATOR_NAME` | Who runs DealRadar: your name or your business's registered name. | The policy and the page show a red `[operator name not set]`, and the pages tell search engines not to index them. |
| `CONTACT_EMAIL` | An address you read, for privacy questions and for people who can't use the page. | The same, `[contact email not set]`. |
| `FIREBASE_WEB_API_KEY` | The `apiKey` of the Firebase web app (step 1, item 5). | The form is hidden; the page only says to email you. That does not meet Google Play's rule. |
| `FIREBASE_AUTH_DOMAIN` | Only if you use a custom sign-in domain. | `YOUR_PROJECT_ID.firebaseapp.com`. |
| `ADMOB_ENABLED` | `true` **only when the app version you have published contains Google AdMob** ([MONETIZATION.md](MONETIZATION.md) section 8). | `false`: the policy says the app has no third-party advertising software. With `true` it discloses Google's ad software, and the sentences that would be false are removed. The server can't see which build a shopper has, so keep it matching what is published. |

The server logs a warning at start-up for each one that is missing.

**In Google Play Console** (I can't see your console, so check each against what it shows today):

1. **Store listing / App content → Privacy policy:** enter the `/privacy` address.
2. **App content → Data safety:** answer the form from the table in the policy. In short: *phone number* is collected (to create the account and keep
   codes yours; not shared; required to sign in); a *random install ID* and the *city and search words* are sent with ad requests (to choose an ad and
   limit repeats; not stored per person); *location* never leaves the phone, so it is not collected; data is encrypted in transit; people can ask for
   deletion. Where it asks for a way to request deletion, enter the `/delete-account` address.
3. If you later add analytics, crash reporting or App Check, **update the policy first** (below), then the form. The **Google AdMob** case is already handled: set
   `ADMOB_ENABLED=true` when you publish an app version with AdMob, and add what Google's ad software collects to the Data safety form
   ([MONETIZATION.md](MONETIZATION.md) section 8.1, items 5 to 7). Without AdMob, the form answers above stand.

**Changing the policy.** The text is `server/src/main/resources/web/privacy.html`. Edit it, change `LegalPages.POLICY_UPDATED` (the "Last updated" date) in
`server/src/main/kotlin/com/dealradar/server/LegalPages.kt`, and deploy. It says only what the code does today (what is collected, who sees it, what
deleting does); if the product changes, the policy must change with it. **Have a lawyer read it before you rely on it**: I am not one, and I did not
check it against Pakistani law or Google's current policy text. It is in English only.

Pages are cached for about 5 minutes in browsers and 15 minutes at Hosting's CDN, so a change can take that long to show.

### 7. Sign-in codes through WhatsApp (optional)

Out of the box people sign in with a code sent by SMS through Firebase. If you also do this step, the sign-in screen shows **WhatsApp** (preselected) next to **SMS**, and the code arrives as a WhatsApp message.
**SMS stays as the fallback and is one tap away on the code step**: WhatsApp can accept a message and never deliver it, and nothing tells the server, so the app never leaves a person stuck waiting.

**How it works.** The server, not the phone, sends and checks these codes (`WhatsAppRoutes.kt`, `WhatsAppCodes.kt`, `MetaCloud.kt`, `WhatsAppSignIn.kt`):

1. The app calls `POST /v1/auth/whatsapp/send`. The server makes a 6-digit code, keeps only a keyed hash of it in memory (never in Firestore, never in a log), and sends it through Meta's WhatsApp Cloud API as an approved *authentication* message template.
2. The person types the code. `POST /v1/auth/whatsapp/verify` checks it, then finds the Firebase user for that number (or creates one), mints a Firebase **custom token**, and exchanges it through Firebase's own `signInWithCustomToken` endpoint for an ID token and a refresh token, which it returns.
3. From then on the app uses that ID token like any other: the same `POST /v1/auth/session`, the same roles, the same checks on every request. It renews the token through `POST /v1/auth/whatsapp/refresh`, which calls Firebase's secure-token endpoint. No Firebase code runs on the phone for this, so it needs nothing from the Android or iOS projects, and the Firebase web API key never leaves the server.

It is the same Firebase user an SMS sign-in makes (they are keyed by the phone number), so a person can come in either way on different days and keeps one account, one role and one set of codes.

**Account detection.** `verify` tells the app whether this number is new: a number with no Firebase user and no merchant or admin role is a new account (the app says "Welcome! Your account is ready."); anything else is returning ("Welcome back!"). Only the person who just proved they hold the number is told. An **SMS** sign-in does not report it, so the app just says "Signed in".

**What you need from Meta.** None of this can be created for you, and I could not open Meta's pages from here, so check each point against Meta's current documentation:

1. A Meta developer account and a Meta business account, with the **WhatsApp Business Platform** added.
2. A WhatsApp Business account and a phone number registered on the Business Platform (a number already in use in the ordinary WhatsApp app generally has to be removed from it first). Its **phone number ID** is `WHATSAPP_PHONE_NUMBER_ID`.
3. A message template in the **Authentication** category, approved by Meta. It has one variable (the code) and a copy-code button. Its name is `WHATSAPP_TEMPLATE_NAME` and its language `WHATSAPP_TEMPLATE_LANG` (default `en_US`; the language must match one you got approved).
4. A **permanent access token** (from a system user with the `whatsapp_business_messaging` permission). That is `WHATSAPP_ACCESS_TOKEN`, and it is a secret: put it in Secret Manager, never in the repository or in `--set-env-vars`.

**Settings.**

| Variable | Meaning |
|---|---|
| `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_TEMPLATE_NAME` | All three are needed. With none of them set the feature is off and nothing changes; with only some set the server starts, logs which are missing, and keeps it off. |
| `WHATSAPP_TEMPLATE_LANG` | Default `en_US`. |
| `WHATSAPP_GRAPH_VERSION` | Default `v23.0`. Meta retires old versions, so check it when you deploy. |
| `WHATSAPP_DAILY_CAP` | Default 3000 codes a day for the whole server (see "Cost and abuse" below). |
| `WHATSAPP_DEV_LOG_CODES` | `true` logs the code instead of sending it. **Honoured only when the Firebase emulators are in use and Meta is not configured**, so it cannot leak codes in production. |
| `FIREBASE_WEB_API_KEY` | Also required (step 6 sets it): the server needs it to exchange the custom token. Without it the feature stays off. |

**On Cloud Run** (keep the token out of your shell history: the command reads it from the terminal, so paste it and press Ctrl-D):

```bash
gcloud secrets create whatsapp-access-token --data-file=-
gcloud secrets add-iam-policy-binding whatsapp-access-token \
  --member "serviceAccount:SERVICE_ACCOUNT_EMAIL" --role roles/secretmanager.secretAccessor

# Minting the Firebase custom token needs the server to be allowed to sign. A service-account key can; Cloud Run's own account needs this grant on itself:
gcloud services enable iamcredentials.googleapis.com
gcloud iam service-accounts add-iam-policy-binding SERVICE_ACCOUNT_EMAIL \
  --member "serviceAccount:SERVICE_ACCOUNT_EMAIL" --role roles/iam.serviceAccountTokenCreator

gcloud run deploy dealradar-api --source . --region asia-south1 \
  --update-secrets WHATSAPP_ACCESS_TOKEN=whatsapp-access-token:latest \
  --update-env-vars "WHATSAPP_PHONE_NUMBER_ID=YOUR_PHONE_NUMBER_ID,WHATSAPP_TEMPLATE_NAME=YOUR_TEMPLATE_NAME"
```

`SERVICE_ACCOUNT_EMAIL` is the account the service runs as (by default `PROJECT_NUMBER-compute@developer.gserviceaccount.com`; `gcloud run services describe dealradar-api` shows it). **These commands are untested.** If a correct code
returns "We couldn't finish signing you in" and the server log says something like `signBlob` or `iam.serviceAccounts` was denied, the grant above is what is missing.
Check it works: `curl https://YOUR_URL/v1/auth/channels` should say `{"whatsapp":true}`, and the privacy policy then names WhatsApp (Meta) as handling the message. The policy only mentions it when this is really on.

**The limits** (all per server, in memory, so they reset on a restart; `CodeLimits` in `WhatsAppCodes.kt`):

| Rule | Value |
|---|---|
| A code is good for | 5 minutes, once |
| Another code for the same number | not within 60 seconds |
| Codes per number | 5 an hour |
| Wrong tries per code | 5, then the code is dead and a new one must be asked for |
| Wrong guesses per number | 10 an hour in total, across codes, then locked out until the oldest ages out |
| Codes sent by the whole server | `WHATSAPP_DAILY_CAP` a day (default 3000) |

A send that fails, or goes to a number that isn't on WhatsApp, costs the person none of these. A code that was right is used up even if Firebase then fails to finish the sign-in, so they ask for a new one.

**Cost and abuse.** Meta charges per authentication message and **I did not find Meta's own price for Pakistan**; two secondary sources said roughly US$0.010 and US$0.015 per message, so read Meta's WhatsApp pricing page before relying on that. The daily cap is your worst case: cap x price a day
(3000 x US$0.015 is about US$45 if that price is right), so set `WHATSAPP_DAILY_CAP` to what you are willing to spend. There is **no per-IP limit**: the server cannot tell a real client address from a forged one behind Hosting, so someone can still ask for codes for many different numbers until the cap is reached. When it is, new WhatsApp sends are refused with a message that points to SMS, and real people are not locked out. Neither is delivery failure detected: Meta reports it later through webhooks, which this server does not listen to.

**Not covered.** The web "delete my account" page is still SMS only (it uses Firebase's browser script). The app keeps the WhatsApp refresh token in its private database like the rest of its signed-in state; on a rooted device someone with access to that storage could use it until the person signs out (the Firebase SDK stores its own tokens in app-private storage as well, but not in Keystore or Keychain either).

## Making yourself an admin

Nothing makes anyone an admin until you do it. Besides the `ADMIN_PHONES` setting and adding the `users` document by hand in the console, a command does the second one for you, from your own computer, with the same credentials as `seed-demo`:

```bash
export FIREBASE_PROJECT_ID=your-project-id
export GOOGLE_APPLICATION_CREDENTIALS=/full/path/to/service-account-key.json   # kept outside the repository
./gradlew :server:run --args="set-admin 03001234567"       # from the packaged server: dealradar-server set-admin 03001234567
```

Write the number the way you like (`03001234567`, `+92 300 1234567`, `923001234567`): it is turned into `+923001234567` and written as the document `users/+923001234567` with `role` = `admin`. Where quoting arguments is awkward (PowerShell, for one), put the number in the `ADMIN_PHONE` environment variable and run `./gradlew :server:run --args=set-admin`. A running server picks the change up within about a minute and needs no restart; sign in to the app with that number (a real SMS code on a live project). If the app still treats you as an ordinary user, sign out and in again.

Exit codes: `0` the number is now an admin (or already was; running it twice is harmless); `1` Firestore could not be reached; `2` the number is a **merchant** in `users` and nothing was written, because an admin cannot also sign in as that merchant, so it would take its merchant access away (add `--force` if you mean it); `3` no number was given, or it is not a Pakistani mobile number. It never touches any other number and keeps any other fields on the document. To remove admin rights, delete the document in the Firebase console (Firestore Database → `users`) or set `role` to `consumer`. It is the same write you could make by hand, so anyone who can run it already has write access to your Firestore.

## Putting data in

The server starts with whatever Firestore holds. A new project is empty. Four ways in:

- **Put the sample catalogue into your own Firestore, from your computer (no deploy, works on the free plan):**
  60 made-up products across electronics, entertainment, home, fashion, beauty, grocery and fitness, each with 2 or 3 variants, prices from a local shop, an online store and a marketplace, and a 90-day price history;
  17 merchants, 19 branches and 96 offers (88 of them live). Every product has a live offer that links to it, because the price comparison opens only from an offer; the offer's price is what the shop charges. In all, **625 documents**.
  22 of the offers carry **bank-card discounts** (7 of them card-only), inside the offer documents. **Eighteen of them are made up**: the bank names are real because the app's bank list is, but no bank offers those deals. Seed a demo or test project, never one real shoppers use.
  **The other four are real**: Jade Café, Chinatown, Bar BQ Tonight and Marco Polo (Pearl-Continental Lahore), each with the Bank AL Habib Platinum debit card discount the bank lists for it on `www.bankalhabib.com/discounts-platinum/...` (30% up to Rs 3,000, 30% up to Rs 3,000, 15% up to Rs 1,500 and 30% up to Rs 3,000). They were read on 10 December 2026, are marked *Unverified* with the source type `WebPage` (“Copied from a web page”), link to the bank's page and stop being live on the end date the bank prints (28 Feb, 28 Feb, 31 Jan and 31 May 2027). They are a snapshot: the bank can change them, so check its page before you rely on them, and re-read the pages before you seed a later project. The restaurants have no rating, branches, saves or views, because the bank's page gave none; the outlets it names are in the offer's conditions, and the button opens the bank's page instead of giving a code, since these restaurants are not on DealRadar.
  The public feed returns at most 50 offers a page, so the app and any client you write must follow `nextCursor` to see all 88 (until the first of those real offers ends).
  **Already ran `seed-demo` with an older, smaller sample?** The command only writes into an empty database, so it will not add the new products to a database that already holds the catalogue (it prints what it found and exits with code 2). Delete the catalogue collections it lists (`merchants`, `branches`, `products`, `offers`, `sellerPrices`, `priceHistory`, `redemptions`, `campaigns`, `ledger`, `topUpKeys`, `adDays`, `offerReports`, `merchantOwners`, `audit`) in the Firebase console and run it again. Only do that on a project that holds nothing but the sample: it deletes everything in those collections. Then restart the server, which reads Firestore when it starts.
  1. Firebase console → **Firestore Database → Create database** (production mode; the location cannot be changed later).
  2. **Project settings → Service accounts → Generate new private key.** Save the JSON file **outside the repository**: it is a secret that can write to your database (`.gitignore` blocks the usual file names, as a safety net).
  3. In a terminal in the repository:

     ```bash
     export FIREBASE_PROJECT_ID=YOUR_PROJECT_ID
     export GOOGLE_APPLICATION_CREDENTIALS=/path/to/that-key.json
     ./gradlew :server:run --args=seed-demo
     ```

     (From the packaged server it is `dealradar-server seed-demo`.) It prints how many documents went into each collection. Open **Firestore Database** in the console to see them: one document per entity, with the entity as JSON text in a `json` field.
  4. Start the server **without** `SEED_DEMO_DATA`; it serves what is in Firestore.

  It **only writes when the catalogue collections are empty**: if there is anything in them it writes nothing, says so and exits with code 2 (`1` means Firestore could not be reached). It never overwrites or mixes with real data, and it
  never creates campaigns, wallet money, codes or sign-in numbers (sample ads are a separate command, below). If an import is interrupted, delete the collections it lists in the console and run it again. The offers carry dates relative to the day you run it and expire within days, so this is for
  trying the app, **not for a real launch**: for that, use a fresh Firestore database (or clear these collections while the server is stopped).
- **Sample merchant ads on your Firestore (staging only).** A real server starts with **no campaigns**, so every ad spot stays empty until a merchant pays for a boost.
  To see merchants' ads in the app right away, add made-up sample boosts **after** `seed-demo`:

  ```bash
  ./gradlew :server:run --args=seed-demo-ads        # from the packaged server: dealradar-server seed-demo-ads
  ```

  It adds eight sponsored campaigns on the sample merchants' offers (TechNest, Smash House, FitHub, Brew & Co, Playdome Arcade, Slice Society, Kulfa Corner and Gulberg Threads)
  and the wallet entries behind them: 24 documents in `campaigns` and `ledger`, in one atomic batch (all of it or none of it). Then **restart the server**, because it
  loads Firestore only when it starts; Home, search and the small strips fill from the sample campaigns (Home five, search four, strips four, never two from one merchant).
  Exit codes: `0` written; `2` Firestore already holds campaigns or wallet entries (nothing written; it never mixes with real ads or money); `3` it holds none of the sample offers
  (run `seed-demo` first; a campaign is skipped when its offer or merchant isn't in your database, so an older or edited catalogue gets the ones that fit); `1` Firestore could not be reached.
  **The money is made up.** Each merchant gets a pretend Rs 5,000 credit (Rs 40,000 in all). In the admin **Ad revenue** screen it shows as *cash collected*, and the views and taps the sample ads
  get are billed against it and show as *earned revenue*, so the numbers are **not real revenue**. The campaigns run for 14 days (or until the offer ends). To remove them before a real merchant pays, stop
  the server, delete the collections `campaigns`, `ledger`, `topUpKeys` and `adDays` in the Firebase console, and start it again.
- **Try it with sample data on deploy:** deploy once with `SEED_DEMO_DATA=true`. If, and only if, the database is empty, the server
  imports the same made-up Lahore data. **Never use this on the real project.** It never creates campaigns or wallet money (use `seed-demo-ads` for that, on a staging project only).
- **Real merchants and products, in the app (recommended):** sign in with a number from `ADMIN_PHONES`, then open
  **Me → DealRadar team**.
  - **Merchants → Add a merchant:** shop name, category, an optional tagline and public contact number, the **owner's mobile
    number** (the number they will sign in with), and the first branch (name, area, address, exact location, opening hours).
    The location must be within 60 km of a launched city. Saving writes the `merchants`, `branches` and `merchantOwners`
    documents to Firestore **before** the app is told it worked, and from that moment the owner's phone signs in as that
    merchant. No `users` document is needed. The owner then creates offers in the app and your admin approves them in
    **Admin review queue**.
  - **Products → Add a product:** name, brand, category, and up to 8 variants (storage, colour and so on), each with its spec
    lines and up to 10 seller prices (online store, local shop or marketplace; price, delivery, fees, condition, warranty, link).
    These appear in Compare. Each price is recorded as an editorial price checked now, and the product gets its first
    price-history point.
  - The same checks run in the app and again on the server (`CatalogValidator`). Duplicate shop names, duplicate brand and
    product names, and an owner number that already owns a merchant (or is the demo or admin number) are refused with a clear
    message and nothing is saved. Owner numbers are visible to admins only: they never appear in the public directory or feed.
  - **Fixing and changing things, in the app.** Tap a merchant to open its page: edit its details and owner number (a different
    number replaces the old one), add, edit and remove branches (a merchant keeps at least one, and a branch that is the only
    place a live offer can be used stays until that offer is dealt with), **suspend** it (its offers leave the public feed, it can't
    publish or un-pause offers, and its boosts end with the unspent budget returned) and reinstate it, or delete it. Delete is refused,
    with a message, once customers have claimed codes for its offers or it has ad balance or boost history: suspend it instead.
    Tap a product to edit its details, variants and seller prices. A **later price update** is just that: change a price and save.
    A price you didn't touch keeps its old "checked" time (the app shows it, in a warning colour after 7 days) unless you tick
    "I have just checked these prices"; the price history gains a point only when a variant's lowest in-stock new price changed.
    Deleting a product removes its prices and history and leaves offers that mentioned it standing. Every change is written to
    Firestore **before** the reply, and deletions remove the documents, so nothing comes back after a restart.
  - The server holds its working copy in memory and reads Firestore only at start, so a change made by hand in the Firestore
    console is **not seen until the server restarts**, and a later change to the same entity made through the app overwrites it.
    Use the app; if you must edit by hand, do it while the server is stopped.
- **Real merchants, by hand:** in the Firestore console add documents. Each entity is one document whose `json` field holds the
  entity as JSON text (the server also keeps an `updatedAt`). Example `merchants/m_example`, field `json` (string):

  ```json
  {"id":"m_example","name":"Example Café","category":"Cafe","tagline":"Fresh coffee","verified":false,"palette":2,"phone":"+923001234567"}
  ```

  and `users/+923001234567` with fields `role` = `merchant`, `merchantId` = `m_example` (a number added in the app does not
  need this). A change typed into Firestore by hand is picked up at the server's next start (redeploy or restart). A malformed
  document stops the server at start with a message naming it, rather than serving wrong data.

Collections: `merchants`, `branches`, `products`, `offers`, `sellerPrices`, `priceHistory`, `redemptions`, `campaigns`,
`ledger`, `topUpKeys`, `adDays`, `offerReports`, `merchantOwners` (one document per owner phone: the phone's digits are the
document id, and the JSON holds the phone and its `merchantId`), `audit` (the admin activity log, one document per entry), and `users`.

## Taking money for ads

Against the real server, merchants **cannot** credit their own balance: that would be free money. The app tells them to pay by
bank transfer, Raast, JazzCash or Easypaisa and send the reference. When the money has actually arrived, an admin opens
**Me → DealRadar team → Ad revenue → Record a payment**, enters the merchant id, the amount and the bank's reference, and the
balance is credited. Entering the same reference twice credits once, so a double click or a retry is safe. That is the
manual first step recommended in [MONETIZATION.md](MONETIZATION.md); a payment provider's webhook would call the same
credit path later. Add your support contact where the app says "DealRadar support" before you ship.

## Running it on your machine (no Google account needed)

The Firebase emulators run Firestore and Authentication locally, including the phone sign-in with codes you can read:

```bash
npm install -g firebase-tools
firebase emulators:start --only auth,firestore --project demo-dealradar

# in another terminal:
export FIRESTORE_EMULATOR_HOST=127.0.0.1:8080 FIREBASE_AUTH_EMULATOR_HOST=127.0.0.1:9099
export FIREBASE_PROJECT_ID=demo-dealradar ADMIN_PHONES=+923009990000 SEED_DEMO_DATA=true PORT=8081
./gradlew :server:run            # or: ./gradlew :server:installDist && server/build/install/dealradar-server/bin/dealradar-server
```

Environment variables: `FIREBASE_PROJECT_ID` (required), `PORT` (8080), `ADMIN_PHONES`, `SEED_DEMO_DATA` (false),
`FLUSH_INTERVAL_MS` (2000), for the policy and delete page `OPERATOR_NAME`, `CONTACT_EMAIL`, `FIREBASE_WEB_API_KEY`, `FIREBASE_AUTH_DOMAIN`, `ADMOB_ENABLED`, and for WhatsApp codes (step 7) `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_TEMPLATE_NAME`, `WHATSAPP_TEMPLATE_LANG`, `WHATSAPP_GRAPH_VERSION`, `WHATSAPP_DAILY_CAP`, `WHATSAPP_DEV_LOG_CODES`. With the
emulators, `FIREBASE_AUTH_EMULATOR_HOST` also makes the delete page talk to the Auth emulator: set `FIREBASE_WEB_API_KEY=anything` and open `http://localhost:8081/delete-account` (your browser still needs the internet to load Firebase's script; the codes show in the emulator UI). Credentials come from the platform (Application Default Credentials); there are no secrets in the repo.

## What the server guarantees, and what it does not

- **Saved before answered.** A change to money, accounts, offers or codes is written to Firestore, in one transaction,
  *before* the reply. If that write fails, memory is rolled back to what the database holds and the caller gets `503`
  ("nothing was changed"), so what a person was told always matches what is stored. Retrying is safe: payments are idempotent
  by reference, and a redemption returns the existing code.
- **Ad metering is written within about two seconds**, not per request. A crash can lose the last couple of seconds of
  views and taps. That under-bills; it never over-charges and never loses a balance.
- **No demo shortcuts.** The fixed code, the demo accounts, the simulation endpoints (`/v1/dev/*`), self-serve top-ups and
  the pretend campaigns do not exist on the server.
- **Reports can hide an offer, so they need a signed-in phone, and one phone counts once per offer.** Reporting is also rate
  limited per person (3 a minute).
- **Redemption codes are random** from a cryptographic source, and a new code can never overwrite an existing one.
- **WhatsApp sign-in codes** (when step 7 is on) are random from a cryptographic source, kept only as a keyed hash in memory, compared in constant time, good once, and never logged or put in a reply. Wrong guesses and sends are limited per number and in total.
- Request bodies over 64 KB are refused. Responses carry `Cache-Control: no-store`.

## Limits and not built yet

Read these before you launch.

- **One instance only.** The working copy lives in the server's memory. Two instances would each hold their own copy and
  overwrite one another's changes. To scale out, move each rule onto Firestore transactions (wallet and campaign changes first); the `DocStore`
  seam and the `BackendEngine` rules are where to start. One instance handles a city's traffic comfortably because everything is in memory.
- **Not tested against real Google services:** everything below was tested on the Firebase emulators and against Google's
  published token rules, not against a live project. Your first deploy is the first real test (steps 5 and 6 of "Before you launch").
- **Admin catalogue tools are manual.** An admin can add, edit, suspend and delete merchants, manage their branches, and add, edit and delete
  products with their seller prices, all in the app. Prices are only as fresh as the last person who updated them: there is no price
  ingestion job (the demo's market simulator is not on the server), no bulk import, and no audit trail of who changed what. A merchant
  with customer or ad-money history can be suspended but not deleted. Offers are created by merchants in the app.
- **Alerts are still evaluated on the device** (watchlist and price drops). Server-side evaluation and push notifications are not built.
- **Account deletion is in the app and on the server, with limits.** **Me → Delete my data** calls `DELETE /v1/me` first (when signed in), then wipes the phone. The server erases the person's
  unused and expired codes and their reports, unlinks the codes they already used (those stay as the merchant's record), deletes their `users/{phone}` role document and their Firebase user, and shows a deleted admin as "former team member" in the activity log.
  What it keeps: money records, ad statistics, offers' report counts. Limits: (1) a merchant onboarded **by hand** with a `users` document is not suspended automatically when its owner deletes their account (the document goes, so that number can no longer manage it: give the business a new owner in the app);
  (2) after deletion the person's ID token may keep verifying until it expires (up to an hour) on a live project, because the server does not check revocation on every request, so someone holding it could create new records meanwhile (the Auth emulator refused it at once; a live project is untested);
  (3) Firestore backups or exports you take yourself, and Google's own logs, are not touched; (4) the **web delete page** (step 6) covers people who can still receive an SMS code; there is **no tool for an admin to delete someone else's account**, so a person who has lost their number and emails you has to be handled by hand in the Firebase console and Firestore (and the server restarted afterwards, because it does not notice hand edits while it runs). Decide how you will verify such a person before you publish; the page only says it may not be able to help.
- **The privacy policy and the delete page are written, not legally reviewed, and untested on live Google services.** Policy text is English only. The page loads Firebase's script from `gstatic.com` (pinned to `LegalPages.FIREBASE_JS_VERSION`; bump it now and then). Against the emulators I drove the whole flow in a real browser, but on a live project I have not tried: that `gstatic.com` serves that exact version (it is Google's documented address pattern and the version exists on npm, but my network blocked the host; open the page once and check the browser console), the real reCAPTCHA check, the *Authorized domains* check, a Hosting rewrite for these three paths, or a real SMS. The delete page is another place a phone number can be sent a code, so use the SMS region policy (step 1) and add App Check.
- **The activity log is a team record, not an audit-grade one.** It is capped at the newest 5,000 entries, has no search, filter or export, records only admin actions, and can be edited by anyone with access to the database.
- **Anonymous ad events are trusted by `deviceId`**, which anyone can change. Use [Firebase App Check](https://firebase.google.com/docs/app-check)
  and invalid-traffic checks before ad spend matters (see [MONETIZATION.md](MONETIZATION.md) §7).
- **Rate limits are in memory** and reset on restart; there is no per-IP limit on reading, and none on asking for WhatsApp sign-in codes (the daily cap is the backstop; see step 7). Pending WhatsApp codes are forgotten on a restart, so a person who is mid-sign-in asks again.
- **WhatsApp delivery is not tracked.** The server sees only whether Meta accepted the message, not whether it arrived (that comes later through webhooks, which are not handled), hence the always-available "Send it by SMS instead".
- **Revoked users:** a Firebase user you disable keeps working until their ID token expires (up to an hour); the server does not check revocation on each request (that costs a network call).
- **Session token storage** on the device is still the app database, not Keystore/Keychain.
- Hosting serves a small landing page (`firebase/public/index.html`) that links to the policy and the delete page. Replace it with your own if you like.

## What was verified (and what was not)

Verified here, by running it:

- **139 server tests** (`./gradlew :server:test`), 0 failures. Without emulators 121 run and pass: every route through the app's own API client; roles and `403`/`401`; no demo endpoints;
  self-serve top-up refused and admin credit idempotent; a whole boost lifecycle where cash in = balance + revenue; reports; oversized and
  garbage requests; persistence across a restart; a failed write rolling back with `503`; background and shutdown flushes; corrupt
  documents; a real Netty server over TCP called by the desktop HTTP engine; and the Admin SDK in its **real mode** refusing unsigned and self-signed tokens that claim an admin's number.
- **18 of the 139 need Google's emulators** (set the two `*_EMULATOR_HOST` variables; otherwise they are skipped): the real **Firestore** adapter (batches, atomicity, restart), and the real
  **Firebase Admin SDK** verifying ID tokens from a **real phone OTP flow** (wrong code refused, right code accepted, role from Firestore,
  admin from `ADMIN_PHONES`, a token for another project refused). With the emulators on, 138 run and pass; the real-mode forged-token test is skipped, because emulator mode relaxes signature checks.
- The packaged server (`installDist`, what the Docker image runs) started against the emulators, imported sample data, served requests with real phone
  tokens, wrote to Firestore, and came back after a restart with the same wallet.
- **298 core tests** (the app side: the Live API wiring, sign-out, manual payments, snapshots, production rules, merchant and product creation, editing, suspension and deletion, the activity log, account deletion, the policy links, and the sample catalogue's integrity).
- **Adding, editing, suspending and deleting merchants and products** on the real server: routes, admin-only access, saved before the reply, rollback on a failed save, the new owner signing in as the merchant immediately and after a
  restart, a changed owner number taking effect (and the old one stopping), suspension and deletes surviving a restart, and owner numbers never appearing in public responses (`CatalogAdminServerTests`), plus two emulator tests over real Firestore: one adds a merchant and signs its owner in with a real one-time code,
  the other edits, suspends and deletes through the API and checks that the Firestore documents change and the deleted ones are gone after a restart. The screens that use these routes have never been run.

- **Account deletion and the activity log** on the real server: the records erased and saved before the reply, other people's records untouched, a failed save or a failed Firebase step leaving things safe to retry (503 and 502), a merchant's only owner leaving the business suspended and unowned (also after a restart), the log admin-only, saved with each change and the same after a restart, and a deleted team member's number leaving it (`AccountAndAuditServerTests`). One emulator test runs the real `FirebaseAccountEraser` against the Auth and Firestore emulators: the Firebase user, the `users/{phone}` document and every Firestore document naming the person are gone, and erasing an already-deleted user counts as done. The screens that use them have never been run, and a live Firebase project has never been tried.
- **The `seed-demo-ads` command.** 5 server tests (the sample boosts go onto the seeded catalogue and leave every catalogue document untouched; a second run, or a single wallet entry already there, refuses and writes nothing; an empty database is refused; a campaign whose offer or merchant is missing is left out together with its wallet money; a server over those documents fills Home, search and the strips from distinct merchants and reports the made-up Rs 40,000 as cash collected), and, against the Firestore emulator, the documents land in Firestore once, a server over them serves the ads and a billed view survives a restart. The packaged command was also run against the emulator (exit codes 3 before the catalogue, 0, then 2 on a repeat) and a real server over the result returned 5, 4 and 4 distinct-merchant ads for Home, banner and search.
- **The `seed-demo` command and the 60-product sample catalogue.** 5 server tests (the sample goes into an empty store and contains no money, codes or phone numbers; a store that already holds catalogue data is left exactly as it is; a second run
  refuses; a server started on the seeded store serves the products and offers; and, against the Firestore emulator, all 625 documents land in Firestore, a second run adds nothing, and a server over that Firestore serves the products), plus 6 core tests that the sample
  data hangs together (unique ids, every price points at a real variant and branch, every variant has several sellers and a history, every product has a live offer that opens it, each such offer's price is one its own branch charges, and every offer belongs to a real merchant and its own branches). I also ran the packaged binary against the emulator: exit 0 and a per-collection summary, exit 2 on the second run, and a server started over the
  result served the 60 products: all 88 live offers across two feed pages, every one of the 60 products reachable from an offer, a comparison for each, and search finding products by name. **Not tried:** a real Firestore project, a real service-account key, or the Spark plan's actual limits.
- **Sign-in codes through WhatsApp.** 44 server tests without emulators: the code rules and limits with a fake clock (13), the request sent to Meta (7), every route through the real Ktor app with fake Firebase pieces (22), and the privacy wording (2); plus 7 against the Auth emulator with the real Admin SDK and the real token check (a right code gives a real Firebase user and an ID token the server accepts, the same number is then returning, SMS and WhatsApp sign-ins land on one user in both orders, refresh, deleting the account ends the session, and a token without a `phone_number` claim still resolves the number from the Firebase user), and 27 app-side tests (token renewal and revocation, the live API, the sign-in view-model). I also broke nine rules one at a time (a right code not consumed, no refund when a number is not on WhatsApp, the `no-store` header, the role check in new-versus-returning, a refresh refusal not signing out, tokens kept after a failed session call, the new-account flag being stored, the lockout wording, SMS offered for every WhatsApp error) and each broke a test. **Not tried:** a real WhatsApp message (Meta's API has never been called and its request is written from search summaries), a live Firebase project (does it put `phone_number` in the ID token of a custom-token sign-in, and does Cloud Run's account have the signing permission), and the sign-in screen itself, which compiles but has never been drawn.
- **The privacy policy and the web delete page.** 15 server tests (what the pages say, escaping, headers, the unconfigured state), plus a one-off run in Chromium against the packaged server and the Auth and Firestore emulators with
  real phone-code tokens: wrong and bad input refused, the confirmation step, deleting (the code, the Firebase user and the old token are gone; another person's account is untouched), cancelling, an unreachable server, a `502` retry, the email fallback when
  Firebase's script can't load, and screenshots at desktop and phone widths in both themes. That browser script is not in the repository. Not tried: that `gstatic.com` serves the pinned Firebase script version (my network blocked it; the browser run used the npm copy), the real reCAPTCHA, the *Authorized domains* check, a Hosting rewrite, a real SMS.

**Not verified:** the Dockerfile and Cloud Run deploy; Firebase Hosting's rewrite and header pass-through; Firestore and Auth on a live project
(and token revocation); **the Android and iOS Firebase code** (`FirebasePhoneAuth.kt`, `FirebasePhoneAuthBridge.swift`, `iOSApp.swift`, the Gradle
and Xcode changes) which has never been compiled or run, since there was no Android SDK, Mac or device; the Compose UI changes (compile on desktop only).
The emulator relaxes signature checks, so "forged token refused" is proven by the real-mode test, not by the emulator tests. Run both ways: `./gradlew :server:test` and the same with the emulator variables set.

## Before you launch

1. Do steps 1 to 5 above on a staging project first, with a Firebase test phone number.
2. Build the Android app against it and sign in. Expect small fixes in `FirebasePhoneAuth.kt` (it has never compiled).
3. Check `Authorization` survives the Hosting rewrite (or use the Cloud Run URL).
4. Add one merchant and one admin; approve an offer; redeem a code; record a payment; start a boost; confirm the balance moves.
5. Restart the Cloud Run revision and confirm the wallet and boost are still there.
6. Set a budget alert on the project; SMS and Cloud Run both bill.
7. Fill in `OPERATOR_NAME`, `CONTACT_EMAIL` and `FIREBASE_WEB_API_KEY`, read the policy (a lawyer should), add the two web addresses to Play Console, and add App Check; then use a real project.
8. If you turn on WhatsApp codes (step 7): send yourself a real code first; check a number that is not on WhatsApp gets the "use SMS instead" button; check the Cloud Run log has no `signBlob` or permission error after a right code; set `WHATSAPP_DAILY_CAP` to a spend you accept; and read the privacy policy it now shows (it names Meta).
