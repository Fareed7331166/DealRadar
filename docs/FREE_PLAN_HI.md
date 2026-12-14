# फ्री Firebase प्लान पर DealRadar चलाने की गाइड (हिन्दी)

यह गाइड उस हाल के लिए है जब आपका Firebase प्रोजेक्ट **Spark (फ्री, बिना कार्ड)** प्लान पर है। अंग्रेज़ी में पूरा ब्योरा [BACKEND.md](BACKEND.md) में है।

> **ईमानदार चेतावनी:** इस गाइड के कदम मैंने कभी असली Firebase प्रोजेक्ट या असली Android फ़ोन पर नहीं चलाए। Android और iOS का कोड आज तक compile ही नहीं हुआ। पहली बार चलाने पर छोटी-मोटी गड़बड़ियाँ आ सकती हैं। जो कदम फेल हो, उसका एरर मुझे भेज दीजिए।

---

## 1. पहले यह पक्का करें: ऐप का डेटा कहाँ से आ रहा है?

ऐप का डेटा Firebase से तभी आता है जब ऐप को **अपने सर्वर का पता देकर** बनाया गया हो। नहीं तो ऐप **अपने अंदर के नकली (sample) डेटा** से चलता है।

```
डेमो मोड (डिफ़ॉल्ट):   ऐप  →  ऐप के अंदर का mock सर्वर           (Firebase बिल्कुल नहीं)
असली मोड:              ऐप  →  आपका सर्वर (PC पर)  →  Firestore
```

- ऐप **सीधे Firestore नहीं पढ़ता।** ऐप में Firestore की लाइब्रेरी है ही नहीं, और `firebase/firestore.rules` ऐप से हर सीधा पढ़ना-लिखना मना करता है। सारा डेटा आपके सर्वर के ज़रिए आता है। पैसे, कोड और ads के नियम भी सर्वर पर चलते हैं।
- `dealradar.backendUrl` सेट न हो तो ऐप **डेमो मोड** में बनता है। रिपॉज़िटरी में यह कहीं सेट नहीं है।

**तीन तरीके से खुद कन्फ़र्म करें:**

1. **ऐप में:** **Me → About** खोलें।
   - "This is a demonstration build running against a built-in mock server…" दिखे, तो डेटा **Firebase से नहीं** आ रहा।
   - "Your account" वाला हिस्सा दिखे, तो ऐप असली सर्वर से जुड़ा है। (ऐप उर्दू में हो तो यही वाक्य उर्दू में दिखेंगे।)
2. **सर्वर से:** सर्वर चलाकर यह कमांड चलाएँ। इसमें आपके Firestore के ऑफ़र JSON में आने चाहिए।
   ```bash
   curl "http://localhost:8080/v1/feed?city=lahore"
   ```
3. **Firebase कंसोल से:** सर्वर शुरू होते ही Firestore के **सारे** documents पढ़ता है। कंसोल में **Firestore Database → Usage** में reads का आँकड़ा बढ़ा हुआ दिखना चाहिए। सबसे पक्का सबूत यह है: ऐप में **admin** बनकर किसी प्रोडक्ट की कीमत बदलें। फिर कंसोल में `products` collection का वह document खोलें। उसका `json` बदला हुआ दिखेगा।

---

## 2. क्या फ्री है और क्या नहीं

