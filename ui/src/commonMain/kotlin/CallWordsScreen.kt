package im.savy.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import im.savy.app.Space
import im.savy.app.calls.Read
import im.savy.app.calls.Sentence
import im.savy.app.calls.TeamCall
import im.savy.app.calls.Transcript
import im.savy.app.calls.Unwritten
import im.savy.app.words.bare
import im.savy.app.words.sentence
import io.ktor.client.request.get
import kotlin.math.min
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The same person after a shorter pause: one name over their sentences. */
private const val GOES_ON_MS = 30_000

private sealed interface Row1 { val at: Long
    data class Said(val s: Sentence, val headed: Boolean) : Row1 { override val at get() = s.from }
    data class Off(val o: Unwritten) : Row1 { override val at get() = o.from }
}
private fun rows(r: Read): List<Row1> {
    val all = (r.said.map { Row1.Said(it, true) } + r.off.map { Row1.Off(it) }).sortedBy { it.at }; var last: Sentence? = null
    return all.map { x -> if (x !is Row1.Said) { last = null; x } else { val b = last; last = x.s; x.copy(headed = b == null || b.by != x.s.by || x.s.from - b.to >= GOES_ON_MS) } }
}

/** Keeps what is read as new as the call is known, while it is on a screen that is seen. */
@Composable
private fun follows(space: Space, call: TeamCall?, id: Int): Transcript {
    val text = remember(space, id) { Transcript(space.site, space.chat, id) }; val bell by produceState(0, space, call?.room) { space.rings.rang.collect { if (it == call?.room || it == 0) { delay(3_000); value++ } } }
    val seen = LocalSeen.current
    LaunchedEffect(text, call?.text, call?.writing?.size, call?.state, bell, seen) { if (call != null && seen) text.follow(call, told = true) }
    return text
}

