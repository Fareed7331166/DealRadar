package com.dealradar.server

import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.EngineDocs
import com.dealradar.data.remote.SeedData
import com.google.auth.oauth2.AccessToken
import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.cloud.FirestoreClient
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Clock
import org.slf4j.LoggerFactory
import kotlin.system.exitProcess
import java.util.Date
import kotlin.random.asKotlinRandom

private val log = LoggerFactory.getLogger("com.dealradar.server.Main")

fun main(args: Array<String>) {
    val config = ServerConfig.fromEnv()
    val emulated = System.getenv("FIRESTORE_EMULATOR_HOST") != null || System.getenv("FIREBASE_AUTH_EMULATOR_HOST") != null
    val credentials = if (emulated) {
        GoogleCredentials.create(AccessToken("emulator", Date(Long.MAX_VALUE)))
    } else {
        val envPath = System.getenv("GOOGLE_APPLICATION_CREDENTIALS")
        val file = when {
            !envPath.isNullOrBlank() && java.io.File(envPath).exists() -> java.io.File(envPath)
            !envPath.isNullOrBlank() && java.io.File("../$envPath").exists() -> java.io.File("../$envPath")
            else -> listOf("dealradar.json", "../dealradar.json", "service-account.json", "../service-account.json")
                .map { java.io.File(it) }
                .firstOrNull { it.exists() }
        }
        if (file != null) {
            log.info("Loading Google credentials from {}", file.canonicalPath)
            java.io.FileInputStream(file).use { GoogleCredentials.fromStream(it) }
        } else {
            GoogleCredentials.getApplicationDefault()
        }
    }
    val app = FirebaseApp.initializeApp(FirebaseOptions.builder().setProjectId(config.projectId).setCredentials(credentials).build())
    val db = FirestoreClient.getFirestore(app)

    // One-off command: put the sample catalogue into the (empty) database and stop. No server, no Cloud Run needed.
    if (args.firstOrNull() == "seed-demo") exitProcess(seedDemo(db, config.projectId, emulated))
    // One-off command: add made-up sample boosts (ads) to a database that already holds the sample catalogue, and stop.
    if (args.firstOrNull() == "seed-demo-ads") exitProcess(seedDemoAds(db, config.projectId, emulated))
    // One-off command: make a phone number an admin (writes users/{phone} with role = admin) and stop.
    if (args.firstOrNull() == "set-admin") exitProcess(setAdminCommand(db, config.projectId, emulated, args.drop(1)))

    val engine = BackendEngine(
        clock = { Clock.System.now() }, seed = SeedData.empty(), config = config.engineConfig(),
        idGen = ::randomId, rnd = secure.asKotlinRandom(),
    )
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val persistent = PersistentEngine(engine, FirestoreDocStore(db), config.flushIntervalMs, log = { msg, cause -> if (cause == null) log.info(msg) else log.error(msg, cause) })
    runBlocking { persistent.start(scope, seed = if (config.seedDemoData) DemoSeeding::snapshot else null) }

    val users = ResolvedUsers(
        FirestoreUserDirectory(db), config.adminAccounts,
        merchantExists = { id -> persistent.read { e -> e.directory("").merchants.any { it.id == id } } },
        ownerOf = { phone -> persistent.read { e -> e.merchantOwnedBy(phone) } },
    )
    config.site.problems().forEach { log.warn(it) }
    log.info("The privacy policy says the app {} Google AdMob (ADMOB_ENABLED). Keep that matching the app build you have published.", if (config.site.adNetwork) "includes" else "does not include")
    val firebaseAuth = FirebaseAuth.getInstance(app)
    val deps = ServerDeps(persistent, FirebaseTokenVerifier(firebaseAuth), users, FirebaseAccountEraser(firebaseAuth, db) { users.forget(it) }, config.site)

    val server = embeddedServer(Netty, port = config.port) { dealRadarModule(deps) }
    Runtime.getRuntime().addShutdownHook(Thread {
        log.info("Shutting down: writing pending changes.")
        runBlocking { persistent.stop() }
        server.stop(500, 4_000)
    })
    log.info("DealRadar server for project {} listening on port {}{}", config.projectId, config.port, if (emulated) " (using Firebase emulators)" else "")
    server.start(wait = true)
}

/**
 * `seed-demo-ads`: exit code 0 = written, 2 = the database already holds ads or wallet entries (nothing written),
 * 3 = it holds none of the sample offers (run `seed-demo` first), 1 = it could not be reached.
 */
