package im.savy.app.voice

import im.savy.app.net.Site
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.websocket.Frame
import io.ktor.websocket.CloseReason
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.decrementAndFetch
import kotlin.concurrent.atomics.incrementAndFetch

/**
 * The line of one call: a WebSocket of the CRM's voice service. It knows how words and sound travel, nothing of the call.
 * [run] returns when the line ends by itself or [hangUp] was called; whoever wants the call back asks for a new ticket.
 */
class VoiceLine(private val site: Site, private val url: String, private val ticket: String) {
    private val out = Channel<Frame>(Channel.UNLIMITED)
    private val soundWaiting = AtomicInt(0)
    private val over = AtomicInt(0)

    /** @return true = we hung up; false = the line went down, or never came up. */
    suspend fun run(on: suspend (FromVoice) -> Unit): Boolean {
        // The session's cookie travels with it: to the company's own address, or not at all.
        if (!url.startsWith(site.address.replaceFirst("https://", "wss://") + "/")) return false
        var socket: DefaultClientWebSocketSession? = null
        try {
            socket = withTimeoutOrNull(OPEN_MS) {
                site.client.webSocketSession(url) {
                    timeout { requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS }
                    header(HttpHeaders.Origin, site.address)
                    site.session?.let { header(HttpHeaders.Cookie, it.cookie) }
                }
            } ?: return false
            socket.send(Frame.Text(ToVoice.hello(ticket)))
            coroutineScope {
                val writer = launch { write(socket) }
                read(socket, on)
                writer.cancel()
            }
        } catch (e: CancellationException) {
            // Ours, or only the socket's that ended.
            currentCoroutineContext().ensureActive()
        } catch (e: Exception) {
            return hungUp()
        } finally { socket?.cancel() }
        return hungUp()
    }

    private fun hungUp() = over.load() == 1

    private suspend fun write(socket: DefaultClientWebSocketSession) {
        try {
            for (frame in out) {
                if (frame is Frame.Binary) soundWaiting.decrementAndFetch()
                socket.send(frame)
            }
            // `bye` has to arrive, or the service takes it for a cut line and keeps the call: it answers by closing.
            socket.close(CloseReason(CloseReason.Codes.NORMAL, ""))
            delay(CLOSE_MS)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { /* the reader sees the same line end */ }
        socket.cancel()
    }

    private suspend fun read(socket: DefaultClientWebSocketSession, on: suspend (FromVoice) -> Unit) {
        while (true) {
            // The service says something every 10 s: a longer silence is a line that is down without having said so.
            val frame = withTimeoutOrNull(SILENT_MS) { socket.incoming.receiveCatching().getOrNull() } ?: return
            val said = when (frame) {
                is Frame.Text -> voiceFrame(frame.readText())
                is Frame.Binary -> voiceSound(frame.readBytes())
                else -> null
            }
            if (said == FromVoice.Ping) say(ToVoice.pong()) else if (said != null) on(said)
        }
    }

    fun say(frame: String) { out.trySend(Frame.Text(frame)) }

    /** 40 ms of the microphone. Dropped when two seconds already wait here; what the network library holds back is not counted yet. */
    fun sound(pcm: ByteArray) {
        if (soundWaiting.load() >= HELD) return
        soundWaiting.incrementAndFetch()
        if (out.trySend(Frame.Binary(true, pcm)).isFailure) soundWaiting.decrementAndFetch()
    }

    fun hangUp() { over.store(1); say(ToVoice.bye()); out.close() }

    companion object {
        const val RATE = 16_000
        const val FRAME_BYTES = RATE / 25 * 2
        private const val OPEN_MS = 10_000L
        private const val CLOSE_MS = 2_000L
        private const val SILENT_MS = 25_000L
        private const val HELD = 50
    }
}
