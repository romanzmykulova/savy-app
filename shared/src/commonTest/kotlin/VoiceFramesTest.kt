package im.savy.app

import im.savy.app.voice.FromVoice
import im.savy.app.voice.ToVoice
import im.savy.app.voice.voiceFrame
import im.savy.app.voice.voiceSound
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VoiceFramesTest {
    @Test fun wordsOfTheService() {
        assertEquals(FromVoice.Ready(7, 90, 24000, true, 1798660000), voiceFrame("""{"t":"ready","call_id":7,"conversation_id":90,"rate":24000,"started_at":1798660000,"resumed":true,"new":{}}"""))
        assertEquals(FromVoice.Heard("yes", null), voiceFrame("""{"t":"heard","text":"yes","message_id":null}"""))
        assertEquals(FromVoice.Ask(0, ""), voiceFrame("""{"t":"ask","id":0,"value":""}"""))
        for (strange in listOf("", "[]", "{}", """{"t":"tomorrow"}""", """{"t":"say"}""", """{"t":4}""")) assertNull(voiceFrame(strange), strange)
    }

    @Test fun soundCarriesTheNumberOfItsAnswer() {
        val got = voiceSound(byteArrayOf(0x01, 0x02, 0, 0xff.toByte(), 9, 8))!!
        assertEquals(0xff000201L, got.id)
        assertContentEquals(byteArrayOf(9, 8), got.pcm)
        assertNull(voiceSound(byteArrayOf(1, 0, 0, 0)))
    }

    @Test fun wordsToTheService() {
        assertEquals("""{"t":"hello","v":1,"ticket":"a\"b"}""", ToVoice.hello("a\"b"))
        assertEquals("""{"t":"answer","id":5,"yes":false}""", ToVoice.answer(5, false))
    }
}
