# Run the backend so the app shows your Firebase data

> **Advanced. You do not need this to see your Firebase data in the app.** Without any server, follow **[NO_SERVER.md](NO_SERVER.md)** instead: the app reads Firestore directly. Use this document only if you want your own server (merchants publishing for themselves, ad billing, a wallet, shared redemption codes).

This is a step-by-step checklist. At the end, the app on your emulator or phone shows the products, offers and ads that are stored in **your own Firestore database**, not the sample data built into the app.

> **Honest warning:** every command here was run against the local **Firebase emulators** (seed, set-admin, start the server, read the feed). Nothing has been run against a real Firebase project or a real Android phone, and the Android code has never been compiled. If a step fails, copy the error text from that step and send it to me.

---

## How the pieces connect

```
Android app  ──http──►  DealRadar server (runs on your PC)  ──►  Firestore (your Firebase project)
```

- The app **never reads Firestore directly.** Everything goes through the server. The server reads every Firestore document when it starts and writes changes back before it answers.
- If the app is built **without** your server's address it runs in **demo mode**, with sample data inside the app and no Firebase at all. That is the default, so step 7 matters.
- The server has to be running whenever you use the app.

**You need:** this repository on the latest `main`, JDK 17 or newer (the one Android Studio ships is fine), Android Studio, and your Firebase project. Your project id is probably `dealradar-891f6` (it is in `androidApp/google-services.json`); confirm it under **Firebase console → Project settings → General → Project ID**.

Firestore, which this guide uses, has a free quota on the Spark plan, and the app no longer sends SMS codes. I could not confirm that Google sign-in is free, so check what is free and what is not in [FREE_PLAN.md](FREE_PLAN.md).

---

## 1. Get the latest code

```bash
git checkout main
git pull
```

On Mac or Linux, `./gradlew` is used below. On **Windows**, use `.\gradlew.bat` instead (PowerShell) or `gradlew.bat` (cmd).

---

## 2. Create the database (once)

**Firebase console → Build → Firestore Database → Create database → Production mode.** The location cannot be changed later. Production mode blocks all direct access, and the server is unaffected by it.

---

## 3. Give the server a key (once)

1. **Project settings → Service accounts → Generate new private key.** A `.json` file downloads.
2. Rename it to **`dealradar.json`** and put it in the **repository's top folder**, next to `gradlew`. The server looks for that file name there, and git is already set to ignore it.
3. **Never commit this file, upload it, or send it to anyone, including me.** It can read and write your whole database. The repository is public.

Other ways that also work: set `GOOGLE_APPLICATION_CREDENTIALS` to the key's full path, or run `gcloud auth application-default login` (I have not run that route).

---

## 4. Put the sample data into Firestore (once)

Open a terminal in the repository's top folder and set your project id. It lasts only for that terminal window.

**PowerShell (Windows):**
```powershell
$env:FIREBASE_PROJECT_ID = "dealradar-891f6"
.\gradlew.bat :server:run --args=seed-demo
```

**Mac, Linux or Git Bash:**
```bash
export FIREBASE_PROJECT_ID=dealradar-891f6
./gradlew :server:run --args=seed-demo
```

The first run downloads Gradle and libraries, so it can take several minutes. Look at the end of the output:

| You see | Meaning |
|---|---|
| `Done: wrote 645 documents.` | It worked. Open **Firestore Database → Data**: you should see `merchants`, `branches`, `products`, `offers`, `sellerPrices`, `priceHistory` |
| `Nothing written: Firestore already holds ... documents` | Data is already there. Nothing was changed, and this command never overwrites |
| `Could not reach Firestore: ...` | Wrong project id, no database created yet, or the key belongs to another project |
| `FIREBASE_PROJECT_ID is not set` | You set the variable in a different terminal window |

**Optional sample ads** (made-up ads so the ad spots are not empty; **test projects only**, because it also adds pretend wallet money):
```powershell
.\gradlew.bat :server:run --args=seed-demo-ads
```

**Make your Google email an admin** (use your own email). In PowerShell the quoting of `--args` is awkward, so this sets the email in a variable first:
```powershell
$env:ADMIN_PHONE = "you@example.com"
.\gradlew.bat :server:run --args=set-admin
```
On Mac or Linux: `./gradlew :server:run --args="set-admin you@example.com"`. Expected output: `Done: users/you@example.com now has role = admin.` (The variable is called `ADMIN_PHONE` for historical reasons and accepts an email or a number.)

---

## 5. Start the server

In the same terminal (the project id must still be set):

```powershell
.\gradlew.bat :server:run
```

Mac or Linux: `./gradlew :server:run`

Within a minute you should see this line, with **your** project id:

```
DealRadar server for project dealradar-891f6 listening on port 8080
```

Three `WARN` lines about `OPERATOR_NAME`, `CONTACT_EMAIL` and `FIREBASE_WEB_API_KEY` are normal. They only affect the privacy-policy and delete-account web pages.

**Leave this window open.** Closing it, or pressing Ctrl+C, stops the server, and the app then has no data. Check it from a second terminal:

```powershell
curl.exe http://localhost:8080/healthz
curl.exe "http://localhost:8080/v1/feed?city=lahore"
```

