package im.savy.app

import im.savy.app.aichat.AiMessage
import im.savy.app.aichat.Part
import im.savy.app.aichat.grown
import im.savy.app.aichat.joined
import im.savy.app.aichat.mark
import im.savy.app.aichat.older
import im.savy.app.aichat.parts
import im.savy.app.aichat.pieces
import im.savy.app.net.lenient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A running answer put together from pieces of a line. RED when a lost piece leaves a gap nobody asks for, when a late one takes back what is there, or when what a person wrote into an answer stands elsewhere than on the page. */
class AiLineTest {
    private fun m(json: String) = lenient.decodeFromString(AiMessage.serializer(), json)
    private fun answer(md: String, blocks: String, streams: Boolean = true, at: String = "2026-12-30 10:00:00") = m("""{"id":7,"sender_type":"agent","content_md":"$md","is_streaming":$streams,"updated_at":"$at","content_json":{"blocks":[$blocks]}}""")
    private fun text(t: String) = """{"type":"text","text":"$t"}"""
    private val tool = """{"type":"tool_use","tool_use_id":"t1","name":"Bash","input":{"command":"ls"}}"""
    private fun delta(from: Int, blocks: Int, last: Int, append: String) = lenient.parseToJsonElement("""{"content_md_from":$from,"blocks_from":$blocks,"last_text_from":$last,"last_text_append":"$append"}""").jsonObject

    @Test fun aPieceFitsOrIsAskedForAnew() {
        // Lengths are bytes: "Říká" is seven of them.
        val had = answer("Říká", text("Říká"))
        val now = grown(had, answer(", že", tool), delta(7, 1, 7, ", že"))!!
        assertEquals("Říká, že", now.md); assertEquals("Říká, že", (parts(now)[0] as Part.Words).md); assertEquals(Part.State.RUNS, (parts(now)[1] as Part.Step).state)
        assertNull(grown(had, answer("x", ""), delta(4, 1, 4, "x")), "a piece before it was lost")
        assertNull(grown(null, answer("x", ""), delta(7, 1, 7, "x")))
        // Until the answer is over it is asked for again from before it.
        assertEquals(6, mark(listOf(m("""{"id":5}"""), had, m("""{"id":8,"sender_type":"user"}"""))))
    }

    @Test fun nothingLateTakesBackWhatIsThere() {
        val done = answer("All of it", text("All of it"), streams = false, at = "2026-12-30 10:00:09"); val late = answer("All", text("All"))
        assertTrue(older(done, late)); assertEquals(listOf(done), joined(listOf(late), listOf(done, late))); assertEquals(listOf(done), joined(listOf(done), listOf(late)))
        val queued = m("""{"id":9,"sender_type":"user","content_md":"And?","content_json":{"steer_status":"queued"}}"""); val read = m("""{"id":9,"sender_type":"user","content_md":"And?","content_json":{"steer_status":"delivered"}}""")
        assertEquals("delivered", joined(listOf(queued), listOf(read, queued)).single().stands)
        // PHP says an empty object as a list.
        assertEquals(JsonObject(emptyMap()), m("""{"id":1,"content_json":[]}""").more)
    }

    @Test fun whatWasWrittenIntoAnAnswerStandsWhereItWasTakenIn() {
        val answer = answer("AB", listOf(text("A"), tool, """{"type":"tool_result","tool_use_id":"t1","output":""}""", text("B")).joinToString(","), streams = false)
        fun into(split: Int, unit: String) = m("""{"id":8,"sender_type":"user","content_md":"wait","content_json":{"inflight":{"attach_to":7,"split":$split,"unit":"$unit"}}}""")
        for (one in listOf(into(2, "norm"), into(3, "raw"))) assertEquals(listOf(7 to 0, 8 to 0, 7 to 2), pieces(listOf(answer, one)).map { it.message.id to it.from })
        // One a Stop came before belongs to no answer.
        assertEquals(listOf(7, 8), pieces(listOf(answer, m("""{"id":8,"sender_type":"user","content_md":"wait","content_json":{"steer_status":"unsent","inflight":{"attach_to":7,"split":1}}}"""))).map { it.message.id })
    }
}
