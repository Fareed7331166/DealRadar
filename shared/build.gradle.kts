import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinCompose)
    alias(libs.plugins.composeMultiplatform)
}

val androidEnabled = gradle.extra["dealradar.androidEnabled"] as Boolean
if (androidEnabled) apply(from = "android-target.gradle")

kotlin {
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
        mainRun { mainClass.set("com.dealradar.DesktopMainKt") }   // :shared:desktopRun
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "Shared"
            isStatic = true
            export(project(":core"))
        }
    }

    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-Xexpect-actual-classes",
        )
    }

    sourceSets {
        commonMain.dependencies {
            // The whole logic layer (domain, repositories, view-models, DI) lives in :core; this module is only UI.
            api(project(":core"))
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.ui)
            implementation(compose.material3)
            implementation(compose.materialIconsExtended)
            implementation(compose.components.resources)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        val desktopMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.kotlinx.coroutines.swing)
            }
        }
        val desktopTest by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
            }
        }
        findByName("androidMain")?.dependencies {
            // BackHandler for the system back gesture. UNVERIFIED in the sandbox (Google Maven unreachable).
            implementation("androidx.activity:activity-compose:1.10.1")
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.dealradar.DesktopMainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "DealRadar"
            packageVersion = "1.0.0"
        }
    }
}

// UI smoke tests render real screens offscreen (Skia software raster), against the in-memory mock backend and database.
tasks.withType<Test>().configureEach {
    environment("DEALRADAR_DB", ":memory:")
    systemProperty("java.awt.headless", "true")
    systemProperty("dealradar.shots", layout.buildDirectory.dir("shots").get().asFile.absolutePath)
    systemProperty("dealradar.render", providers.gradleProperty("dealradar.render").orElse("false").get())
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
