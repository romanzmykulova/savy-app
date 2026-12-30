package im.savy.app.voice

import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Where a voice comes out. */
enum class Way { LOUD, EAR, WIRE, BLUETOOTH }
/** The ways there are now, and the one in use; null = the phone does not say. */
data class Ways(val all: List<Way> = emptyList(), val now: Way? = null)

/** How much of an answer came out of the speaker. */
data class Played(val id: Long, val ms: Long)

/** The phone's own half of a talk: a voice that comes out, and that the phone knows of the call: a locked screen does not end it, a call from outside only holds it. One talk at a time. */
interface Speaker {
    /** The phone hears that a talk with [name] begins. false = it does not let one begin now. */
    suspend fun open(name: String, to: Hears): Boolean
    /** Sound of an answer, 16-bit mono at [rate]. */
    fun play(id: Long, pcm: ByteArray, rate: Int)
    /** No more sound of this answer comes. */
    fun last(id: Long)
    /** Silence at once; what was sounding and how much of it was heard, null = nothing was. */
    fun hush(): Played?
    fun chime(which: Chime)
    /** The person takes the talk up again after another call held it. */
    fun resume()
    /** Only of whose it is. */
    fun close(of: Hears)
    val ways: StateFlow<Ways>
    fun go(way: Way)
    /** false = this phone cannot take the voice out of what its microphone hears: a headset helps. */
    val cancels: Boolean
}

/** Told from any thread. */
interface Hears {
    fun played(id: Long, ms: Long)
    fun done(id: Long, ms: Long)
    /** Another call took the sound, or gave it back. */
    fun held(on: Boolean)
    /** Hung up outside of the app: in the notice, on a headset. */
    fun hungUp()
}

enum class Chime(internal vararg val tones: Tone) { HEARD(Tone(660.0, 0.0, 0.07), Tone(880.0, 0.07, 0.09)), LOST(Tone(440.0, 0.0, 0.16), Tone(330.0, 0.18, 0.16), Tone(247.0, 0.36, 0.26)) }
class Tone(val hz: Double, val at: Double, val long: Double)

fun Chime.samples(rate: Int): ShortArray {
    val out = DoubleArray(((tones.maxOf { it.at + it.long } + 0.02) * rate).toInt())
    for (t in tones) { val from = (t.at * rate).toInt(); val n = (t.long * rate).toInt(); val rise = (0.012 * rate).toInt()
        for (i in 0 until n) if (from + i < out.size) out[from + i] += sin(2 * PI * t.hz * i / rate) * 0.09 * if (i < rise) i.toDouble() / rise else 0.001.pow((i - rise).toDouble() / (n - rise)) }
    return ShortArray(out.size) { (out[it] * 32767).toInt().toShort() }
}

/**
 * What waits for the speaker, and what of it was heard. The phone's side takes [next] piece by piece, silence where nothing waits, and says
 * with [out] how much of all it took really came out. An answer said on after a stop counts on. Whoever uses it lets one in at a time.
 */
class Reel(private val rate: Int) {
    private class Bit(val id: Long, val pcm: ByteArray) { var at = 0 }
    private class Span(val id: Long, var from: Long, var to: Long)
    private val waits = ArrayDeque<Bit>(); private val spans = ArrayDeque<Span>(); private val heard = HashMap<Long, Long>(); private val ends = LinkedHashSet<Long>()
    private var wrote = 0L; private var chime = ShortArray(0); private var chimed = 0

    fun put(id: Long, pcm: ByteArray) { if (pcm.size >= 2) waits.addLast(Bit(id, if (pcm.size % 2 == 0) pcm else pcm.copyOf(pcm.size - 1))) }
    fun last(id: Long) { ends += id }
    fun ring(which: Chime) { chime = which.samples(rate); chimed = 0 }

    fun next(samples: Int): ByteArray {
        val piece = ByteArray(samples * 2); var n = 0
        while (n < piece.size) {
            val bit = waits.firstOrNull() ?: break; val some = min(piece.size - n, bit.pcm.size - bit.at)
            bit.pcm.copyInto(piece, n, bit.at, bit.at + some); val from = wrote + n / 2; val to = from + some / 2
            spans.lastOrNull()?.takeIf { it.id == bit.id && it.to == from }?.let { it.to = to } ?: spans.addLast(Span(bit.id, from, to))
            bit.at += some; n += some; if (bit.at >= bit.pcm.size) waits.removeFirst()
        }
        for (i in 0 until min(samples, chime.size - chimed)) {
            val s = (((piece[2 * i].toInt() and 0xff) or (piece[2 * i + 1].toInt() shl 8)) + chime[chimed++]).coerceIn(-32768, 32767)
            piece[2 * i] = s.toByte(); piece[2 * i + 1] = (s shr 8).toByte()
        }
        wrote += samples; return piece
    }

    /** [at] = samples that came out since the beginning, or since [stop]. */
    fun out(at: Long, played: (Long, Long) -> Unit, done: (Long, Long) -> Unit) {
        var now: Long? = null
        while (true) {
            val s = spans.firstOrNull() ?: break; if (at <= s.from) break
            val to = min(at, s.to); heard[s.id] = (heard[s.id] ?: 0) + to - s.from; s.from = to; now = s.id; if (s.from < s.to) break; spans.removeFirst()
        }
        if (now != null) played(now, ms(now))
        for (id in ends.toList()) if (spans.none { it.id == id } && waits.none { it.id == id }) { ends -= id; done(id, ms(id)) }
    }

    private fun ms(id: Long) = (heard[id] ?: 0) * 1000 / rate

    /** Everything that waits goes; the count of [out] begins anew. */
    fun stop(): Played? {
        val id = spans.firstOrNull()?.id ?: waits.firstOrNull()?.id
        waits.clear(); spans.clear(); ends.clear(); wrote = 0
        return id?.let { Played(it, ms(it)) }
    }
}
