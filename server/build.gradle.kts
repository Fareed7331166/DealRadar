import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The real backend: the same rules as the in-app demo server (:core's BackendEngine) behind HTTP, with Firestore as the database
// and Firebase Authentication (phone + SMS code) for sign-in. Runs on Cloud Run; Firebase Hosting fronts it. See docs/BACKEND.md.
plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    application
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

application {
    mainClass.set("com.dealradar.server.MainKt")
    applicationName = "dealradar-server"
    // A small container: leave room for the JVM itself, and a simple collector (one busy core, little memory).
    applicationDefaultJvmArgs = listOf("-XX:MaxRAMPercentage=70", "-XX:+UseSerialGC", "-Xss512k")
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.datetime)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.firebase.admin)
    runtimeOnly(libs.logback.classic)

    testImplementation(kotlin("test"))
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.core)
    testImplementation(libs.ktor.client.cio)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
    // The emulator tests only run when these are set (see docs/TESTING.md); everything else runs anywhere.
    listOf("FIRESTORE_EMULATOR_HOST", "FIREBASE_AUTH_EMULATOR_HOST").forEach { k -> System.getenv(k)?.let { environment(k, it) } }
    testLogging { events("failed", "skipped"); showStandardStreams = false }
}
