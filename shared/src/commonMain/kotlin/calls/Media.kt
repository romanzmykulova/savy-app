package im.savy.app.calls

import im.savy.app.voice.Way
import im.savy.app.voice.Ways
import kotlinx.coroutines.flow.StateFlow

/** What the phone does for a call between people: the sound of all of them, over the media server's own library, and that the phone knows of the call. One call at a time. */
interface Media {
    /** The phone hears that a call with [name] begins; [answers] = it rang here. false = it lets none begin now. */
    suspend fun open(name: String, answers: Boolean, loud: Boolean, to: Hears): Boolean
    /** Into the room of the call, the microphone with it; an old line goes first. '' = it stands, `mic` = without a microphone, `no` = it does not get through. */
    suspend fun connect(url: String, token: String, muted: Boolean): String
    /** Nobody hears me; what my microphone hears still comes to [Hears.frame]. */
    fun mute(on: Boolean)
    /** The microphone anew, after it was gone; false = it does not start. */
    suspend fun revive(): Boolean
    /** Nothing goes to the others and nothing comes from them any more; the phone's call goes on. */
    fun cut()
    /** The person goes on after another call held this one. */
    fun resume()
    val ways: StateFlow<Ways>
    fun go(way: Way)
    fun sound(which: Signal)
    /** Only of whose it is. */
    fun close(of: Hears)
}

/** WAIT = it rings at the others, CAME = somebody is there, LEFT = somebody went, LOST = the line or the microphone is gone. */
enum class Signal { WAIT, CAME, LEFT, LOST }

/** Told from any thread. People are named as the media server knows them: `<user>.<their place in the call>`. */
interface Hears {
    /** 40 ms of the microphone as a line of words takes them: 16-bit mono at 16 kHz. */
    fun frame(pcm: ByteArray)
    fun speaks(who: List<String>)
    /** Who is there and has no open microphone, and who has one. */
    fun mutes(closed: List<String>, open: List<String>)
    /** Somebody came or went: the CRM knows more. */
    fun moved()
    /** The line has a gap and tries to come back by itself; [stands] when it is back. */
    fun fell()
    fun stands()
    /** The end of this line, not by us: the CRM knows why. */
    fun gone()
    fun micGone()
    /** Another call took the sound, or gave it back. */
    fun held(on: Boolean)
    /** Hung up outside of the app: in the notice, on a headset. */
    fun hungUp()
    /** Muted on a headset or in a car. */
    fun muted(on: Boolean)
}

/** Whoever is behind a name of the media server. */
fun whose(identity: String) = identity.substringBefore('.').toIntOrNull() ?: 0

/** The microphone's sound as a line of words takes it. Each new sample is weighed over what lies around it, so what a slower rate cannot carry does not come back as a whistle. */
class Slower(private val from: Int, private val out: (ByteArray) -> Unit) {
    private val step = from / 16_000.0; private var kept = FloatArray(0); private var at = step
    private var frame = ByteArray(1280); private var n = 0

    fun put(pcm: ByteArray, channels: Int = 1) {
        val more = FloatArray(pcm.size / 2 / channels) { i -> val b = 2 * i * channels; ((pcm[b].toInt() and 0xff) or (pcm[b + 1].toInt() shl 8)).toFloat() }
        val all = kept + more
        while (at + step < all.size) {
            var sum = 0.0; var weights = 0.0
            for (i in maxOf(0, kotlin.math.ceil(at - step).toInt())..minOf(all.size - 1, (at + step).toInt())) { val w = 1 - kotlin.math.abs(i - at) / step; if (w > 0) { sum += all[i] * w; weights += w } }
            val s = (if (weights > 0) sum / weights else 0.0).toInt().coerceIn(-32768, 32767)
            frame[n++] = s.toByte(); frame[n++] = (s shr 8).toByte(); if (n == frame.size) { out(frame); frame = ByteArray(1280); n = 0 }
            at += step
        }
        val gone = maxOf(0, (at - step).toInt()); kept = all.copyOfRange(minOf(gone, all.size), all.size); at -= gone
    }
}
