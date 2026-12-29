package im.savy.app.words

/** The words of a message, read once for rooms and for the answers of an AI. What this does not know stays as it was written. */
sealed interface Block {
    data class Text(val words: List<Span>, val heading: Int = 0) : Block
    data class Item(val words: List<Span>, val level: Int, val mark: String) : Block
    data class Quote(val blocks: List<Block>) : Block
    data class Code(val text: String) : Block
    data class Table(val rows: List<List<List<Span>>>) : Block
    data object Rule : Block
}

/** A run of text in one style. [link] is safe to open: https, http, mailto or tel. */
data class Span(val text: String, val bold: Boolean = false, val italic: Boolean = false, val struck: Boolean = false, val code: Boolean = false, val link: String? = null, val mention: Mention? = null)
/** [id] 0 = several people at once: a team, or everybody. */
data class Mention(val id: Int)

private val fence = Regex("^ {0,3}(`{3,}|~{3,})(.*)$")
private val heading = Regex("^ {0,3}(#{1,6})\\s+(.*)$")
private val item = Regex("^(\\s*)(?:([-*+])|(\\d{1,9})[.)])\\s+(.*)$")
private val rule = Regex("^ {0,3}(?:(?:-\\s*){3,}|(?:\\*\\s*){3,}|(?:_\\s*){3,})$")
private val quote = Regex("^ {0,3}> ?(.*)$")
private val underTable = Regex("^\\s*\\|?\\s*:?-+:?\\s*(?:\\|\\s*:?-+:?\\s*)*\\|?\\s*$")

fun read(text: String): List<Block> = blocks(text.replace("\r\n", "\n").replace('\r', '\n').split('\n'), 0)

private fun blocks(lines: List<String>, depth: Int): List<Block> {
    val out = ArrayList<Block>(); val open = ArrayList<String>(); var i = 0
    // A line break in a message is a line break, as in the browser.
    fun close() { if (open.isNotEmpty()) { out += Block.Text(spans(open.joinToString("\n") { it.trim() })); open.clear() } }
    while (i < lines.size) {
        val line = lines[i]
        val fenced = fence.find(line); val item = item.find(line)
        when {
            fenced != null && !(fenced.groupValues[1][0] == '`' && '`' in fenced.groupValues[2]) -> {
                close(); val mark = fenced.groupValues[1]; val code = ArrayList<String>(); i++
                while (i < lines.size && !(lines[i].trim().let { it.length >= mark.length && it.all { c -> c == mark[0] } })) code += lines[i++]
                out += Block.Code(code.joinToString("\n"))
            }
            line.isBlank() -> close()
            heading.find(line) != null -> { close(); val m = heading.find(line)!!; out += Block.Text(spans(m.groupValues[2].trimEnd().trimEnd('#').trim()), m.groupValues[1].length) }
            rule.matches(line) -> { close(); out += Block.Rule }
            quote.find(line) != null && depth < 4 -> {
                close(); val inside = ArrayList<String>()
                while (i < lines.size) { val m = quote.find(lines[i]) ?: break; inside += m.groupValues[1]; i++ }
                out += Block.Quote(blocks(inside, depth + 1)); continue
            }
            item != null -> {
                close(); val words = arrayListOf(item.groupValues[4])
                // A line that is set in belongs to the item above it.
                while (i + 1 < lines.size && lines[i + 1].startsWith("  ") && lines[i + 1].isNotBlank() && im.savy.app.words.item.find(lines[i + 1]) == null && fence.find(lines[i + 1]) == null) words += lines[++i].trim()
                out += Block.Item(spans(words.joinToString("\n")), item.groupValues[1].replace("\t", "    ").length.let { (it + 1) / 2 }.coerceAtMost(4), item.groupValues[3].ifEmpty { "•" }.let { if (it == "•") it else "$it." })
            }
            '|' in line && i + 1 < lines.size && '|' in lines[i + 1] && underTable.matches(lines[i + 1]) -> {
                close(); val from = i; val rows = arrayListOf(cells(line)); i += 2
                while (i < lines.size && '|' in lines[i] && lines[i].isNotBlank()) rows += cells(lines[i++])
                // A table nobody can look at on a phone stays as it was written.
                out += if (rows.maxOf { it.size } > 20 || rows.size > 200) Block.Code(lines.subList(from, i).joinToString("\n")) else Block.Table(rows.map { row -> row.map(::spans) }); continue
            }
            else -> open += line
        }
        i++
    }
    close()
    return out
}

private fun cells(line: String): List<String> = line.trim().removePrefix("|").let { if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it }
    .split(Regex("(?<!\\\\)\\|")).map { it.trim().replace("\\|", "|") }

