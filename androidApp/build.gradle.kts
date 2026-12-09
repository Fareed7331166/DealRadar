// UNVERIFIED: the authoring sandbox had no Android SDK and could not reach Google Maven. Included automatically only
// when an Android SDK is detected (see settings.gradle.kts). Open the project in Android Studio and sync.
//
// Demo vs real backend: by default the app runs on its built-in demo server. To talk to the real backend (docs/BACKEND.md):
//   1. put your google-services.json (Firebase console -> Project settings -> Your apps -> Android) in androidApp/
//   2. build with  -Pdealradar.backendUrl=https://<your-project>.web.app   (or set it in ~/.gradle/gradle.properties)
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    alias(libs.plugins.kotlinCompose)
}

// Firebase's Gradle plugin turns google-services.json into app resources. Without the file the app still builds and runs in demo mode.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")

val backendUrl: String = (project.findProperty("dealradar.backendUrl") as String?).orEmpty()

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
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        release {
            // Turn on minification + a real signing config before publishing.
            isMinifyEnabled = false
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

    // Phone sign-in (SMS code). Bump the BoM to the latest on https://firebase.google.com/support/release-notes/android
    implementation(platform("com.google.firebase:firebase-bom:34.0.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
}