/** What is said while the call runs: the end stays in sight until the reader scrolls up. */
@Composable
fun CallTalk(space: Space, call: TeamCall, modifier: Modifier) {
    val w = LocalWords.current.calls; val read by follows(space, call, call.id).state.collectAsState(); val rows = remember(read) { rows(read).asReversed() }; val at = rememberLazyListState(); val scope = rememberCoroutineScope()
    val below by remember { derivedStateOf { at.firstVisibleItemIndex > 1 } }; LaunchedEffect(rows.size) { if (!below) at.scrollToItem(0) }
    Box(modifier.fillMaxWidth()) {
        if (rows.none { it is Row1.Said }) Text(read.broken?.ifEmpty { LocalWords.current.noAnswerNow } ?: if (read.ready) w.wordsHere else w.loading, Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        LazyColumn(Modifier.fillMaxSize().testTag("words"), at, PaddingValues(16.dp, 8.dp), reverseLayout = true) { items(rows) { Told(space, it, call.lead, emptyList(), false, null) {} } }
        if (below) SmallFloatingActionButton({ scope.launch { at.animateScrollToItem(0) } }, Modifier.align(Alignment.BottomEnd).padding(12.dp).size(48.dp).semantics { contentDescription = w.newest }, shape = CircleShape) { Sign(Signs.down) }
    }
}

/** One line: who said it and when, what; one's own can be corrected. */
@Composable
private fun Told(space: Space, row: Row1, lead: Long, found: List<String>, lit: Boolean, fix: ((Sentence) -> Unit)?, edits: Boolean = false, form: @Composable (Sentence) -> Unit) {
    val words = LocalWords.current; val w = words.calls; val colours = MaterialTheme.colorScheme; val people = space.chat.list.collectAsState().value.people; val me = space.now.value.about.person.id
    fun name(id: Int) = if (id == me) w.you else people[id]?.name?.ifEmpty { null } ?: words.somebody
    fun time(ms: Long) = ticks(((ms - lead) / 1000).toInt().coerceAtLeast(0))
    if (row is Row1.Off) { Text("🚫 " + (row.o.to?.let { w.offBetween(time(row.o.from), time(it), name(row.o.by)) } ?: w.offFrom(time(row.o.from), name(row.o.by))), Modifier.fillMaxWidth().padding(vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant); return }
    val s = (row as Row1.Said).s; val ground by animateColorAsState(if (lit) colours.primaryContainer else colours.primaryContainer.copy(alpha = 0f))
    Row(Modifier.fillMaxWidth().background(ground, RoundedCornerShape(12.dp)).padding(start = 4.dp, top = if (row.headed) 10.dp else 2.dp, bottom = 2.dp), Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(34.dp)) { if (row.headed) Face(people[s.by]?.name.orEmpty(), s.by, 32.dp, photo = people[s.by]?.avatar.orEmpty()) }
        Column(Modifier.weight(1f)) {
            if (row.headed) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Text(name(s.by), Modifier.weight(1f, false), style = MaterialTheme.typography.titleSmall); Text(time(s.from), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
            val text = if (s.out) AnnotatedString(w.takenOut) else remember(s.text, found, colours) { marked(s.text, found, SpanStyle(background = colours.primary.copy(alpha = 0.25f), fontWeight = FontWeight.SemiBold)) }
            if (!edits) Text(text, style = MaterialTheme.typography.bodyLarge, fontStyle = if (s.out) FontStyle.Italic else null, color = if (s.out) colours.onSurfaceVariant else colours.onSurface)
            if (s.changed && !s.out && !edits) Text(w.changed, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
            form(s)
        }
        if (fix != null && s.can && !edits) Tap(Signs.edit, w.correct, Modifier.testTag("fix-${s.id}"), colours.onSurfaceVariant, 18.dp) { fix(s) }
    }
}

private fun marked(text: String, words: List<String>, look: SpanStyle) = buildAnnotatedString {
    append(text); val plain = bare(text)
    for (one in words) { var i = plain.indexOf(one); while (i >= 0 && one.isNotEmpty()) { addStyle(look, i, i + one.length); i = plain.indexOf(one, i + one.length) } }
}

/** The transcript of a call that is over, or runs without me: searched, and one's own sentences corrected or taken out. [seek] = the sentence a search found, 0 = none. */
@Composable
fun CallWordsScreen(space: Space, room: Int, message: Int, id: Int, seek: Int, back: () -> Unit) {
    val words = LocalWords.current; val w = words.calls; val colours = MaterialTheme.colorScheme; val columns by space.chat.columns.collectAsState(); val running by space.rings.state.collectAsState(); val scope = rememberCoroutineScope()
    val had = columns.values.firstNotNullOfOrNull { c -> c.messages.firstOrNull { it.id == message && it.room == room }?.call }
    // Led here from a search the message may not be loaded: the call is asked for itself.
    val asked by produceState<TeamCall?>(null, id, had == null) { while (had == null && value == null) { value = space.rings.call(id); if (value == null) delay(5_000) } }
    val call = running.running.firstOrNull { it.id == id } ?: had ?: asked; val text = follows(space, call, id); val read by text.state.collectAsState()
    val rows = remember(read) { rows(read) }; val at = rememberLazyListState(); var q by rememberSaveable { mutableStateOf("") }; var hit by remember { mutableStateOf(0) }; var lit by remember { mutableStateOf(0) }
    val terms = remember(q) { bare(q).trim().takeIf { it.length > 1 }?.split(Regex("\\s+")).orEmpty() }; val hits = remember(read, q) { Transcript.find(read.said, q) }
    var form by rememberSaveable { mutableStateOf(0) }; var take by remember { mutableStateOf<Sentence?>(null) }; var why by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    suspend fun show(s: Int) { val line = rows.indexOfFirst { it is Row1.Said && it.s.id == s }; if (line >= 0) { lit = s; at.scrollToItem(line, -at.layoutInfo.viewportSize.height / 3) } }
    LaunchedEffect(q) { hit = 0; if (terms.isNotEmpty()) { delay(120); hits.firstOrNull()?.let { show(it.id) } } else lit = 0 }
    var sought by rememberSaveable { mutableStateOf(false) }; LaunchedEffect(rows, read.whole) { if (seek > 0 && !sought && rows.any { it is Row1.Said && it.s.id == seek }) { sought = true; withFrameNanos {}; show(seek) } }
    fun save(s: Sentence, now: String) { if (busy) return; if (now == s.text) { form = 0; space.drafts.remove("said/${s.id}"); return }; busy = true; scope.launch { val no = text.correct(s.id, now); busy = false; if (no == null) { form = 0; why = ""; space.drafts.remove("said/${s.id}") } else why = no.ifEmpty { w.failed } } }
    Page({ Bar(w.transcript, listOfNotNull(call?.title, call?.takeIf { it.over }?.let { length(it.seconds, w) }).joinToString(", "), back) }) {
        Column(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchField(q, w.find, Modifier.weight(1f)) { q = it }
                if (terms.isNotEmpty()) Text(if (hits.isEmpty()) w.noHit else w.hits(hit + 1, hits.size), Modifier.padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("hits"), style = MaterialTheme.typography.bodySmall)
                if (hits.size > 1) { fun step(by: Int) { hit = (hit + by + hits.size) % hits.size; scope.launch { show(hits[hit].id) } }
                    Tap(Signs.choose, w.previous, Modifier.rotate(180f)) { step(-1) }; Tap(Signs.choose, w.next, Modifier.testTag("next")) { step(1) } }
            }
            if (read.silent.isNotEmpty()) Text("🚫 " + w.silent(listed(read.silent.map { id -> space.chat.list.value.people[id]?.name ?: words.somebody }, w)), Modifier.padding(horizontal = 18.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
            if (read.broken != null) Row(Modifier.fillMaxWidth().background(warning()).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) { Text(read.broken!!.ifEmpty { words.noAnswerNow }, Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium); TextButton({ scope.launch { call?.let { text.follow(it, true) } } }) { Text(w.retry) } }
            if (rows.isEmpty()) { if (read.broken == null) Middle(if (read.ready) w.noWords else w.loading) }
            else LazyColumn(Modifier.weight(1f).fillMaxWidth().imePadding().testTag("words"), at, PaddingValues(12.dp, 8.dp)) {
                items(rows, { if (it is Row1.Said) "s${it.s.id}" else "o${it.at}" }) { row ->
                    Told(space, row, call?.lead ?: 0, terms, row is Row1.Said && row.s.id == lit, { form = it.id; why = "" }, row is Row1.Said && row.s.id == form) { s ->
                        if (form == s.id) Column(Modifier.padding(top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp)) {
                            var now by rememberSaveable(s.id) { mutableStateOf(space.drafts["said/${s.id}"] ?: s.text) }
                            OutlinedTextField(now, { now = it.take(4_000); space.drafts["said/${s.id}"] = now }, Modifier.fillMaxWidth().testTag("correct").semantics { contentDescription = w.correct }, isError = why.isNotEmpty(), supportingText = if (why.isEmpty()) null else ({ Text(why, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button({ save(s, now.trim()) }, Modifier.heightIn(min = 48.dp).testTag("save"), enabled = !busy && now.isNotBlank()) { Text(w.save) }
                                OutlinedButton({ form = 0; why = ""; space.drafts.remove("said/${s.id}") }, Modifier.heightIn(min = 48.dp)) { Text(w.cancel) }
                                if (!s.out) TextButton({ take = s }, Modifier.heightIn(min = 48.dp).testTag("takeout")) { Text(w.takeOut, color = colours.error) }
                            }
                        }
                    }
                }
            }
        }
    }
    take?.let { s -> AlertDialog({ take = null }, text = { Text(w.takeOutSure, style = MaterialTheme.typography.bodyLarge) }, confirmButton = { TextButton({ take = null; save(s, "") }, Modifier.testTag("sure")) { Text(w.takeOut, color = colours.error) } }, dismissButton = { TextButton({ take = null }) { Text(w.cancel) } }) }
}