private val mention = Regex("^@\\[([^\\]\\r\\n]+)]\\((?:user:(\\d{1,9})|team:\\d{1,18}|room:all)\\)")
private val link = Regex("^\\[([^\\[\\]\\r\\n]*(?:\\[[^\\[\\]\\r\\n]*][^\\[\\]\\r\\n]*)*)]\\(<?([^\\s()<>]*(?:\\([^\\s()<>]*\\)[^\\s()<>]*)*)>?(?:\\s+\"[^\"]*\")?\\)")
private val bare = Regex("^https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE)
private const val ESCAPED = "\\`*_{}[]()#+-.!|~>@"

/** Only these are ever opened: a message is written by somebody else. */
fun safe(address: String): String? = address.trim().takeIf { a -> listOf("https://", "http://", "mailto:", "tel:").any { a.startsWith(it, ignoreCase = true) } }

fun spans(text: String): List<Span> = ArrayList<Span>().also { inline(text, Span(""), it, 0) }

private fun inline(text: String, style: Span, out: MutableList<Span>, depth: Int) {
    val plain = StringBuilder(); var i = 0; val lastLink = text.lastIndexOf("](")
    fun flush() { if (plain.isNotEmpty()) { out += style.copy(text = plain.toString()); plain.clear() } }
    while (i < text.length) {
        val c = text[i]
        if (c == '\\' && i + 1 < text.length && text[i + 1] in ESCAPED) { plain.append(text[i + 1]); i += 2; continue }
        if (c == '`') {
            var n = 1; while (i + n < text.length && text[i + n] == '`') n++
            val end = closing(text, i + n, "`".repeat(n))
            if (end > 0) { flush(); out += style.copy(text = text.substring(i + n, end).let { if (it.length > 2 && it.startsWith(' ') && it.endsWith(' ')) it.trim() else it }, code = true); i = end + n } else { plain.append("`".repeat(n)); i += n }
            continue
        }
        // The pattern is dear, and a message may be made of its beginnings: only where the name ends as one does.
        val who = if (c == '@' && text.getOrNull(i + 1) == '[') text.substring(i, minOf(text.length, i + 400)).let { ahead -> if (ahead.getOrNull(ahead.indexOf(']') + 1) == '(') mention.find(ahead) else null } else null
        if (who != null) { flush(); out += style.copy(text = "@" + who.groupValues[1], mention = Mention(who.groupValues[2].toIntOrNull() ?: 0)); i += who.value.length; continue }
        if ((c == '[' || (c == '!' && text.getOrNull(i + 1) == '[')) && style.link == null && i < lastLink) {
            val from = if (c == '!') i + 1 else i
            val m = link.find(text.substring(from, minOf(text.length, from + 4000))); val to = m?.let { safe(it.groupValues[2]) }
            if (m != null) { flush(); if (depth < 6) inline(m.groupValues[1].ifEmpty { m.groupValues[2] }, style.copy(link = to), out, depth + 1); i = from + m.value.length; continue }
        }
        if ((c == 'h' || c == 'H') && style.link == null && (i == 0 || !text[i - 1].isLetterOrDigit())) {
            val m = bare.find(text.substring(i, minOf(text.length, i + 4000)))
            if (m != null) {
                var url = m.value.trimEnd('.', ',', ';', ':', '!', '?', '\'', '*', '_', '~')
                while (url.endsWith(')') && url.count { it == ')' } > url.count { it == '(' }) url = url.dropLast(1)
                if (url.length > 8) { flush(); out += style.copy(text = url, link = url); i += url.length; continue }
            }
        }
        if ((c == '*' || c == '_' || c == '~') && depth < 6) {
            var n = 1; while (i + n < text.length && text[i + n] == c && n < 3) n++
            val opens = i + n < text.length && !text[i + n].isWhitespace() && (c != '_' || i == 0 || !text[i - 1].isLetterOrDigit())
            val end = if (opens && (c != '~' || n == 2)) closing(text, i + n, c.toString().repeat(n)) else -1
            if (end > i + n && !text[end - 1].isWhitespace() && (c != '_' || end + n >= text.length || !text[end + n].isLetterOrDigit())) {
                flush(); inline(text.substring(i + n, end), if (c == '~') style.copy(struck = true) else style.copy(bold = style.bold || n >= 2, italic = style.italic || n % 2 == 1), out, depth + 1); i = end + n
            } else { plain.append(c.toString().repeat(n)); i += n }
            continue
        }
        plain.append(c); i++
    }
    flush()
}

/** Where a run of exactly this mark stands next; -1 = nowhere. */
private fun closing(text: String, from: Int, mark: String): Int {
    var i = from
    while (i <= text.length - mark.length) {
        if (text[i] == '\\' && mark[0] != '`') { i += 2; continue }
        if (text[i] == mark[0]) {
            var n = 1; while (i + n < text.length && text[i + n] == mark[0]) n++
            if (n == mark.length) return i
            // `**x *y***`: the inner one closes first.
            if (n == 3 && mark.length < 3 && mark[0] != '`') return i + 3 - mark.length
            i += n
        } else i++
    }
    return -1
}

/** The words alone, for one line. */
fun plain(text: String): String = read(text).joinToString(" ") { words(it) }.replace(Regex("\\s+"), " ").trim()
private fun words(block: Block): String = when (block) {
    is Block.Text -> block.words.joinToString("") { it.text }
    is Block.Item -> block.words.joinToString("") { it.text }
    is Block.Quote -> block.blocks.joinToString(" ", transform = ::words)
    is Block.Code -> block.text
    is Block.Table -> block.rows.joinToString(" ") { row -> row.joinToString(" ") { cell -> cell.joinToString("") { it.text } } }
    Block.Rule -> ""
}

private val named = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "nbsp" to "\u00a0", "hellip" to "…", "rarr" to "→")

/** The sentence of an event, which the CRM words itself as HTML, as plain text. */
fun sentence(html: String): String = html.replace(Regex("<[^>]*>"), "").replace(Regex("&(#x?[0-9a-fA-F]{1,6}|[a-z]+);")) { m ->
    val name = m.groupValues[1]
    val code = if (name.startsWith("#x")) name.drop(2).toIntOrNull(16) else if (name.startsWith("#")) name.drop(1).toIntOrNull() else null
    if (code != null && code in 1..0xffff) code.toChar().toString() else named[name] ?: m.value
}.trim()
