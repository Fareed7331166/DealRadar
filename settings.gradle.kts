rootProject.name = "DealRadar"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

/**
 * The Android modules are opt-in: they are included only when an Android SDK is detected
 * (ANDROID_HOME / ANDROID_SDK_ROOT / local.properties sdk.dir) or -Pdealradar.android=true is passed.
 * This keeps the shared code buildable (Desktop/JVM target + unit tests + screenshot tests) on machines
 * without an Android SDK, e.g. CI containers and sandboxes.
 */
val androidEnabled: Boolean = run {
    val explicit = providers.gradleProperty("dealradar.android").orNull
    if (explicit != null) return@run explicit.toBoolean()
    val localProps = file("local.properties").takeIf { it.exists() }?.readLines().orEmpty()
    System.getenv("ANDROID_HOME") != null ||
        System.getenv("ANDROID_SDK_ROOT") != null ||
        localProps.any { it.trim().startsWith("sdk.dir") }
}
gradle.extra["dealradar.androidEnabled"] = androidEnabled

pluginManagement {
    repositories {
        // Central first: the plugin portal mirrors some POMs without their JARs.
        mavenCentral()
        gradlePluginPortal()
        // Google Maven hosts the Android Gradle Plugin; only needed when the Android modules are enabled.
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
    }
}

include(":core")
include(":shared")
include(":server")
if (androidEnabled) include(":androidApp")