private fun seedDemoAds(db: com.google.cloud.firestore.Firestore, projectId: String, emulated: Boolean): Int = try {
    val where = "project $projectId" + if (emulated) " (Firebase emulator)" else ""
    println("Putting the sample ads into Firestore, $where ...")
    when (val r = runBlocking { DemoSeeding.seedAds(FirestoreDocStore(db)) }) {
        is DemoSeeding.AdsOutcome.Seeded -> {
            println("Done: ${r.campaigns} sample campaigns from ${r.merchants} merchants (${r.documents} documents)" + if (r.skipped > 0) ", ${r.skipped} left out because their offer is not in your database." else ".")
            println("These are MADE-UP: Rs ${"%,d".format(r.cashCredited.minor / 100)} of pretend wallet money. In the Ad revenue screen it shows as cash collected, and views and taps")
            println("bill against it as earned revenue. Use this on a staging project only. To remove it before real merchants pay, delete the")
            println("collections ${EngineDocs.AD_COLLECTIONS.joinToString(", ")} in the Firebase console, then restart the server.")
            println("The server loads Firestore when it starts: restart it (or deploy it) to see the ads in the app.")
            0
        }
        is DemoSeeding.AdsOutcome.AdsExist -> {
            println("Nothing written: Firestore already holds ${r.documents} ad or wallet documents, and this command never mixes with real ads or money.")
            2
        }
        is DemoSeeding.AdsOutcome.NoCatalogue -> {
            println("Nothing written: Firestore has none of the sample offers (${r.offersInDatabase} offers in all). Run the catalogue command first: ./gradlew :server:run --args=seed-demo")
            3
        }
    }
} catch (e: Exception) {
    System.err.println("Could not reach Firestore: ${e.message}")
    1
}

/**
 * `set-admin <number or email> [--force]` (or the value in the ADMIN_PHONE environment variable, handy where quoting arguments is awkward):
 * exit code 0 = it is now an admin (or already was), 1 = Firestore could not be reached, 2 = the account is a merchant in `users` and
 * `--force` was not given (nothing written), 3 = nothing given, or not a Pakistani mobile number or a usable email address (nothing written).
 */
private fun setAdminCommand(db: com.google.cloud.firestore.Firestore, projectId: String, emulated: Boolean, args: List<String>): Int {
    val force = "--force" in args
    val raw = args.firstOrNull { !it.startsWith("--") } ?: System.getenv("ADMIN_PHONE").orEmpty()
    val usage = "Usage: ./gradlew :server:run --args=\"set-admin 03001234567\"  or  --args=\"set-admin you@example.com\"   (add --force to turn a merchant into an admin)"
    if (raw.isBlank()) { println("Nothing written: no phone number or email given.\n$usage"); return 3 }
    return try {
        val where = "project $projectId" + if (emulated) " (Firebase emulator)" else ""
        println("Making the account an admin in Firestore, $where ...")
        when (val r = runBlocking { AdminCommand.setAdmin(FirestoreUserRoleStore(db), raw, force) }) {
            is AdminCommand.Outcome.Set -> {
                println("Done: users/${r.account} now has role = admin" + (r.before?.let { " (it was \"$it\")." } ?: "."))
                val how = if (AccountKeys.isEmail(r.account)) "Sign in to the app or the web page with Google or Apple using this email." else "Sign in to the app with this number (a real SMS code on a live project)."
                println("A running server picks this up within about a minute, with no restart. $how")
                println("If the app still treats you as an ordinary user, sign out and sign in again. To remove admin rights later, delete that document in the Firebase console (Firestore Database -> users).")
                0
            }
            is AdminCommand.Outcome.AlreadyAdmin -> {
                println("Nothing to do: users/${r.account} already has role = admin.")
                0
            }
            is AdminCommand.Outcome.IsMerchant -> {
                println("Nothing written: users/${r.account} is a merchant" + (r.merchantId?.let { " ($it)" } ?: "") + ". An admin can't also sign in as that merchant, so this would take its merchant access away.")
                println("If that is what you want, run it again with --force.")
                2
            }
            AdminCommand.Outcome.InvalidNumber -> {
                println("Nothing written: that is not a Pakistani mobile number. Write it like 03001234567 or +923001234567, or give an email address.\n$usage")
                3
            }
            AdminCommand.Outcome.InvalidEmail -> {
                println("Nothing written: that is not a usable email address.\n$usage")
                3
            }
        }
    } catch (e: Exception) {
        System.err.println("Could not reach Firestore: ${e.message}")
        System.err.println("Check FIREBASE_PROJECT_ID, that the Firestore database exists, and that GOOGLE_APPLICATION_CREDENTIALS points at a service-account key for this project.")
        1
    }
}

/** `seed-demo`: exit code 0 = written, 2 = the database already has catalogue data (nothing written), 1 = it could not be reached. */
private fun seedDemo(db: com.google.cloud.firestore.Firestore, projectId: String, emulated: Boolean): Int = try {
    val where = "project $projectId" + if (emulated) " (Firebase emulator)" else ""
    println("Putting the sample catalogue into Firestore, $where ...")
    when (val r = runBlocking { DemoSeeding.seed(FirestoreDocStore(db)) }) {
        is DemoSeeding.Outcome.Seeded -> {
            println("Done: wrote ${r.total} documents.")
            r.perCollection.forEach { (c, n) -> println("  %-14s %d".format(c, n)) }
            println("Open the Firebase console -> Firestore Database to see them. Start the server (without SEED_DEMO_DATA) to serve them.")
            0
        }
        is DemoSeeding.Outcome.NotEmpty -> {
            println("Nothing written: Firestore already holds ${r.documents} catalogue documents, and this command never overwrites or mixes with existing data.")
            println("To start over, delete these collections in the Firebase console, then run it again: ${EngineDocs.collections.joinToString(", ")}.")
            2
        }
    }
} catch (e: Exception) {
    System.err.println("Could not reach Firestore: ${e.message}")
    System.err.println("Check FIREBASE_PROJECT_ID, that the Firestore database exists (Firebase console -> Firestore Database -> Create database), and that GOOGLE_APPLICATION_CREDENTIALS points at a service-account key for this project.")
    1
}