यह जानकारी मैंने Firebase के पेजों से खोजी है ([pricing](https://firebase.google.com/pricing), [auth limits](https://firebase.google.com/docs/auth/limits)). वे पेज बदलते रहते हैं, और SMS के बारे में दो स्रोत अलग-अलग बातें कहते हैं। इसलिए अपने कंसोल में भी देख लें। (आपका प्लान Spark है या Blaze, यह मैं आपका प्रोजेक्ट देखे बिना नहीं बता सकता। कंसोल के बाएँ मेन्यू में नीचे आमतौर पर प्लान का नाम दिखता है।)

| चीज़ | फ्री (Spark) पर? | ध्यान रखें |
|---|---|---|
| **Firestore (डेटाबेस)** | **हाँ।** रोज़ 50,000 reads, 20,000 writes, 20,000 deletes, और कुल 1 GiB स्टोरेज | `seed-demo` लगभग 625 documents लिखता है। सर्वर हर शुरुआत पर सब पढ़ता है, यानी इतने ही reads। दोनों सीमा के अंदर हैं |
| **Google से sign-in** | **शायद हाँ।** Auth के limits पेज पर Spark के लिए कोई शुल्क नहीं दिखा | "फ्री है" साफ़ लिखा पेज मुझे नहीं मिला। कंसोल में देख लें |
| **फ़ोन नंबर पर SMS कोड** | **नहीं।** pricing पेज पर Spark के लिए "Not applicable" है, और auth limits का मौजूदा पेज SMS सिर्फ़ Blaze पर बताता है। एक पुराने पेज पर 3,000 SMS रोज़ की सीमा लिखी थी, यानी स्रोत आपस में मेल नहीं खाते | **फ्री में Google sign-in इस्तेमाल करें** (Android पर) |
| **Firebase टेस्ट फ़ोन नंबर** (नकली नंबर, तय कोड, बिना SMS) | **पता नहीं** | किसी पेज पर साफ़ नहीं मिला। कंसोल में Authentication → Phone में आज़मा सकते हैं |
| **Cloud Run (सर्वर होस्ट करना)** | **नहीं, इसमें billing account चाहिए।** | मुझे इसका साफ़ आधिकारिक पेज नहीं मिला, तो पक्का करें। इसलिए **सर्वर अपने PC पर चलाएँ** |
| **Apple sign-in (iOS)** | **पता नहीं** | शायद Apple Developer account चाहिए, मैंने जाँचा नहीं |

**नतीजा:** फ्री प्लान पर ये चीज़ें **चल सकती हैं**: असली Firestore, अपने PC पर सर्वर, और Google sign-in के साथ Android ऐप। ये **नहीं चलेंगी**: असली SMS कोड, और बिना billing के सबके लिए खुला इंटरनेट पर रहने वाला सर्वर। Play Store पर छोड़ने के लिए सर्वर किसी **public HTTPS पते** पर चाहिए। अभी का रास्ता सिर्फ़ टेस्टिंग और डेवलपमेंट के लिए है।

---

## 3. एक बार का सेटअप (Firebase कंसोल में, सब फ्री)

1. **Firestore Database → Create database** → **Production mode**। यह मोड सब सीधा एक्सेस बंद रखता है, और आपका सर्वर इससे अप्रभावित रहता है। लोकेशन बाद में बदली नहीं जा सकती।
2. **Authentication → Sign-in method → Google → Enable** (सपोर्ट ईमेल चुनें)। बाकी तरीके बंद रखें।
3. **अपनी Android SHA-1 और SHA-256 निकालें।** रिपॉज़िटरी की जड़ में यह चलाएँ:
   ```bash
   ./gradlew :androidApp:signingReport      # Windows: .\gradlew.bat :androidApp:signingReport
   ```
   `debug` वाले हिस्से में SHA1 और SHA-256 मिलेंगे। (यह मानक कमांड है। मैंने इसे यहाँ चलाया नहीं, क्योंकि यहाँ Android SDK नहीं है।)
4. **Project settings → Your apps → Android (`com.dealradar.app`)** में दोनों SHA जोड़ें।
5. उसी पेज से **`google-services.json` दोबारा डाउनलोड करें** और `androidApp/google-services.json` को बदल दें।

   > **ज़रूरी:** आपकी मौजूदा `google-services.json` में `"oauth_client": []` खाली है। इसका मतलब है कि वह Google चालू करने और SHA जोड़ने से **पहले** की है। इस फ़ाइल के साथ **Continue with Google** बटन "Google sign-in isn't set up" कहेगा। नई फ़ाइल में `"client_type": 3` वाली एंट्री दिखनी चाहिए।

6. **सर्वर के लिए चाबी (service account key):** **Project settings → Service accounts → Generate new private key**। फ़ाइल **रिपॉज़िटरी के बाहर** रखें, क्योंकि यह आपके डेटाबेस में लिख सकती है। इसे कभी GitHub पर या मुझे न भेजें। विकल्प के तौर पर चाबी की जगह यह भी चल सकता है: `gcloud auth application-default login`। (सर्वर का कोड इसी पर वापस लौटता है। मैंने इस तरीके को चलाकर नहीं देखा।)

---

## 4. Firestore में डेटा डालना (अपने कंप्यूटर से, एक बार)

```bash
export FIREBASE_PROJECT_ID=dealradar-891f6
export GOOGLE_APPLICATION_CREDENTIALS=/पूरा/रास्ता/key.json     # चाबी रिपॉज़िटरी के बाहर
./gradlew :server:run --args=seed-demo
```

Windows PowerShell में export की जगह `$env:FIREBASE_PROJECT_ID="dealradar-891f6"` और `$env:GOOGLE_APPLICATION_CREDENTIALS="C:\...\key.json"` लिखें।

- यह **सिर्फ़ खाली** डेटाबेस में लिखता है, और पहले से कुछ हो तो कुछ नहीं बदलता। एग्ज़िट कोड `0` का मतलब सफल, `1` का मतलब Firestore तक पहुँच नहीं पाया (प्रोजेक्ट id या चाबी जाँचें), और `2` का मतलब डेटा पहले से मौजूद था।
- कंसोल में `merchants`, `products`, `offers` वगैरह collections दिखने चाहिए। हर document में एक `json` फ़ील्ड होता है।
- नमूना ads (वैकल्पिक, **सिर्फ़ टेस्ट प्रोजेक्ट पर**; इसमें नकली वॉलेट रकम भी है): `./gradlew :server:run --args=seed-demo-ads`

**अपने को admin बनाएँ** (अपना Google ईमेल; यहाँ `you@example.com` की जगह):

```bash
./gradlew :server:run --args="set-admin you@example.com"
```

---

## 5. सर्वर अपने PC पर चलाना

```bash
export FIREBASE_PROJECT_ID=dealradar-891f6
export GOOGLE_APPLICATION_CREDENTIALS=/पूरा/रास्ता/key.json
export ADMIN_EMAILS=you@example.com          # वैकल्पिक: set-admin की जगह भी यही चलता है
./gradlew :server:run
```

- पहली लाइन ऐसी दिखनी चाहिए: `DealRadar server for project dealradar-891f6 listening on port 8080`। प्रोजेक्ट का नाम कोई और दिखे, तो सर्वर गलत प्रोजेक्ट से जुड़ा है।
- जाँचें: `curl http://localhost:8080/healthz` से `ok` आए, और `curl "http://localhost:8080/v1/feed?city=lahore"` से आपके ऑफ़र आएँ।
- **सर्वर Firestore सिर्फ़ शुरुआत में पढ़ता है।** कंसोल में हाथ से डेटा बदलें तो सर्वर दोबारा चलाएँ।
- सर्वर जब तक चल रहा है, तभी ऐप को डेटा मिलेगा।

---

## 6. ऐप को सर्वर से जोड़ना (Android, debug build)

Android आमतौर पर `http://` पते मना कर देता है। इसलिए इस ब्रांच में **सिर्फ़ debug build** के लिए `androidApp/src/debug/` में एक छोटी अनुमति जोड़ी गई है। release build में यह नहीं है और वह सिर्फ़ `https` चलाता है। इस बदलाव को मैं compile नहीं कर पाया।

- **Android Studio का emulator:** `~/.gradle/gradle.properties` में यह लाइन जोड़ें (Windows: `C:\Users\आपका_नाम\.gradle\gradle.properties`):
  ```
  dealradar.backendUrl=http://10.0.2.2:8080
  ```
  `10.0.2.2` emulator में आपके PC को कहते हैं। फिर **Sync Project with Gradle Files** करें और ऐप Run करें। (कमांड लाइन से: `./gradlew :androidApp:installDebug -Pdealradar.backendUrl=http://10.0.2.2:8080`)
- **असली फ़ोन:** PC और फ़ोन एक ही Wi-Fi पर हों। `dealradar.backendUrl=http://<PC का IP>:8080` लिखें, जैसे `http://192.168.1.20:8080`। Windows firewall में port 8080 की इजाज़त दें।
- पता बदलने के बाद **Build → Clean Project** करके दोबारा बनाएँ, क्योंकि पता बिल्ड के समय ऐप में भर दिया जाता है।
- `dealradar.backendUrl` हटा दें, तो ऐप फिर **डेमो मोड** में लौट आता है।

साइन-इन: **Me → Sign in → Continue with Google** और वही Gmail चुनें जिसे आपने admin बनाया है। **Me → DealRadar team** दिखे तो आप admin हैं।

---

## 7. कुछ न चले तो

| लक्षण | आम वजह |
|---|---|
| "Google sign-in isn't set up" | `google-services.json` पुरानी है। भाग 3 की चौथी और पाँचवीं बातें दोबारा करें |
| Google चुनने पर एरर या कुछ न हो | SHA-1 या SHA-256 कंसोल में नहीं जुड़ी, या ऐप दूसरे keystore से बना है |
| ऐप में "offline" या कनेक्शन एरर | सर्वर चल नहीं रहा, पता गलत है (`10.0.2.2` सिर्फ़ emulator पर चलता है), या firewall रोक रहा है |
| फ़ीड खाली है | `seed-demo` नहीं चला, या उसके बाद सर्वर दोबारा नहीं चलाया |
| सर्वर: `FIREBASE_PROJECT_ID is not set` | environment variable उसी टर्मिनल में सेट करें जहाँ सर्वर चल रहा है |
| सर्वर का Firestore से जुड़ना फेल | प्रोजेक्ट id गलत है, डेटाबेस बना नहीं, या चाबी किसी दूसरे प्रोजेक्ट की है |
| **Me → About** पर अब भी "demonstration build" | `dealradar.backendUrl` असर नहीं कर रहा। Gradle sync और Clean करके दोबारा बनाएँ |

## 8. जो अभी तक टेस्ट नहीं हुआ

- असली Firebase प्रोजेक्ट के साथ पूरा रास्ता (Google sign-in, सर्वर, Firestore), और Android या iOS पर कोई बिल्ड।
- Debug की `http://` वाली अनुमति।
- उर्दू अनुवाद और privacy policy का मजमून, जिन्हें किसी ने जाँचा नहीं।
- Apple sign-in का token रद्द करना (account delete करते समय Apple की यही शर्त है): यह बना नहीं है।
