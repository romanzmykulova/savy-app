import im.savy.app.account.*
import kotlin.test.*

class SignInTest {
    private val mine = Attempt("https://crm.example.com", "state-state-state", "dBjftJeZ4CVP-mBTvRcuTvHlbNsTl1QxOYw2f0XvJ9E")

    /** RFC 7636, appendix B's shape: the proof is SHA-256 in base64url. The second one crosses a block. */
    @Test fun proof() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha256("abc".encodeToByteArray()).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') })
        assertEquals("248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1", sha256("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray()).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') })
    }

    @Test fun onlyTheAnswerToOurQuestion() {
        val good = "$BACK?code=a%2Bb&state=state-state-state&iss=https%3A%2F%2Fcrm.example.com"
        assertEquals(Back.Code("a+b", "https://crm.example.com"), backFrom(good, mine))
        assertEquals(Back.Foreign, backFrom(good, null))
        assertEquals(Back.Foreign, backFrom(good.replace("state-state-state", "another-state"), mine))
        assertEquals(Back.Foreign, backFrom(good.replace("im.savy.app:/connected", "https://evil.example/connected"), mine))
        assertEquals(Back.Foreign, backFrom("$BACK?code=a&state=state-state-state", mine))
        assertEquals(Back.Declined, backFrom("$BACK?error=access_denied&state=state-state-state&iss=https%3A%2F%2Fcrm.example.com", mine))
    }

    @Test fun nobodyIsSentElsewhere() {
        assertNull(pageOf(mine, Hello(1, 1, "X", mine.address, "https://evil.example/crm/app-connect/"), "Pixel"))
        assertNull(pageOf(mine, Hello(1, 1, "X", mine.address, "https://crm.example.com.evil.example/"), "Pixel"))
        assertTrue(pageOf(mine, Hello(1, 1, "X", mine.address, mine.address + "/crm/app-connect/"), "Honza’s Pixel 8")!!.endsWith("&device=Honza%E2%80%99s%20Pixel%208"))
    }
}
