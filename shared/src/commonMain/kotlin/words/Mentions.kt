package im.savy.app.words

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Whom a message can call: a person, an AI colleague, a team or everybody ([token] = how the last two are stored). */
@Serializable
data class Callable(
    val id: Int = 0, @SerialName("display_name") val name: String = "", @SerialName("user_login") val login: String = "", @SerialName("avatar_url") val avatar: String = "",
    @SerialName("ai") val isAi: Boolean = false, val token: String = "", val outside: Boolean = false, val note: String = "", val team: Int = 0,
) {
    val stored get() = token.ifEmpty { "@[$name](user:$id)" }
}

/** What stands in the box for somebody: the name, of two with one name the login. */
fun Callable.said(among: List<Callable>) = "@" + if (login.isNotEmpty() && among.any { it.name == name && it.stored != stored }) login else name

/** Where the names stand in a text of the box, each with whom it calls: the longest name wins, a name inside a word or an address is none. */
fun named(text: String, rows: List<Callable>, was: List<Callable> = emptyList()): List<Pair<IntRange, Callable>> {
    if ('@' !in text) return emptyList()
    val by = LinkedHashMap<String, Callable>()
    for (set in listOf(was, rows)) for (r in set) for (word in listOf(r.said(set).drop(1), r.login)) if (word.isNotEmpty()) by.getOrPut(word) { r }
    val words = by.keys.sortedByDescending { it.length }; val out = ArrayList<Pair<IntRange, Callable>>(); var at = text.indexOf('@')
    while (at >= 0) {
        val word = if (at == 0 || text[at - 1].isWhitespace() || text[at - 1] in "(>") words.firstOrNull { text.startsWith(it, at + 1) && text.getOrNull(at + 1 + it.length)?.let { c -> c.isLetterOrDigit() || c == '_' } != true } else null
        if (word != null) out += at..at + word.length to by.getValue(word)
        at = text.indexOf('@', at + 1 + (word?.length ?: 0))
    }
    return out
}

/** The text of the box as it is stored. [was] = whom it named when it was opened to be changed: their names keep their meaning. */
fun stored(text: String, rows: List<Callable>, was: List<Callable> = emptyList()): String = buildString {
    var from = 0
    for ((at, whom) in named(text, rows, was)) { append(text, from, at.first).append(whom.stored); from = at.last + 1 }
    append(text, from, text.length)
}

private val token = Regex("""@\[([^\]\r\n]+)]\((user|room|team):([^)\r\n]+)\)""")

/** A stored text for the box, and whom it names. Who is not among [rows] any more comes back too, so that saving it names the same people. */
fun forBox(text: String, rows: List<Callable>): Pair<String, List<Callable>> {
    val all = rows.toMutableList()
    fun of(m: MatchResult) = m.groupValues.let { (whole, _, kind, ref) -> all.firstOrNull { if (kind == "user") it.token.isEmpty() && "${it.id}" == ref else it.token == whole } }
    for (m in token.findAll(text)) if (of(m) == null) { val (whole, name, kind, ref) = m.groupValues; all += if (kind == "user") Callable(ref.toIntOrNull() ?: 0, name) else Callable(0, name, if (kind == "team") "team-$ref" else ref, token = whole) }
    // All of them first: whether a name needs its login depends on every one.
    return token.replace(text) { of(it)?.said(all) ?: it.value } to all
}

/** Letters without their marks, small, one for one, so that a place in it is the same place in the text: "Bořek" is found by "borek". */
fun bare(text: String): String = buildString(text.length) { for (sign in text) { val c = sign.lowercaseChar(); val at = MARKED.indexOf(c); append(if (at >= 0) PLAIN[at] else c) } }
private const val MARKED = "áàâäãåąčćçďđéèêëěęíìîïľĺłňńñóòôöõőøřŕšśşťţúùûüůűýÿžźż"
private const val PLAIN = "aaaaaaacccddeeeeeeiiiilllnnnooooooorrsssttuuuuuuyyzzz"

/** What is being named at the cursor: from the last @ on. null = nobody is. */
fun naming(text: String, cursor: Int): String? {
    val before = text.take(cursor); val at = before.lastIndexOf('@')
    if (at < 0 || at > 0 && !before[at - 1].isWhitespace() && before[at - 1] !in "(>") return null
    return before.substring(at + 1).takeIf { it.length <= 30 && '\n' !in it && !it.startsWith(' ') }
}

/** Those whose name, or a word of it, begins with what was typed. */
fun among(rows: List<Callable>, typed: String): List<Callable> {
    val word = bare(typed).trim(); if (word.isEmpty()) return rows
    return rows.filter { r -> bare(r.name).let { it.startsWith(word) || " $word" in it } || bare(r.login).startsWith(word) }
}
