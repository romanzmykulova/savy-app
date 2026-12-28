package im.savy.app.net

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.ContentType
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Unknown fields are a newer CRM's and none of our business. */
val lenient = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

/** Who the app is on one site: the session cookie as `name=value`, and the word REST wants beside it. */
data class SiteSession(val cookie: String, val word: String = "")

/** What a CRM answered. `code` is the CRM's own name of a refusal; [json] null = that was no JSON. */
class Answer(val status: Int, val json: JsonElement?, val cookies: List<String>) {
    val ok get() = status in 200..299
    private val fields get() = json as? JsonObject
    val data: JsonElement? get() = fields?.get("data")
    val code: String get() = runCatching { fields?.get("code")?.jsonPrimitive?.content }.getOrNull().orEmpty()
    val message: String get() = runCatching { fields?.get("message")?.jsonPrimitive?.content }.getOrNull().orEmpty()
}

/** The REST of one CRM. [address] comes from `siteAddress()`. */
class Site(val address: String, val client: HttpClient = siteClient()) {
    var session: SiteSession? = null

    suspend fun get(path: String): Answer = ask(HttpMethod.Get, path, null)
    suspend fun post(path: String, body: JsonElement = JsonObject(emptyMap())): Answer = ask(HttpMethod.Post, path, body)

    private suspend fun ask(how: HttpMethod, path: String, body: JsonElement?): Answer {
        // Read while it comes: a finished request would first take in the whole answer, however large.
        return client.prepareRequest("$address/wp-json/crm/v1/$path") {
            method = how
            header(HttpHeaders.Accept, "application/json")
            session?.let { header(HttpHeaders.Cookie, it.cookie); if (it.word.isNotEmpty()) header("X-CRM-Session", it.word) }
            if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
        }.execute { Answer(it.status.value, read(it), it.headers.getAll(HttpHeaders.SetCookie).orEmpty()) }
    }

    private suspend fun read(response: HttpResponse): JsonElement? {
        val text = response.bodyAsChannel().readBuffer(MOST_BYTES).readByteArray().decodeToString()
        return runCatching { lenient.parseToJsonElement(text) }.getOrNull()?.takeIf { it is JsonObject }
    }

    private companion object { const val MOST_BYTES = 8 * 1024 * 1024 }
}

/** No redirect is followed: a session goes to the address the person chose and to no other. */
fun siteClient(): HttpClient = platformClient {
    followRedirects = false
    install(WebSockets)
    install(HttpTimeout) { connectTimeoutMillis = 10_000; requestTimeoutMillis = 30_000 }
}
