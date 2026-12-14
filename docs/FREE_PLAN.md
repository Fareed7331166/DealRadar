# Running DealRadar on the free Firebase plan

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
| **Firestore (database)** | **Yes.** 50,000 reads, 20,000 writes and 20,000 deletes a day, and 1 GiB stored | `seed-demo` writes about 625 documents, and the server re-reads all of them on each start. Both fit |
| **Sign in with Google** | **Probably.** The auth limits page lists no charge for it on Spark | I did not find a page that says "free" in so many words. Check in the console |
| **SMS code to a phone number** | **No.** The pricing page says "Not applicable" on Spark, and the current auth limits page puts SMS on Blaze only. An older snapshot listed 3,000 SMS a day on Spark, so the sources disagree | **Use Google sign-in on Android** |
| **Firebase test phone numbers** (fake numbers, fixed code, no SMS) | **Unknown** | No page I found says. Try it in the console: Authentication → Phone |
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

## 4. Put data into Firestore (from your computer, once)

```bash
export FIREBASE_PROJECT_ID=dealradar-891f6
export GOOGLE_APPLICATION_CREDENTIALS=/full/path/to/key.json     # kept outside the repository
./gradlew :server:run --args=seed-demo
```

On Windows PowerShell use `$env:FIREBASE_PROJECT_ID="dealradar-891f6"` and `$env:GOOGLE_APPLICATION_CREDENTIALS="C:\...\key.json"` instead of `export`.

- It writes **only into an empty** database and never overwrites. Exit code `0` means it worked, `1` means it could not reach Firestore (check the project id and the key), and `2` means data was already there.
- In the console you should see collections such as `merchants`, `products` and `offers`. Each document has one `json` field.
- Sample ads (optional, **test projects only**, and they include pretend wallet money): `./gradlew :server:run --args=seed-demo-ads`

**Make yourself an admin** (your own Google email in place of `you@example.com`):

```bash
./gradlew :server:run --args="set-admin you@example.com"
```

---

## 5. Run the server on your PC

```bash
export FIREBASE_PROJECT_ID=dealradar-891f6
export GOOGLE_APPLICATION_CREDENTIALS=/full/path/to/key.json
export ADMIN_EMAILS=you@example.com          # optional: does the same job as set-admin
./gradlew :server:run
```

- The first log line should read `DealRadar server for project dealradar-891f6 listening on port 8080`. If it names another project, the server is pointed at the wrong one.
- Check it: `curl http://localhost:8080/healthz` should print `ok`, and `curl "http://localhost:8080/v1/feed?city=lahore"` should return your offers.
- **The server reads Firestore only when it starts.** If you edit data by hand in the console, restart the server.
- The app gets data only while the server is running.

---

## 6. Point the app at the server (Android debug build)

Android refuses plain `http://` addresses by default. This branch therefore adds a small allowance in `androidApp/src/debug/` for **debug builds only**. Release builds do not have it and stay https-only. I could not compile this change.

- **Android Studio emulator:** add this line to `~/.gradle/gradle.properties` (Windows: `C:\Users\<you>\.gradle\gradle.properties`):
  ```
  dealradar.backendUrl=http://10.0.2.2:8080
  ```
  `10.0.2.2` is how the emulator refers to your PC. Then **Sync Project with Gradle Files** and Run. (From the command line: `./gradlew :androidApp:installDebug -Pdealradar.backendUrl=http://10.0.2.2:8080`.)
- **A real phone:** the phone and the PC must be on the same Wi-Fi. Use `dealradar.backendUrl=http://<your PC's IP>:8080`, for example `http://192.168.1.20:8080`, and allow port 8080 in the Windows firewall.
- After changing the address, run **Build → Clean Project** and rebuild, because the address is baked into the app at build time.
- Remove `dealradar.backendUrl` and the app goes back to **demo mode**.

To sign in: **Me → Sign in → Continue with Google**, and choose the Gmail you made admin. If **Me → DealRadar team** appears, you are an admin.

---

## 7. If something does not work

| Symptom | Usual cause |
|---|---|
| "Google sign-in isn't set up" | `google-services.json` is the old one. Repeat steps 4 and 5 of section 3 |
| An error, or nothing happens, after choosing Google | The SHA-1 or SHA-256 is not in the console, or the app was built with a different keystore |
| "Offline" or a connection error in the app | The server is not running, the address is wrong (`10.0.2.2` works only on the emulator), or the firewall is blocking it |
| The feed is empty | `seed-demo` was not run, or the server was not restarted after it |
| Server says `FIREBASE_PROJECT_ID is not set` | Set the variable in the same terminal that runs the server |
| The server cannot reach Firestore | Wrong project id, no database yet, or the key belongs to another project |
| **Me → About** still says "demonstration build" | `dealradar.backendUrl` is not taking effect. Sync Gradle, clean, and rebuild |

## 8. What has not been tested

- The whole path against a real Firebase project (Google sign-in, server, Firestore), and any Android or iOS build.
- The debug-only `http://` allowance.
- The Urdu translation and the privacy policy wording, which nobody has reviewed.
- Revoking the Apple token when an account is deleted, which Apple requires: it is not built.
