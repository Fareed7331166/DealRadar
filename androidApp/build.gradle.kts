// UNVERIFIED: the authoring sandbox had no Android SDK and could not reach Google Maven. Included automatically only
// when an Android SDK is detected (see settings.gradle.kts). Open the project in Android Studio and sync.
//
// Demo vs real backend: by default the app runs on its built-in demo server. To talk to the real backend (docs/BACKEND.md):
//   1. put your google-services.json (Firebase console -> Project settings -> Your apps -> Android) in androidApp/
//   2. just build: the app reads and writes your Firestore directly (docs/NO_SERVER.md). Add -Pdealradar.demo=true for the built-in sample data instead,
//      or -Pdealradar.backendUrl=https://<your-project>.web.app to talk to your own server (docs/BACKEND.md).
//
// Google AdMob (fills ad positions no merchant bought; docs/MONETIZATION.md section 8). The IDs are not secret (they ship inside the app), but
// keep them out of this file so one build file serves every environment: set them in ~/.gradle/gradle.properties or pass them with -P:
//   dealradar.admobAppId=ca-app-pub-XXXXXXXXXXXXXXXX~YYYYYYYYYY       (AdMob console -> Apps -> App settings)
//   dealradar.admobBannerUnitId=ca-app-pub-XXXXXXXXXXXXXXXX/ZZZZZZZZZZ  (AdMob console -> Apps -> Ad units -> Banner)
//   dealradar.admobTestDevices=HASHEDID1,HASHEDID2                      (optional, from the "Use test ads" line in logcat)
// DEBUG builds always use Google's sample ad IDs, whatever you set, so you can never click your own live ads while developing
// (that is invalid traffic and can get the account suspended). RELEASE builds use yours; with no unit ID they show no network ads.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    alias(libs.plugins.kotlinCompose)
}

// Firebase's Gradle plugin turns google-services.json into app resources. Without the file the app still builds and runs in demo mode.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")

val backendUrl: String = (project.findProperty("dealradar.backendUrl") as String?).orEmpty()
// -Pdealradar.demo=true runs on the built-in sample data and ignores Firebase (no sign-in, nothing leaves the phone). Otherwise, with a google-services.json,
// the app reads and writes your own Firestore directly (docs/NO_SERVER.md), or your server if you also pass dealradar.backendUrl.
val demoMode: Boolean = (project.findProperty("dealradar.demo") as String?).orEmpty().trim().equals("true", ignoreCase = true)

// Google's published sample IDs for AdMob testing. They serve test ads only and earn nothing.
val admobSampleAppId = "ca-app-pub-3940256099942544~3347511713"
val admobSampleBannerUnitId = "ca-app-pub-3940256099942544/6300978111"
val admobAppId: String = (project.findProperty("dealradar.admobAppId") as String?).orEmpty().trim()
val admobBannerUnitId: String = (project.findProperty("dealradar.admobBannerUnitId") as String?).orEmpty().trim()
val admobTestDevices: String = (project.findProperty("dealradar.admobTestDevices") as String?).orEmpty().trim()

// A real banner unit with no app ID (or the reverse) means no ads at all and a confusing error later: stop a release build early.
gradle.taskGraph.whenReady {
    val building = allTasks.any { it.project == project && it.name.contains("Release", ignoreCase = true) }
    if (building && (admobBannerUnitId.isBlank() != admobAppId.isBlank())) {
        throw GradleException("Set BOTH dealradar.admobAppId and dealradar.admobBannerUnitId for a release build, or neither (then no network ads are shown).")
    }
}

android {
    namespace = "com.dealradar.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.dealradar.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "BACKEND_URL", "\"$backendUrl\"")
        buildConfigField("boolean", "DEMO_MODE", "$demoMode")
        // The AdMob App ID must be in the manifest or the app crashes at launch, so it always has a value: yours, else Google's sample.
        manifestPlaceholders["admobAppId"] = admobAppId.ifBlank { admobSampleAppId }
        buildConfigField("String", "ADMOB_TEST_DEVICES", "\"$admobTestDevices\"")
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        debug {
            // Always Google's sample banner, never your real unit.
            buildConfigField("String", "ADMOB_BANNER_UNIT_ID", "\"$admobSampleBannerUnitId\"")
        }
        release {
            // Turn on minification + a real signing config before publishing.
            isMinifyEnabled = false
            // Blank means no network ads in this build (merchant ads only).
            buildConfigField("String", "ADMOB_BANNER_UNIT_ID", "\"$admobBannerUnitId\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    implementation("androidx.fragment:fragment-ktx:1.8.6")

    // Phone sign-in (SMS code). Bump the BoM to the latest on https://firebase.google.com/support/release-notes/android
    implementation(platform("com.google.firebase:firebase-bom:34.0.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation(libs.androidx.foundation.layout)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")

    // "Continue with Google": Credential Manager shows the account chooser; the Google ID library parses its answer. UNVERIFIED versions
    // (Google Maven could not be reached to check): bump to the newest on https://developer.android.com/jetpack/androidx/releases/credentials
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")

    // Google AdMob banners. Google now calls this artifact "legacy" and offers a successor (the "GMA Next-Gen SDK",
    // com.google.android.libraries.ads.mobile.sdk:ads-mobile-sdk); migrate when you are ready, see docs/MONETIZATION.md section 8.
    // Check https://developers.google.com/admob/android/rel-notes for the newest version.
    implementation("com.google.android.gms:play-services-ads:23.6.0")
}
