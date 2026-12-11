package com.dealradar.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** What came back from a POST: the status and the body as text. */
data class HttpResult(val status: Int, val body: String)

/**
 * The one outbound HTTP call the server makes (to WhatsApp's Graph API and to Firebase's sign-in endpoints), behind an interface so
 * tests can fake the other side. A network failure throws an [java.io.IOException]; any answer, even an error status, is returned.
 */
fun interface HttpPoster {
    suspend fun post(url: String, headers: Map<String, String>, body: String): HttpResult
}

/** The JDK's own HTTP client: no extra dependency. */
class JdkHttpPoster(private val timeoutMs: Long = 10_000) : HttpPoster {
    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(timeoutMs)).build()

    override suspend fun post(url: String, headers: Map<String, String>, body: String): HttpResult = withContext(Dispatchers.IO) {
        val request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofMillis(timeoutMs))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        HttpResult(response.statusCode(), response.body().orEmpty())
    }
}
