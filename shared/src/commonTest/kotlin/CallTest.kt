package im.savy.app

import im.savy.app.voice.Chime
import im.savy.app.voice.Played
import im.savy.app.voice.Reel
import kotlin.test.Test
import kotlin.test.assertEquals

/** The service says on from what the phone says was heard: counted wrongly, words are lost or said twice, and nobody sees it. */
class CallTest {
    @Test fun onlyWhatCameOutWasHeard() {
        val r = Reel(1_000); val done = ArrayList<Pair<Long, Long>>(); var now = 0L to 0L
        fun out(at: Long) = r.out(at, { id, ms -> now = id to ms }, { id, ms -> done += id to ms })
        fun sound(ms: Int, of: Byte) = ByteArray(ms * 2) { of }
        // Silence before it, two sentences of one answer with a gap between them, then another answer.
        r.next(100); r.put(7, sound(150, 1)); r.next(100); r.next(100)
        out(80); assertEquals(0L to 0L, now)
        out(180); assertEquals(7L to 80L, now)
        r.put(7, sound(50, 2)); r.last(7); r.put(8, sound(300, 3)); assertEquals(listOf<Byte>(2, 3), r.next(100).let { listOf(it[0], it[199]) })
        out(290); assertEquals(7L to 150L, now); assertEquals(emptyList(), done)
        out(370); assertEquals(8L to 20L, now); assertEquals(listOf(7L to 200L), done)
        // Cut: what waits is thrown away, and what the phone still held was not heard.
        assertEquals(Played(8, 20), r.stop()); assertEquals(0, r.next(10)[0]); assertEquals(null, r.stop())
        // Said on, it counts on.
        r.put(8, sound(40, 4)); r.last(8); r.next(100); out(100); assertEquals(8L to 60L, now); assertEquals(8L to 60L, done.last())
    }
    @Test fun aChimeIsNoWord() { val r = Reel(8_000); r.ring(Chime.HEARD); assertEquals(true, r.next(800).any { it != 0.toByte() }); assertEquals(null, r.stop()) }
}
