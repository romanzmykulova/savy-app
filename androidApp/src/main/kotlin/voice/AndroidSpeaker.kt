package im.savy.app.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.audiofx.AcousticEchoCanceler
import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.concurrent.thread

/** The voice of an AI colleague out of the phone, as a call. */
class AndroidSpeaker(private val context: Context) : Speaker {
    @Volatile private var now: Out? = null
    private val out = MutableStateFlow(Ways())
    override val ways: StateFlow<Ways> = out
    override val cancels: Boolean by lazy { AcousticEchoCanceler.isAvailable() }

    override suspend fun open(name: String, to: Hears): Boolean {
        val one = Out(to); val call = PhoneCall(context, name, loud = true, answers = false, one); one.call = call
        if (!call.begin()) return false
        now?.end(); now = one; one.job = CoroutineScope(Dispatchers.Default).launch { call.ways.collect { out.value = it } }
        return true
    }
    override fun play(id: Long, pcm: ByteArray, rate: Int) { now?.on(rate) { it.put(id, pcm) } }
    override fun last(id: Long) { now?.on(0) { it.last(id) } }
    override fun chime(which: Chime) { now?.on(0) { it.ring(which) } }
    override fun hush(): Played? = now?.hush()
    override fun resume() { now?.call?.resume() }
    override fun go(way: Way) { now?.call?.go(way) }
    override fun close(of: Hears) { now?.takeIf { it.to === of }?.let { now = null; it.end(); out.value = Ways() } }

    private inner class Out(val to: Hears) : PhoneCall.On {
        lateinit var call: PhoneCall; var job: Job? = null
        private val lock = Any(); private var line: Line? = null; private var held = false

        /** [rate] 0 = whatever it is. */
        fun on(rate: Int, does: (Reel) -> Unit) = synchronized(lock) {
            val had = line; val it = if (had != null && (rate == 0 || had.rate == rate)) had else { had?.over = true; Line(if (rate == 0) RATE else rate).also { line = it; it.begin() } }
            does(it.reel)
        }
        fun hush(): Played? = synchronized(lock) { line?.let { it.track.pause(); it.track.flush(); it.came = 0; val p = it.reel.stop(); if (!held) it.track.play(); p } }
        // Held, the voice stands still where it is and goes on from there.
        override fun held(on: Boolean) { synchronized(lock) { held = on; line?.track?.let { runCatching { if (on) it.pause() else it.play() } } }; to.held(on) }
        override fun hungUp() = to.hungUp()
        fun end() { synchronized(lock) { line?.let { it.over = true; runCatching { it.track.pause(); it.track.flush() } }; line = null }; job?.cancel(); call.end() }

        /** The track is never without sound, silence where nobody speaks: a short word would else wait for more, and its count is a clock. */
        private inner class Line(val rate: Int) {
            val reel = Reel(rate); @Volatile var over = false; var came = 0L
            val track: AudioTrack = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2, rate / 10 * 2)).setTransferMode(AudioTrack.MODE_STREAM).build()

            fun begin() {
                if (!held) track.play()
                thread(name = "savy-speaker") {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                    while (!over) {
                        val piece = synchronized(lock) { reel.next(rate / 50) }; var at = 0
                        while (at < piece.size && !over) { val n = track.write(piece, at, piece.size - at); if (n < 0) { over = true; break }; if (n == 0) Thread.sleep(10); at += n }
                        if (!over) synchronized(lock) {
                            // What the phone still holds back on its way to the ear was not heard yet.
                            val late = rate * (if (out.value.now == Way.BLUETOOTH) 200L else 60L) / 1000
                            came = maxOf(came, (track.playbackHeadPosition.toLong() and 0xffffffffL) - late); reel.out(came, to::played, to::done)
                        }
                    }
                    runCatching { track.release() }
                }
            }
        }
    }
    private companion object { const val RATE = 24_000 }
}
