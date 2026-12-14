# Running DealRadar on the free Firebase plan

> **The simplest free way is [NO_SERVER.md](NO_SERVER.md): no server and no localhost, the app reads your Firestore directly.** This document is the longer explanation of what is free and what is not, and describes the path that uses a server on your own PC.

This guide is for a Firebase project on the **Spark (free, no card)** plan. The full backend reference is [BACKEND.md](BACKEND.md).

> **Honest warning:** I have never run these steps against a real Firebase project or a real Android phone. The Android and iOS code has never been compiled. Expect small problems on the first run, and send me the error from whichever step fails.

---

## 1. First, confirm where the app's data comes from

The app shows Firebase data only if it was **built with your server's address**. Otherwise it runs on **sample data built into the app**.

```
Demo mode (the default):  app  →  mock server inside the app             (no Firebase at all)
Real mode:                app  →  your server (on your PC)  →  Firestore
```

- The app **never reads Firestore directly.** It has no Firestore library, and `firebase/firestore.rules` denies every read and write from an app. Everything comes through your server, which also enforces the rules for money, codes and ads.
- If `dealradar.backendUrl` is not set, the app is built in **demo mode**. Nothing in the repository sets it.

**Three ways to confirm for yourself:**

1. **In the app:** open **Me → About**.
   - If it says "This is a demonstration build running against a built-in mock server…", the data is **not** from Firebase.
   - If you see the "Your account" section instead, the app is connected to a real server. (If the app is in Urdu, the same sentences appear in Urdu.)
2. **From the server:** start it, then run this. Your Firestore offers should come back as JSON.
   ```bash
   curl "http://localhost:8080/v1/feed?city=lahore"
   ```
3. **In the Firebase console:** at start-up the server reads **every** Firestore document, so **Firestore Database → Usage** should show the reads going up. The strongest proof: sign in as **admin** in the app and change a product's price, then open that product's document in the `products` collection. Its `json` field will have changed.

---

## 2. What is free and what is not

This comes from Firebase's pages ([pricing](https://firebase.google.com/pricing), [auth limits](https://firebase.google.com/docs/auth/limits)). Those pages change, and for SMS two sources disagree, so check your own console too. (I cannot see your project, so I cannot tell whether it is on Spark or Blaze. The console sidebar usually shows the plan name near the bottom left.)

| Thing | Free on Spark? | Notes |
|---|---|---|
| **Firestore (database)** | **Yes.** 50,000 reads, 20,000 writes and 20,000 deletes a day, and 1 GiB stored | `seed-demo` writes about 633 documents, and the server re-reads all of them on each start. Both fit |
| **Sign in with Google** | **Probably.** The auth limits page lists no charge for it on Spark | I did not find a page that says "free" in so many words. Check in the console |
| **SMS code to a phone number** | **No.** The pricing page says "Not applicable" on Spark, and the current auth limits page puts SMS on Blaze only. An older snapshot listed 3,000 SMS a day on Spark, so the sources disagree | **The app no longer uses SMS at all.** Its only sign-in on Android is Google, so you do not need to enable Phone |
| **Cloud Run (hosting the server)** | **No, it needs a billing account** | I did not find an official page stating this, so confirm it. That is why the server runs **on your own PC** here |
| **Sign in with Apple (iOS)** | **Unknown** | It probably needs an Apple Developer account. I did not check |

**Bottom line.** On the free plan these **can work**: the real Firestore, the server on your own PC, and the Android app with Google sign-in. These **will not**: real SMS codes, and a server on the internet that everyone can reach without billing. To publish on Google Play you need the server at a **public HTTPS address**. The route below is for testing and development only.

---

## 3. One-time set-up (Firebase console, all free)

1. **Firestore Database → Create database → Production mode.** That mode blocks all direct access, and your server is unaffected by it. The location cannot be changed later.
2. **Authentication → Sign-in method → Google → Enable** (pick a support email). Leave the other methods off.
3. **Get your Android SHA-1 and SHA-256.** From the repository root:
   ```bash
   ./gradlew :androidApp:signingReport      # Windows: .\gradlew.bat :androidApp:signingReport
   ```
   Look in the `debug` section. (This is the standard command. I could not run it here because there is no Android SDK.)
4. **Project settings → Your apps → Android (`com.dealradar.app`):** add both SHA values.
5. From the same page, **download `google-services.json` again** and replace `androidApp/google-services.json`.

   > **Important:** your current `google-services.json` has `"oauth_client": []`, which means it was downloaded **before** you enabled Google and added the SHA values. With that file, **Continue with Google** will say "Google sign-in isn't set up". The new file should contain an entry with `"client_type": 3`.

6. **A key for the server (service account key):** **Project settings → Service accounts → Generate new private key.** Keep the file **outside the repository**, because it can write to your database. Never put it on GitHub or send it to me. Instead of a key, `gcloud auth application-default login` can also work: the server falls back to it when it finds no key file. I have not run that route.

---

## 4. How to run it

The step-by-step commands (fill Firestore, start the server, point the app at it, check the data, fix problems) are in **[RUN_BACKEND.md](RUN_BACKEND.md)**. Section 3 above is the one-time Firebase console set-up it relies on.

---

## 5. What has not been tested

- The whole path against a real Firebase project (Google sign-in, server, Firestore), and any Android or iOS build.
- The debug-only `http://` allowance.
- The Urdu translation and the privacy policy wording, which nobody has reviewed.
- Revoking the Apple token when an account is deleted, which Apple requires: it is not built.
