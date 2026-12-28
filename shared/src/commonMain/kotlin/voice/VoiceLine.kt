package im.savy.app.voice

import im.savy.app.net.Site
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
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

    /** @return true = we hung up; false = the line went down. */
    suspend fun run(on: suspend (FromVoice) -> Unit): Boolean = coroutineScope {
        val socket = withTimeout(OPEN_MS) {
            site.client.webSocketSession(url) {
                header(HttpHeaders.Origin, site.address)
                site.session?.let { header(HttpHeaders.Cookie, it.cookie) }
            }
        }
        socket.send(Frame.Text(ToVoice.hello(ticket)))
        val writer = launchWriter(socket)
        try { read(socket, on) } finally { writer.cancel(); socket.cancel() }
        out.isClosedForSend
    }

    private fun CoroutineScope.launchWriter(socket: WebSocketSession) = launch {
        for (frame in out) {
            if (frame is Frame.Binary) soundWaiting.decrementAndFetch()
            socket.send(frame)
        }
        socket.cancel()
    }

    private suspend fun read(socket: WebSocketSession, on: suspend (FromVoice) -> Unit) {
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

    /** 40 ms of the microphone. Dropped when two seconds already wait: behind that a slow line only gets later. */
    fun sound(pcm: ByteArray) {
        if (soundWaiting.load() >= HELD) return
        soundWaiting.incrementAndFetch()
        if (out.trySend(Frame.Binary(true, pcm)).isFailure) soundWaiting.decrementAndFetch()
    }

    fun hangUp() { say(ToVoice.bye()); out.close() }

    companion object {
        const val RATE = 16_000
        const val FRAME_BYTES = RATE / 25 * 2
        private const val OPEN_MS = 10_000L
        private const val SILENT_MS = 25_000L
        private const val HELD = 50
    }
}
