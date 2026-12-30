package im.savy.app

import im.savy.app.calls.Caller
import im.savy.app.calls.LineTicket
import im.savy.app.calls.OwnWords
import im.savy.app.calls.Slower
import im.savy.app.calls.TeamCall
import im.savy.app.calls.TicketAnswer
import im.savy.app.voice.FromVoice
import im.savy.app.voice.Line
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What is said while a call is not written down must not leave the phone, and what is written must stand where it was said. */
@OptIn(ExperimentalCoroutinesApi::class)
class OwnWordsTest {
    private class Service(val from: Long) : Line {
        val told = ArrayList<String>(); val ended = CompletableDeferred<Boolean>(); lateinit var on: suspend (FromVoice) -> Unit; var sound = 0
        override suspend fun run(on: suspend (FromVoice) -> Unit): Boolean { this.on = on; return ended.await() }
        override fun say(frame: String) { told += frame.replace(Regex("[{}\" ]"), "").removePrefix("t:") }
        override fun sound(pcm: ByteArray): Boolean { sound++; return true }
        override fun hangUp() { ended.complete(true) }
        override fun drop() { ended.complete(true) }
    }
    private val lines = ArrayList<Service>(); private val states = ArrayList<String>()
    private fun call(written: Boolean = true, me: String = "in", place: Int = 1) = TeamCall(id = 1, state = "running", written = written, me = me, place = place, people = listOf(Caller(1, me)))
    /** The clock of the call is 5 s ahead of the phone's. */
    private fun TestScope.words() = OwnWords(backgroundScope, { currentTime }, { _, _ -> TicketAnswer(LineTicket("a", "u", "t", currentTime + 5_000)) }, { _, from -> Service(from).also { lines += it } }) { states += it }
    private fun TestScope.speak(w: OwnWords, frames: Int) = repeat(frames) { advanceTimeBy(40); runCurrent(); w.frame(ByteArray(1280)); runCurrent() }
    private suspend fun TestScope.ready(s: Service) { s.on(FromVoice.Ready(now = currentTime + 5_000)); runCurrent() }

    @Test fun switchedOffNotOneFrameLeaves() = runTest {
        val w = words(); w.sync(call(written = false), 1); speak(w, 50); assertEquals(0, lines.size)
        w.sync(call(), 1); runCurrent(); ready(lines[0]); speak(w, 10); assertEquals(10, lines[0].sound)
        w.sync(call(written = false), 1); speak(w, 50); assertEquals(10, lines[0].sound); assertTrue(lines[0].ended.isCompleted); assertEquals("off", states.last())
        // On again: a new line, with nothing of what was said meanwhile.
        w.sync(call(), 1); runCurrent(); ready(lines[1]); assertEquals(0, lines[1].sound); speak(w, 3); assertEquals(3, lines[1].sound)
        // My place is another device's now.
        w.sync(call(place = 2), 1); speak(w, 5); assertEquals(3, lines[1].sound); assertEquals(2, lines.size)
    }

    @Test fun whatWasSaidStandsWhereItWasSaid() = runTest {
        val w = words(); w.sync(call(), 1); runCurrent(); ready(lines[0]); speak(w, 25)
        assertEquals("at,ms:5000", lines[0].told[0])
        w.quiet(); runCurrent(); assertEquals("pause", lines[0].told[1]); advanceTimeBy(10_000); speak(w, 25)
        assertEquals("at,ms:16000", lines[0].told[2])
        // Cut: the sound from the last confirmed place on goes again, told its own time.
        lines[0].on(FromVoice.Done(1_400)); lines[0].ended.complete(false); runCurrent(); speak(w, 10); assertEquals("lost", states.last())
        advanceTimeBy(2_000); runCurrent(); assertEquals(1_400, lines[1].from); ready(lines[1])
        assertEquals("at,ms:16400", lines[1].told[0]); assertEquals(15 + 10, lines[1].sound); assertEquals("written", states.last())
    }

    @Test fun aSlowerRateCarriesTheVoice() {
        for (rate in listOf(48_000, 44_100, 16_000)) {
            val out = ArrayList<Byte>(); val s = Slower(rate) { out += it.toList() }; var i = 0
            repeat(100) { s.put(ByteArray(rate / 100 * 2).also { b -> for (k in 0 until rate / 100) { val v = (sin(2 * PI * 440 * i++ / rate) * 10_000).toInt(); b[2 * k] = v.toByte(); b[2 * k + 1] = (v shr 8).toByte() } }) }
            val n = out.size / 2; assertTrue(n in 15_300..16_000, "$rate: $n")
            val v = (0 until n).map { (out[2 * it].toInt() and 0xff) or (out[2 * it + 1].toInt() shl 8) }; val crossings = v.zipWithNext().count { (a, b) -> a < 0 && b >= 0 }
            assertTrue(abs(crossings - 440.0 * n / 16_000) < 3, "$rate: $crossings"); assertTrue(v.max() in 9_000..10_100, "$rate: ${v.max()}")
        }
    }
}
