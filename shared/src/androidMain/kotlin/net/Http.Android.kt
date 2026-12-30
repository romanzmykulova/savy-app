package im.savy.app.net

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

actual fun platformClient(set: HttpClientConfig<*>.() -> Unit): HttpClient {
    // Without it Ktor would make one of its own, that takes in 16 MB of sound and says nothing.
    val sockets = OkHttpClient.Builder().connectTimeout(java.time.Duration.ofSeconds(10)).readTimeout(java.time.Duration.ZERO).followRedirects(false).followSslRedirects(false).build()
    return HttpClient(OkHttp) { engine { webSocketFactory = Bounded(sockets) }; set() }
}

/** A socket that takes no more than two seconds of a voice ahead of the network: whoever sends waits, and [im.savy.app.voice.VoiceLine] sees it. */
private class Bounded(private val of: WebSocket.Factory) : WebSocket.Factory {
    override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket {
        val to = of.newWebSocket(request, listener)
        return object : WebSocket by to {
            override fun send(bytes: ByteString): Boolean {
                // A line that is down takes nothing more: its count stands still, its end is told to the listener.
                var waited = 0; while (to.queueSize() > MOST && waited < LONGEST) { Thread.sleep(20); waited += 20 }
                return to.send(bytes)
            }
        }
    }
    private companion object { const val MOST = 64_000L; const val LONGEST = 30_000 }
}