The first should print `ok`. The second should print JSON with your offers. Empty JSON means step 4 wrote nothing, or you started the server before it finished: run step 4 again, then restart the server.

---

## 6. Point the app at the server

Open (or create) this file and add one line:

- **Windows:** `C:\Users\<you>\.gradle\gradle.properties`
- **Mac or Linux:** `~/.gradle/gradle.properties`

**Android Studio emulator:**
```
dealradar.backendUrl=http://10.0.2.2:8080
```
`10.0.2.2` is how the emulator reaches your PC.

**A real phone** on the same Wi-Fi as your PC: find the PC's address (`ipconfig` on Windows, look for the IPv4 address), then:
```
dealradar.backendUrl=http://192.168.1.20:8080
```
Use your own address. Windows may block the connection: in an **administrator** PowerShell run
```powershell
New-NetFirewallRule -DisplayName "DealRadar server" -Direction Inbound -Protocol TCP -LocalPort 8080 -Action Allow
```
(a standard Windows command that I have not run).

Then in Android Studio: **File → Sync Project with Gradle Files**, then **Build → Clean Project**, then **Run**. The address is baked into the app when it is built, so any change needs a rebuild. Delete that line and rebuild to go back to demo mode.

This only works in a **debug** build. Android blocks plain `http://` in release builds, which is right for a published app (see "When you go public" below).

---

## 7. Check that the data really comes from Firebase

Do at least one of these.

1. **In the app: Me → About.** If it says "This is a demonstration build running against a built-in mock server…", the app is **still in demo mode**: go back to step 6. If you see a "Your account" section instead, it is connected to your server.
2. **Firestore usage.** In the console open **Firestore Database → Usage**. Each time the server starts it reads every document, so the read count jumps by about 645.
3. **The strongest proof.** Sign in as admin (step 8), open **Me → DealRadar team → Products**, change a product's price, and save. Then open that product in the `products` collection in the Firebase console: its `json` field now contains the new price. Nothing built into the app could do that.

Browsing offers, products and prices needs **no sign-in**, so checks 1 and 2 work before step 8.

---

## 8. Sign in with Google (to save deals or use the admin screens)

The app has **no phone box**: it shows **Continue with Google** on Android. For it to work you must set up Google in your project once:

1. **Firebase console → Authentication → Sign-in method → Google → Enable.** Leave the other methods off.
2. Get your debug key's fingerprints: run `.\gradlew.bat :androidApp:signingReport` and copy the **SHA-1** and **SHA-256** from the `debug` section.
3. **Project settings → Your apps → Android (`com.dealradar.app`) → add both fingerprints.**
4. On the same page **download `google-services.json` again** and replace `androidApp/google-services.json`. Your current file has `"oauth_client": []`, which means it was downloaded before Google was enabled. With it, the button says **"Google sign-in isn't set up"**.
5. Rebuild and run. **Me → Sign in → Continue with Google**, and pick the Gmail you made admin in step 4. **Me → DealRadar team** should now appear.

If you were already signed in before the admin step, sign out and in again.

---

## Every day after that

1. Open a terminal in the repository, set `FIREBASE_PROJECT_ID`, and run `:server:run` (step 5). Leave it open.
2. Run the app from Android Studio.
3. **Restart the server after you edit data by hand in the Firebase console**, because it reads Firestore only when it starts. Changes made through the admin screens in the app need no restart.

---

## If something does not work

| Symptom | Usual cause |
|---|---|
| `Permission denied` on `./gradlew` (Mac or Linux) | The file lacked its executable flag in older copies of the repository. `git pull`, or run `chmod +x gradlew` once |
| `FIREBASE_PROJECT_ID is not set` | The variable was set in a different terminal window |
| `Could not reach Firestore` or a permission error | Wrong project id, no database yet, or the key is from another project |
| The app shows an error or no data | The server is not running, or the address in step 6 is wrong (`10.0.2.2` works only on the emulator) |
| Works on the emulator, not on a real phone | Different Wi-Fi, the Windows firewall, or you used `10.0.2.2` |
| **Me → About** still says "demonstration build" | `dealradar.backendUrl` is not taking effect: sync Gradle, clean and rebuild |
| The feed is empty | `seed-demo` was not run, or the server was not restarted after it |
| "Google sign-in isn't set up" | The old `google-services.json`: repeat step 8, points 3 and 4 |
| An error after choosing a Google account | The SHA-1 or SHA-256 is missing in the console, or the app was built with a different keystore |
| You are signed in but **DealRadar team** is missing | The email you signed in with is not the one from `set-admin`; sign out and in again |

---

## When you go public

This setup runs the server on your own computer, over `http://`, for development. A published app needs the server on the internet with `https://`, for example on Cloud Run, which **needs a billing account**. That, the privacy-policy settings (`OPERATOR_NAME`, `CONTACT_EMAIL`, `FIREBASE_WEB_API_KEY`) and the store forms are in [BACKEND.md](BACKEND.md).

## What has not been tested

- Anything against a real Firebase project, Google sign-in, a real Android or iOS build, and the debug-only `http://` allowance.
- The Windows commands (PowerShell and the firewall rule). They are standard, but I ran the equivalents on Linux.
- The sample data, prices, sample ads and bank-card deals are made up. Seed a **test** project with them, never one real shoppers use.
