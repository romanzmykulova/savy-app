import im.savy.app.words.*
import kotlin.test.*
import kotlin.time.TimeSource

class WordsTest {
    private fun String.runs() = spans(this).joinToString("") { s -> (if (s.bold) "B" else "") + (if (s.italic) "I" else "") + (if (s.struck) "S" else "") + (if (s.code) "C" else "") + (s.link?.let { "<$it>" } ?: "") + (s.mention?.let { "@${it.id}" } ?: "") + "[${s.text}]" }

    @Test fun styles() {
        assertEquals("[a ]B[bold][ and ]I[slanted]", "a **bold** and *slanted*".runs())
        assertEquals("B[x]BI[y]", "**x*y***".runs()); assertEquals("[snake_case_name and 2 * 3 * 4]", "snake_case_name and 2 * 3 * 4".runs())
        assertEquals("C[a*b*]S[no]", "`a*b*`~~no~~".runs()); assertEquals("[*not*]", "\\*not\\*".runs())
    }

    @Test fun namesAndLinks() {
        assertEquals("[hi ]@12[@Marcus Vega][, ]@0[@Sales][ ]@0[@all]", "hi @[Marcus Vega](user:12), @[Sales](team:7) @[all](room:all)".runs())
        assertEquals("[see ]<https://a.example/x_(y)>[https://a.example/x_(y)][.]", "see https://a.example/x_(y).".runs())
        assertEquals("B<https://a.example/?q=1>[here]", "[**here**](https://a.example/?q=1)".runs())
    }

    /** A message is written by somebody else: nothing but a web page, a mail or a call is ever opened. */
    @Test fun noOtherLinks() { for (bad in listOf("javascript:alert(1)", "intent://x#Intent;end", "file:///data", "im.savy.app:/add?address=x", "//evil.example")) assertTrue(spans("[x]($bad)").all { it.link == null }, bad) }

    @Test fun blocks() {
        val b = read("# Title\nline one\nline two\n\n- a\n  more\n  1. b\n> said\n```kt\nval x = `1`\n```\n| a | b |\n|---|:-:|\n| 1 | 2 |\n---")
        assertEquals(listOf("Text", "Text", "Item", "Item", "Quote", "Code", "Table", "Rule"), b.map { it::class.simpleName })
        assertEquals("line one\nline two", (b[1] as Block.Text).words.single().text); assertEquals("a\nmore", (b[2] as Block.Item).words.single().text)
        assertEquals("1.", (b[3] as Block.Item).mark); assertEquals(1, (b[3] as Block.Item).level); assertEquals("val x = `1`", (b[5] as Block.Code).text); assertEquals(2, (b[6] as Block.Table).rows.size)
    }

    /** What was not closed stays as it was written, and ends. */
    @Test fun broken() { for (t in listOf("**", "`", "[a](", "@[x](user:", "```", "***a**", "|", "> ".repeat(50), "[".repeat(3000), "*a ".repeat(3000))) read(t); assertEquals("**a", plain("**a")) }

    /** Written to freeze a phone or to burst its screen: anybody in a room could. */
    @Test fun madeToHurt() {
        val began = TimeSource.Monotonic.markNow()
        for (t in listOf("# a" + " ".repeat(20_000) + "b", "[".repeat(20_000), "[a](".repeat(5_000), "@[".repeat(10_000), "* - ".repeat(5_000), "`a".repeat(10_000), "|a".repeat(3_000) + "\n|-|-|")) read(t)
        assertTrue(began.elapsedNow().inWholeSeconds < 8, "${began.elapsedNow()}")
        assertTrue(read("|a".repeat(3_000) + "\n|-|-|").single() is Block.Code); assertEquals("Title", (read("## Title ##")[0] as Block.Text).words.single().text)
    }

    @Test fun sentences() = assertEquals("Marcus added “A & B”", sentence("<b>Marcus</b> added &#8220;A &amp; B&#8221;"))
}
