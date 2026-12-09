import org.gradle.api.Project

val androidEnabled = gradle.extra["dealradar.androidEnabled"] as Boolean

buildscript {
    // The Android Gradle Plugin is only put on the classpath when an Android SDK is present (see settings.gradle.kts).
    val androidOn = (gradle.extra["dealradar.androidEnabled"] as Boolean)
    if (androidOn) {
        repositories {
            google()
            mavenCentral()
        }
        dependencies {
            // Keep in sync with `agp` in gradle/libs.versions.toml.
            classpath("com.android.tools.build:gradle:8.12.0")
            // Reads google-services.json for Firebase (only applied when that file exists, see androidApp/build.gradle.kts).
            classpath("com.google.gms:google-services:4.4.3")
        }
    }
}

plugins {
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinCompose) apply false
    alias(libs.plugins.kotlinSerialization) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.sqldelight) apply false
}
