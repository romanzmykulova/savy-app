package im.savy.app.net

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.forms.InputProvider
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.Headers
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readBuffer
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Unknown fields are a newer CRM's and none of our business. */
val lenient = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

const val SESSION_COOKIE = "__Host-crm_session"

/** Who the app is on one site: the session cookie as `name=value`, and the word REST wants beside it. */
data class SiteSession(val cookie: String, val word: String = "")

/** What a CRM answered. `code` is the CRM's own name of a refusal; [json] null = that was no JSON. */
class Answer(val status: Int, val json: JsonElement?, val cookies: List<String> = emptyList(), /** The clock of the CRM as it answered. */ val at: String = "") {
    val ok get() = status in 200..299
    private val fields get() = json as? JsonObject
    val data: JsonElement? get() = fields?.get("data")
    val meta: JsonObject? get() = fields?.get("meta") as? JsonObject
    val code: String get() = runCatching { fields?.get("code")?.jsonPrimitive?.content }.getOrNull().orEmpty()
    val message: String get() = runCatching { fields?.get("message")?.jsonPrimitive?.content }.getOrNull().orEmpty()
    inline fun <reified T> read(): T? = data?.let { runCatching { lenient.decodeFromJsonElement<T>(it) }.getOrNull() }
}

/** The REST of one CRM. [address] comes from `siteAddress()`. */
class Site(val address: String, val client: HttpClient = siteClient()) {
    var session: SiteSession? = null
    private val one = Mutex()
    private val out = MutableStateFlow(false)

    /** The CRM ended the session: only signing in again helps. */
    val signedOut: StateFlow<Boolean> = out

    suspend fun get(path: String): Answer = asked(HttpMethod.Get, path, body = null)
    suspend fun delete(path: String, body: JsonElement? = null): Answer = asked(HttpMethod.Delete, path, body = body?.let(::json))
    suspend fun patch(path: String, body: JsonElement): Answer = asked(HttpMethod.Patch, path, body = json(body))
    /** [patient] = somebody thinks before the answer comes. */
    suspend fun post(path: String, body: JsonElement = JsonObject(emptyMap()), patient: Boolean = false): Answer = asked(HttpMethod.Post, path, patient, json(body))
    suspend fun put(path: String, body: JsonElement): Answer = asked(HttpMethod.Put, path, body = json(body))

    /** A call that carries nobody, whoever is signed in. */
    suspend fun open(path: String, body: JsonElement? = null): Answer = ask(if (body == null) HttpMethod.Get else HttpMethod.Post, path, body?.let(::json), null)

    /** One file of the phone, as a page's form sends it. */
    suspend fun upload(path: String, file: Path, name: String, mime: String): Answer {
        val size = SystemFileSystem.metadataOrNull(file)?.size ?: return Answer(0, null)
        // Quotes and line ends would end the name in the form's head.
        val said = name.map { if (it == '"' || it == '\\' || it < ' ') '_' else it }.joinToString("")
        return asked(HttpMethod.Post, path) {
            MultiPartFormDataContent(formData {
                append("file", InputProvider(size) { SystemFileSystem.source(file).buffered() }, Headers.build { append(HttpHeaders.ContentType, mime); append(HttpHeaders.ContentDisposition, "filename=\"$said\"") })
            })
        }
    }

    /** A file of this CRM into the phone, whole or not at all. A session goes to the CRM's own address and to no other. */
    suspend fun download(url: String, into: Path, most: Long): Boolean {
        if (!url.startsWith("$address/")) return false
        val beside = Path("$into.new")
        val whole = client.prepareGet(url) {
            session?.let { header(HttpHeaders.Cookie, it.cookie) }
            timeout { requestTimeoutMillis = LONG; socketTimeoutMillis = 30_000 }
        }.execute { response ->
            if (response.status.value != 200 || response.headers[HttpHeaders.ContentType].orEmpty().startsWith("text/html")) return@execute false
            into.parent?.let { SystemFileSystem.createDirectories(it) }
            val from = response.bodyAsChannel(); val piece = ByteArray(64 * 1024); var all = 0L
            SystemFileSystem.sink(beside).buffered().use { to ->
                while (true) { val n = from.readAvailable(piece, 0, piece.size); if (n < 0) break; all += n; if (all > most) break; to.write(piece, 0, n) }
            }
            all <= most
        }
        if (whole) SystemFileSystem.atomicMove(beside, into) else SystemFileSystem.delete(beside, mustExist = false)
        return whole
    }

