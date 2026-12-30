package im.savy.app.voice

import kotlin.math.log10

/** The phone's microphone, for one who listens at a time. It gives 16-bit mono at 16 kHz, 40 ms a frame ([VoiceLine.FRAME_BYTES]), from a thread of its own. */
interface Microphone {
    /** '' = it listens from now on. Else why not: `denied`, `none`, `other`. [talks] = a voice answers out of the speaker: the phone takes that one out of what it hears. */
    suspend fun open(talks: Boolean, to: Ear): String
    /** Only of who has it: somebody else may have taken it over meanwhile. */
    fun close(of: Ear)
}

interface Ear {
    fun frame(pcm: ByteArray)
    /** The phone gave the microphone to somebody else (a call from outside); [back] when it is ours again. Meanwhile no frame comes. */
    fun away()
    fun back()
    /** It is gone for good. */
    fun gone()
}

/** How loud 40 ms are, 0 to 1: −52 dB is a quiet room, −14 dB a clear voice close by. */
fun loudness(pcm: ByteArray): Float {
    var sum = 0.0; val n = pcm.size / 2; if (n == 0) return 0f
    for (i in 0 until n) { val s = ((pcm[2 * i].toInt() and 0xff) or (pcm[2 * i + 1].toInt() shl 8)) / 32768.0; sum += s * s }
    return if (sum == 0.0) 0f else ((10 * log10(sum / n) + 52) / 38).coerceIn(0.0, 1.0).toFloat()
}
/** Above it somebody speaks; a quiet room stands at 0. */
const val LOUD = 0.15f
