// UNVERIFIED: the authoring sandbox had no Android SDK and could not reach Google Maven. Included automatically only
// when an Android SDK is detected (see settings.gradle.kts). Open the project in Android Studio and sync.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    alias(libs.plugins.kotlinCompose)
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
    }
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
}
