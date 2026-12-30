package im.savy.app

import im.savy.app.words.Callable
import im.savy.app.words.among
import im.savy.app.words.forBox
import im.savy.app.words.naming
import im.savy.app.words.stored
import kotlin.test.Test
import kotlin.test.assertEquals

/** A name that is stored wrongly calls nobody, or somebody else, and nobody sees it. */
class MentionsTest {
    private val rows = listOf(Callable(1, "Jan Novák", "jan"), Callable(2, "Jan Novák ml.", "junior"), Callable(3, "Eva Malá", "eva"), Callable(4, "Eva Malá", "eva2"), Callable(0, "všichni", "all", token = "@[všichni](room:all)"))

    @Test fun names() {
        assertEquals("@[Jan Novák ml.](user:2) and @[Jan Novák](user:1)!", stored("@Jan Novák ml. and @Jan Novák!", rows))
        assertEquals("(@[Eva Malá](user:4)) @[všichni](room:all)", stored("(@eva2) @všichni", rows))
        assertEquals("a@jan.example.com @Jan Nováková @nobody", stored("a@jan.example.com @Jan Nováková @nobody", rows))
    }

    /** Changed and saved, a message names the same people, also those who left and two of one name. */
    @Test fun thereAndBack() { for (text in listOf("@[Eva Malá](user:4), @[Gone One](user:9): @[Team](team:7) @[všichni](room:all)", "@[Jan Novák ml.](user:2)", "no @ at all")) { val (box, was) = forBox(text, rows); assertEquals(text, stored(box, rows, was)) } }

    @Test fun typed() {
        assertEquals("ev", naming("hello @ev", 9)); assertEquals(null, naming("mail a@b", 8)); assertEquals("", naming("@", 1))
        assertEquals(listOf(1, 2), among(rows, "novak").map { it.id }); assertEquals(listOf(3, 4), among(rows, "mala").map { it.id })
    }
}
