package im.savy.app

import im.savy.app.voice.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A word said is written once, whatever becomes of the line. The service here "hears" one word in every 20 frames: their number. */
class DictationTest {
    private class Service { val lines = ArrayList<Wire>(); var tickets = 0; var away = false }
    private class Wire(val service: Service, from: Long, var n: Int) : Line {
        val out = Channel<FromVoice>(Channel.UNLIMITED); var at = from; val got = ArrayList<Byte>()
        override suspend fun run(on: suspend (FromVoice) -> Unit): Boolean { delay(300); on(FromVoice.Ready(longest = 600_000, silence = 60_000)); for (m in out) on(m); return false }
        override fun say(frame: String) { if ("finish" in frame) { said(); out.trySend(FromVoice.End("finish")) } }
        override fun sound(pcm: ByteArray): Boolean { got += pcm.toList(); while (got.size >= 20 * 1280) said(); return true }
        private fun said() {
            if (got.isEmpty()) return
            val piece = got.take(20 * 1280); repeat(piece.size) { got.removeAt(0) }; at += piece.size / 32
            out.trySend(FromVoice.Sentence(++n, "${piece.first()}-${piece.last()}", at))
        }
        override fun hangUp() { out.close() }
        override fun drop() { out.close() }
    }
    private class Mic : Microphone { var ear: Ear? = null; override suspend fun open(talks: Boolean, to: Ear): String { ear = to; return "" }; override fun close(of: Ear) { ear = null } }

    @Test fun aCutLineLosesAndDoublesNothing() = runTest {
        val service = Service(); val mic = Mic(); val text = ArrayList<String>(); var ended = ""; var lost = -1L
        val d = Dictation(backgroundScope, mic, { service.tickets++; if (service.away) Asked(null) else Asked(DictationTicket("one", "", "")) }, { _, from, n -> Wire(service, from, n).also { service.lines += it } }, object : Writes {
            override fun stands(at: Stage, full: Boolean, off: Boolean) {}
            override fun live(text: String, sure: Int) {}
            override fun sentence(said: String) { text += said }
            override fun level(loud: Float) {}
            override fun over(why: String, unheard: Long, began: Boolean, message: String) { ended = why; lost = unheard }
        })
        d.start(); advanceTimeBy(1)
        for (i in 0 until 110) {
            mic.ear!!.frame(ByteArray(1280) { i.toByte() }); advanceTimeBy(40)
            // Cut in the middle of a word, once with the CRM away for a while.
            if (i == 33 || i == 71) { service.away = i == 71; service.lines.last().drop() }
            if (i == 95) service.away = false
        }
        d.stop(); advanceTimeBy(20_000)
        assertEquals(listOf("0-19", "20-39", "40-59", "60-79", "80-99", "100-109"), text); assertEquals("finish" to 0L, ended to lost)
        assertEquals(3, service.lines.size)
    }

    /** Stopped before the phone gave the microphone: it must not stay on unseen. */
    @Test fun aLateMicrophoneIsGivenBack() = runTest {
        var on = false; val slow = object : Microphone { override suspend fun open(talks: Boolean, to: Ear): String { withContext(NonCancellable) { delay(500) }; on = true; currentCoroutineContext().ensureActive(); return "" }; override fun close(of: Ear) { on = false } }
        val none = object : Writes { override fun stands(at: Stage, full: Boolean, off: Boolean) {}; override fun live(text: String, sure: Int) {}; override fun sentence(text: String) {}; override fun level(loud: Float) {}; override fun over(why: String, unheard: Long, began: Boolean, message: String) {} }
        val d = Dictation(backgroundScope, slow, { Asked(null) }, { _, _, _ -> error("no line") }, none)
        d.start(); advanceTimeBy(100); d.stop(); advanceTimeBy(1_000); assertEquals(false, on)
    }

    @Test fun whatStandsIsWholeWords() {
        assertEquals(3, sure("Our van", "Our vans are")); assertEquals(0, sure("Dobry", "Dobrý den")); assertEquals(9, sure("Dobrý den", "Dobrý den.")); assertEquals(2, sure("ok 😀", "ok 😁"))
    }
}