    /** With the word REST wants, a new one when there is none or it is over (12 hours); then the same call once more. */
    private suspend fun asked(how: HttpMethod, path: String, patient: Boolean = false, body: (() -> OutgoingContent)?): Answer {
        if (session == null) return ask(how, path, body, null)
        if (out.value) return Answer(401, null)
        val mine = session?.word.orEmpty().ifEmpty { word("") ?: return Answer(401, null) }
        val answer = ask(how, path, body, session, patient)
        if (answer.status != 401 || out.value) return answer
        word(mine) ?: return answer
        return ask(how, path, body, session, patient)
    }

    /** `POST /session/refresh` by the cookie alone, one at a time. null = no word: the session is over, or no answer now. */
    private suspend fun word(worn: String): String? = one.withLock {
        val now = session ?: return null
        if (now.word.isNotEmpty() && now.word != worn) return now.word
        val answer = ask(HttpMethod.Post, "session/refresh", json(JsonObject(emptyMap())), SiteSession(now.cookie))
        // Only the CRM's own "nobody is signed in" ends it, never a proxy's page or a fault.
        if (answer.status == 401 && answer.code.isNotEmpty()) out.value = true
        val fresh = runCatching { answer.data!!.jsonObject.getValue("session").jsonPrimitive.content }.getOrNull()
        if (answer.ok && fresh != null) session = SiteSession(now.cookie, fresh)
        return fresh
    }

    private fun json(body: JsonElement): () -> OutgoingContent = { TextContent(body.toString(), ContentType.Application.Json) }

    private suspend fun ask(how: HttpMethod, path: String, body: (() -> OutgoingContent)?, by: SiteSession?, patient: Boolean = false): Answer {
        // Read while it comes: a finished request would first take in the whole answer, however large.
        return client.prepareRequest("$address/wp-json/crm/v1/$path") {
            method = how
            header(HttpHeaders.Accept, "application/json")
            by?.let { header(HttpHeaders.Cookie, it.cookie); if (it.word.isNotEmpty()) header("X-CRM-Session", it.word) }
            val content = body?.invoke()
            if (content != null) setBody(content)
            // A picture over a slow line takes longer than a word.
            if (patient) timeout { requestTimeoutMillis = PATIENT; socketTimeoutMillis = PATIENT }
            if (content is MultiPartFormDataContent) timeout { requestTimeoutMillis = LONG; socketTimeoutMillis = 60_000 }
        }.execute { Answer(it.status.value, read(it), it.headers.getAll(HttpHeaders.SetCookie).orEmpty(), it.headers[HttpHeaders.Date].orEmpty()) }
    }

    private suspend fun read(response: HttpResponse): JsonElement? {
        val text = response.bodyAsChannel().readBuffer(MOST_BYTES).readByteArray().decodeToString()
        return runCatching { lenient.parseToJsonElement(text) }.getOrNull()?.takeIf { it is JsonObject }
    }

    /**
     * A stream of events until it ends or falls silent; [heard] gets each event's name and data. The hub says something every 15 s.
     * The address comes from the CRM's own answer and must be the CRM's own. [line] = the longest a line may be.
     */
    suspend fun listen(url: String, line: Int = 64 * 1024, heard: suspend (String, String) -> Unit) {
        if (!url.startsWith("$address/")) return
        client.prepareGet(url) {
            header(HttpHeaders.Accept, "text/event-stream")
            timeout { requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS; socketTimeoutMillis = 40_000 }
        }.execute { response ->
            if (response.status.value != 200) return@execute
            heard("open", "")
            val lines = response.bodyAsChannel(); var event = ""; val data = StringBuilder()
            while (true) {
                val line = lines.readUTF8Line(line) ?: break
                when {
                    line.isEmpty() -> { if (event.isNotEmpty() || data.isNotEmpty()) heard(event.ifEmpty { "message" }, data.toString()); event = ""; data.clear() }
                    line.startsWith("event:") -> event = line.substring(6).trim()
                    line.startsWith("data:") -> { if (data.isNotEmpty()) data.append('\n'); data.append(line.substring(5).trim()) }
                }
            }
        }
    }

    private companion object { const val MOST_BYTES = 8 * 1024 * 1024; const val LONG = 600_000L; const val PATIENT = 120_000L }
}

/** No redirect is followed: a session goes to the address the person chose and to no other. */
fun siteClient(): HttpClient = platformClient {
    followRedirects = false
    install(WebSockets)
    install(HttpTimeout) { connectTimeoutMillis = 10_000; requestTimeoutMillis = 30_000 }
}
