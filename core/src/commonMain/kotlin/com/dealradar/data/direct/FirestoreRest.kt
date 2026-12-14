package com.dealradar.data.direct

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Where the app's Firestore lives. [emulatorHost] (like `127.0.0.1:8080`) is for tests only; in the app it stays null. */
class DirectConfig(
    val projectId: String,
    /** The Firebase Web API key (public by design: it only names the project). Sent as `?key=`; optional against the emulator. */
    val apiKey: String? = null,
    val emulatorHost: String? = null,
    /**
     * Sent with every request. A Firebase key that is restricted to your Android or iOS app (Google Cloud console, APIs & Services, Credentials) only
     * accepts calls that say which app they come from: `X-Android-Package` and `X-Android-Cert` (the signing certificate's SHA-1), or
     * `X-Ios-Bundle-Identifier`. The Firebase SDKs add these for you; this code does it by hand.
     */
    val headers: Map<String, String> = emptyMap(),
) {
    val documentsUrl: String get() =
        (if (emulatorHost != null) "http://$emulatorHost" else "https://firestore.googleapis.com") + "/v1/projects/$projectId/databases/(default)/documents"
    val documentsName: String get() = "projects/$projectId/databases/(default)/documents"
}

/** One stored document: its path (`collection/id`), the JSON text in its `json` field and Firestore's last-change time. */
class RestDoc(
    val path: String,
    val json: String?,
    val updateTime: String?,
    /** Every top-level string field, for plain documents such as `users/{email}` (`role`, `merchantId`). */
    val strings: Map<String, String> = emptyMap(),
)

/** Firestore refused or could not be reached. [status] is the HTTP status, or 0 for no network. */
class FirestoreRestException(val status: Int, message: String) : Exception(message)

/**
 * The few Firestore operations the app needs, over plain HTTPS with Ktor, so the same code runs on Android, iOS and in tests (no Firebase
 * SDK is involved). The app never reads or writes anything else than the documents DealRadar's server also writes: one document per
 * entity at `<collection>/<id>` with the entity as JSON text in the `json` field (see EngineDocs).
 *
 * Reads that the security rules allow publicly are sent without a token. Anything else carries the signed-in person's Firebase ID token,
 * and the rules (firebase/firestore.direct.rules), not this code, decide what is allowed.
 */
class FirestoreRest(private val config: DirectConfig, private val http: HttpClient) {

    /** Every document of [collection], following pages. A collection nobody may read is [FirestoreRestException] with status 403. */
    suspend fun list(collection: String, token: String? = null): List<RestDoc> {
        val out = ArrayList<RestDoc>()
        var page: String? = null
        do {
            val resp = send(HttpMethod.Get, "${config.documentsUrl}/${collection.encodeURLPathPart()}", token, query = buildMap {
                put("pageSize", "300")
                page?.let { put("pageToken", it) }
            })
            val body = parse(resp.status.value, resp.bodyAsText())
            body["documents"]?.let { docs -> (docs as JsonArray).forEach { out += toDoc(it.jsonObject) } }
            page = body["nextPageToken"]?.jsonPrimitive?.contentOrNull
        } while (page != null)
        return out
    }

    /** One document, or null when it does not exist. */
    suspend fun get(path: String, token: String? = null): RestDoc? {
        val resp = send(HttpMethod.Get, "${config.documentsUrl}/${encodePath(path)}", token)
        val text = resp.bodyAsText()
        if (resp.status.value == 404 && !missingDatabase(text)) return null     // no such document
        return toDoc(parse(resp.status.value, text))
    }

    /**
     * Writes and deletes together, atomically (Firestore allows 500 per commit; callers keep to [MAX_WRITES]). Each upsert replaces the
     * document with `{ json, updatedAt }`, exactly as the server writes it.
     */
    suspend fun commit(upserts: Map<String, String>, deletes: Collection<String>, token: String?) {
        require(upserts.size + deletes.size <= MAX_WRITES) { "too many writes for one commit" }
        val body = buildJsonObject {
            putJsonArray("writes") {
                for ((path, json) in upserts) add(buildJsonObject {
                    putJsonObject("update") {
                        put("name", "${config.documentsName}/$path")
                        putJsonObject("fields") { putJsonObject("json") { put("stringValue", json) } }
                    }
                    putJsonArray("updateTransforms") {
                        add(buildJsonObject { put("fieldPath", "updatedAt"); put("setToServerValue", "REQUEST_TIME") })
                    }
                })
                for (path in deletes) add(buildJsonObject { put("delete", "${config.documentsName}/$path") })
            }
        }.toString()
        val resp = send(HttpMethod.Post, "${config.documentsUrl}:commit", token, body = body)
        parse(resp.status.value, resp.bodyAsText())
    }

    private suspend fun send(method: HttpMethod, url: String, token: String?, query: Map<String, String> = emptyMap(), body: String? = null): HttpResponse = try {
        http.request(url) {
            this.method = method
            config.apiKey?.let { parameter("key", it) }
            config.headers.forEach { (k, v) -> header(k, v) }
            query.forEach { (k, v) -> parameter(k, v) }
            // The Firestore emulator treats the literal token "owner" as an admin bypass; real Firebase ID tokens go through the rules.
            token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            if (body != null) { contentType(ContentType.Application.Json); setBody(body) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        throw FirestoreRestException(0, e.message ?: "No connection")
    }

    /**
     * A 404 is normally "no such document" (a collection nobody has written to answers 200 with nothing in it). The exception is a project
     * that has no Firestore database yet: Google answers 404 "The database (default) does not exist for project ...", and the app must say
     * so instead of showing an empty catalogue.
     */
    private fun missingDatabase(text: String) = errorMessage(text)?.contains("does not exist", ignoreCase = true) == true

    private fun errorMessage(text: String): String? =
        runCatching { Json.parseToJsonElement(text).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()

    private fun parse(status: Int, text: String): JsonObject {
        if (status == 404 && !missingDatabase(text)) return JsonObject(emptyMap())
        if (status !in 200..299) throw FirestoreRestException(status, errorMessage(text) ?: "Firestore answered $status")
        return if (text.isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(text).jsonObject
    }

    private fun toDoc(o: JsonObject): RestDoc {
        val name = o["name"]?.jsonPrimitive?.contentOrNull ?: ""
        val rel = name.substringAfter("/documents/", "")
        val fields = o["fields"]?.jsonObject
        val strings = fields?.mapNotNull { (k, v) -> (v as? JsonObject)?.get("stringValue")?.jsonPrimitive?.contentOrNull?.let { k to it } }?.toMap() ?: emptyMap()
        return RestDoc(decodePath(rel), strings["json"], o["updateTime"]?.jsonPrimitive?.contentOrNull, strings)
    }

    private fun encodePath(path: String) = path.split('/').joinToString("/") { it.encodeURLPathPart() }
    private fun decodePath(path: String) = path.split('/').joinToString("/") { percentDecode(it) }

    companion object { const val MAX_WRITES = 450 }
}

/** Minimal %XX decoder for document ids in resource names (ids like `you@example.com` may come back percent-encoded). */
internal fun percentDecode(s: String): String {
    if ('%' !in s) return s
    val bytes = ArrayList<Byte>()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '%' && i + 2 < s.length) {
            val v = s.substring(i + 1, i + 3).toIntOrNull(16)
            if (v != null) { bytes += v.toByte(); i += 3; continue }
        }
        bytes.addAll(c.toString().encodeToByteArray().toList()); i++
    }
    return bytes.toByteArray().decodeToString()
}
