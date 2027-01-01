package im.savy.app.ui

import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.voice.Calling
import im.savy.app.voice.How
import im.savy.app.voice.Spot
import im.savy.app.Space
import im.savy.app.aichat.*
import im.savy.app.rooms.Person
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The way to the AI chats, under the rooms: how many work and how many wait for the person. */
@Composable
fun AiFootLine(savy: Savy, space: Space, open: () -> Unit) {
    val words = LocalWords.current; val a = words.aiChats; val colours = MaterialTheme.colorScheme; val foot by space.aiChats.foot.collectAsState(); val read by space.aiChats.seenTo.collectAsState(); val seen by savy.isSeen.collectAsState()
    LaunchedEffect(space, seen) { while (seen) { space.aiChats.look(); delay(if (space.aiChats.foot.value.chats.any { it.state == "works" }) 15_000 else 60_000) } }
    val works = foot.chats.count { it.state == "works" }; val waits = foot.chats.count { it.state == "asks" || it.state == "wrote" && read[it.id]?.let { to -> to < it.at } == true }
    val says = listOf(if (works > 0) a.works(works) else "", if (waits > 0) a.waits(waits) else "").filter { it.isNotEmpty() }.joinToString(" · ")
    HorizontalDivider(color = colours.outlineVariant)
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).heightIn(min = 54.dp).padding(horizontal = 20.dp, vertical = 6.dp).testTag("ai-chats"), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Sign(Signs.spark, 22.dp, colours.onPrimaryContainer); Text(a.chats, style = MaterialTheme.typography.titleSmall)
        Text(says, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (waits > 0) colours.onPrimaryContainer else colours.onSurfaceVariant, textAlign = TextAlign.End)
        if (waits > 0) Badge(true, 0)
    }
}

/** A line of a family: a chat [deep] below its first one, or, [chat] null, those [rest] at rest below [parent] as one. */
private class Under(val chat: AiChat?, val deep: Int, val parent: Int = 0, val rest: Int = 0)
private class Family(val chat: AiChat, val under: List<Under>)

/** Above this many chats below one, those at rest are one line, as in the browser. */
private const val FOLDS = 5

/** How a chat below another one stands: its own running answer first, then what the CRM says; '' = at rest and never answered. */
private fun stands(c: AiChat, known: Map<Int, Child>): String = when {
    c.works -> if (c.why == "background" || !c.flies) "waits_shell" else "working"
    c.waitsForWord -> "waits_approval"
    c.kind != "fork" && known[c.id]?.stands?.isNotEmpty() == true -> known.getValue(c.id).stands
    c.kind != "fork" && (c.below?.working ?: 0) > 0 -> "waits_sub_chats"
    else -> if (c.theirs) "done" else ""
}
internal enum class Dot { WORKS, WAITS, DONE, FAILED, STOPPED, NONE }
private fun dot(stands: String) = when (stands) {
    "working" -> Dot.WORKS; "waits_shell", "waits_sub_chats", "waits_approval", "waits_schedule", "waits_ai", "asks" -> Dot.WAITS
    "wrote_to_parent", "done" -> Dot.DONE; "gave_up", "silent", "error", "limit", "lost" -> Dot.FAILED; "stopped" -> Dot.STOPPED; else -> Dot.NONE
}

private fun families(rows: List<AiChat>, known: Map<Int, Child>, opened: Map<Int, Boolean>, whole: Boolean, new: (AiChat) -> Boolean): List<Family> {
    val ids = rows.associateBy { it.id }; val below = rows.filter { it.parent in ids }.groupBy { it.parent }; val moved = HashMap<Int, String>()
    fun newest(c: AiChat, deep: Int = 0): String = moved.getOrPut(c.id) { if (deep > 8) c.at else maxOf(c.at, below[c.id].orEmpty().maxOfOrNull { newest(it, deep + 1) }.orEmpty()) }
    fun rests(c: AiChat, deep: Int): Boolean = dot(stands(c, known)).let { it == Dot.DONE || it == Dot.STOPPED || it == Dot.NONE } && !new(c) && (deep > 8 || below[c.id].orEmpty().all { rests(it, deep + 1) })
    fun under(id: Int, deep: Int): List<Under> {
        if (deep > 8) return emptyList(); val kids = below[id].orEmpty().sortedByDescending { newest(it) }
        fun line(c: AiChat) = listOf(Under(c, deep)) + under(c.id, deep + 1)
        val folded = if (whole || kids.size <= FOLDS) emptyList() else kids.filter { rests(it, deep) }
        if (folded.size < 2) return kids.flatMap(::line)
        return (kids - folded.toSet()).flatMap(::line) + Under(null, deep, id, folded.size) + if (opened[id] == true) folded.flatMap(::line) else emptyList()
    }
    // A family stands where its newest chat puts it: one whose sub-chat works moves up.
    return rows.filter { it.parent !in ids }.map { Family(it, under(it.id, 1)) }.sortedByDescending { newest(it.chat) }
}

/** The person's AI chats of all projects and of none, as the page in the browser lists them. */
@Composable
fun AiListScreen(savy: Savy, space: Space, back: () -> Unit, chat: (Int) -> Unit, new: () -> Unit) {
    val words = LocalWords.current; val a = words.aiChats; val ai = space.aiChats; val list by ai.list.collectAsState(); val known by ai.known.collectAsState(); val offline by ai.offline.collectAsState(); val seen by savy.isSeen.collectAsState(); val read by ai.seenTo.collectAsState(); val people = space.chat.list.collectAsState().value.people
    var q by rememberSaveable { mutableStateOf("") }; var filter by rememberSaveable { mutableStateOf("") }; val scoped by ai.shows.collectAsState(); val project = scoped.project; val which = "$project $filter ${q.trim()}"; var found by remember { mutableStateOf(ai.kept(which)) }; var hits by remember { mutableStateOf<List<AiHit>>(emptyList()) }; var searching by remember { mutableStateOf(false) }
    val opened = remember { mutableStateMapOf<Int, Boolean>() }; val scope = rememberCoroutineScope(); var busy by remember { mutableStateOf(false) }; val at = rememberLazyListState()
    LaunchedEffect(seen) { while (seen) { ai.refresh(); ai.look(); delay(if (ai.list.value.chats.any { it.works }) 8_000 else 30_000) } }
    // What is typed asks the CRM: names first, then what was written.
    // Those that wait for the person stand before all others, of whatever project: the line under the rooms counts the same ones.
    val foot by ai.foot.collectAsState(); val waiting = foot.chats.filter { it.state == "asks" || it.state == "wrote" && read[it.id]?.let { to -> to < it.at } == true }; val working = foot.chats.filter { it.state == "works" }; val onlyWorks = filter == WORKS
    var picks by remember { mutableStateOf(false) }
    LaunchedEffect(q.trim(), filter, project, seen) {
        if (!seen) return@LaunchedEffect
        hits = emptyList(); if (onlyWorks || q.isBlank() && filter.isEmpty() && project == 0) { found = null; searching = false; return@LaunchedEffect }
        // What stood here of another project is not this one's.
        found = ai.kept(which); searching = true; if (q.isNotBlank()) delay(300)
        ai.find(q, filter, known = found?.chats.orEmpty().map { it.id }, project = project)?.let { now -> found = found?.let { ai.over(it, now) } ?: now; ai.keep(which, found) }
        if (q.isNotBlank()) hits = ai.hits(q, project).orEmpty(); searching = false
        // Who works there changes while one looks.
        while (true) { delay(if (found?.chats?.any { it.works } == true) 8_000 else 30_000); ai.find(q, filter, known = found?.chats.orEmpty().map { it.id }, project = project)?.let { now -> found = found?.let { ai.over(it, now) } ?: now; ai.keep(which, found) } }
    }
    val asks = q.isNotBlank() || filter.isNotEmpty() || project != 0; val rows = if (asks) found?.chats.orEmpty() else list.chats
    val known2 by ai.below.collectAsState(); LaunchedEffect(rows, seen) { if (seen) ai.standings(rows) }
    val folds = opened.toMap(); val all = remember(rows, known2, folds, q.isNotBlank(), read) { families(rows, known2, folds, q.isNotBlank()) { ai.isNew(it, read) } }; val next = if (asks) found?.meta?.next.orEmpty() else list.meta.next
    Page({ Bar(a.chats, back = back, end = { Tap(Signs.add, a.new, Modifier.testTag("ai-new")) { new() } }) }) {
        if (offline) Line(words.offline, Signs.alone)
        if (!known) { Middle(if (offline) "" else words.loading); return@Page }
        LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("ai-list"), at, PaddingValues(top = 6.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 12.dp)) {
            item("scope") { Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable(role = Role.DropdownList) { picks = true }.heightIn(min = 48.dp).padding(horizontal = 14.dp).testTag("ai-scope"), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Sign(if (project == NONE) Signs.talk else Signs.folder, 20.dp, MaterialTheme.colorScheme.onSurfaceVariant)
                Text(when (project) { 0 -> a.allProjects; NONE -> a.noProject; else -> scoped.name }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Sign(Signs.choose, 20.dp, MaterialTheme.colorScheme.onSurfaceVariant)
            } }
            item("search") { SearchField(q, a.search, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) { q = it } }
            item("filters") { Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) { if (working.isNotEmpty() || onlyWorks) Filter(a.working, working.size, onlyWorks, "ai-works") { filter = if (onlyWorks) "" else WORKS }; for ((id, said) in listOf("" to a.all, "mine" to a.mine, "shared" to a.shared, "private" to a.private)) Filter(said, 0, filter == id, "ai-" + id.ifEmpty { "all" }) { filter = if (filter == id) "" else id } } }
            if (waiting.isNotEmpty() && q.isBlank() && filter.isEmpty()) { item("w") { Heading(a.waits(waiting.size)) }; items(waiting, { "w${it.id}" }) { one -> ShortRow(one, if (one.state == "asks") a.brief.getValue("asks") else a.brief.getValue("wrote_to_parent"), Dot.WAITS, words) { chat(one.id) } }; item("w-") { HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant) } }
            if (onlyWorks) items(working.filter { matches(it.title, q) }, { "b${it.id}" }) { one -> ShortRow(one, "", Dot.WORKS, words) { chat(one.id) } }
            else for (f in all) {
                item("c${f.chat.id}") { ChatRow(space, f.chat, people, ai.isNew(f.chat, read)) { chat(f.chat.id) } }
                items(f.under, { if (it.chat != null) "c${it.chat.id}" else "r${it.parent}" }) { u ->
                    if (u.chat != null) SubRow(u.chat, u.deep, stands(u.chat, known2), ai.isNew(u.chat, read)) { chat(u.chat.id) }
                    else RestRow(a.rest(u.rest), u.deep, opened[u.parent] == true) { opened[u.parent] = opened[u.parent] != true }
                }
            }
            if (next.isNotEmpty() && !onlyWorks) item("more") { TextButton({ if (!busy) { busy = true; scope.launch { if (!asks) ai.more() else { val was = found; ai.find(q, filter, next, project = project)?.let { p -> if (found === was) found = AiList(was?.chats.orEmpty() + p.chats.filter { c -> was?.chats.orEmpty().none { it.id == c.id } }, p.meta).also { ai.keep(which, it) } } }; busy = false } } }, Modifier.fillMaxWidth()) { Text(words.rooms.more) } }
            if (hits.isNotEmpty()) { item("h") { Heading(a.said) }; items(hits, { "m${it.message}" }) { h -> HitLine(h, words) { chat(h.chat) } } }
            if (if (onlyWorks) working.none { matches(it.title, q) } else rows.isEmpty() && hits.isEmpty()) item("none") { Text(if (searching) words.loading else if (offline) words.noAnswerNow else if (asks) a.nothing else a.none, Modifier.fillMaxWidth().padding(32.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
        }
    }
    val alone = space.now.collectAsState().value.about.features.aiAlone
    // Chats without a project were taken away meanwhile.
    LaunchedEffect(alone, project) { if (!alone && project == NONE) ai.choose(AiScope()) }
    if (picks) Choose(space, a.which, projects = true, people = false, first = listOf(Triple(Signs.folder, a.allProjects) { ai.choose(AiScope()); picks = false }) + (if (alone) listOf(Triple(Signs.talk, a.noProject) { ai.choose(AiScope(NONE)); picks = false }) else emptyList()), close = { picks = false }) { _, p -> if (p != null) ai.choose(AiScope(p.id, p.title)); picks = false }
}

@Composable
private fun HitLine(h: AiHit, words: Words, open: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 8.dp).testTag("ai-hit")) {
    Text(h.snippet, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(listOf(h.title.ifEmpty { words.aiChats.chat(h.chat) }, short(utc(h.at), words)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ChatRow(space: Space, c: AiChat, people: Map<Int, Person>, new: Boolean, open: () -> Unit) {
    val words = LocalWords.current; val a = words.aiChats; val colours = MaterialTheme.colorScheme; val who = people[c.agent]; val title = c.title.ifEmpty { a.chat(c.id) }; val under = (c.below?.working ?: 0) > 0
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 9.dp).testTag("ai-chat"), verticalAlignment = Alignment.CenterVertically) {
        Face(who?.name.orEmpty().ifEmpty { "AI" }, c.agent, 50.dp, photo = who?.avatar.orEmpty())
        Column(Modifier.weight(1f).padding(start = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).padding(end = 10.dp), style = MaterialTheme.typography.titleMedium, fontWeight = if (new) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(short(utc(c.at), words), style = MaterialTheme.typography.bodySmall, color = if (new) colours.onPrimaryContainer else colours.onSurfaceVariant, maxLines = 1)
            }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(im.savy.app.words.plain(c.preview), style = MaterialTheme.typography.bodyMedium, color = if (new) colours.onSurface else colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(if (c.alone) a.noProject else c.projectName, if (c.mine) "" else c.by).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // Itself, or only something below it, as in the browser.
                if (c.works || under) Pill((if (c.works) "" else "↳ ") + a.working, Dot.WORKS) else if (c.waitsForWord) Pill(a.brief.getValue("waits_approval"), Dot.WAITS)
                Badge(new, 0)
            }
        }
    }
}

/** At work and waiting are the browser's amber: one moves, one is a ring. */
@Composable
internal fun ink(d: Dot): Color { val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return when (d) { Dot.WORKS, Dot.WAITS -> if (dark) Color(0xFFF5B942) else Color(0xFFB45309); Dot.DONE -> if (dark) Color(0xFF4ADE80) else Color(0xFF15803D); Dot.FAILED -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.outline }
}

/** The state of a chat, as the browser draws it: what works breathes, what waits is a ring, what was stopped a square, an end has a halo. */
@Composable
private fun Mark(d: Dot) {
    val ink = ink(d); val beat = if (d == Dot.WORKS) rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(1_600, easing = LinearEasing))) else null
    Box(Modifier.size(18.dp).drawBehind {
        beat?.value?.let { drawCircle(ink, (5 + 4 * it).dp.toPx(), alpha = 0.5f * (1 - it)) }
        when (d) {
            Dot.NONE -> drawCircle(ink, 4.dp.toPx(), alpha = 0.5f)
            Dot.WAITS -> drawCircle(ink, 4.dp.toPx(), style = Stroke(2.5.dp.toPx()))
            Dot.STOPPED -> 4.5.dp.toPx().let { r -> drawRoundRect(ink, Offset(center.x - r, center.y - r), Size(2 * r, 2 * r), CornerRadius(2.dp.toPx())) }
            else -> { if (d != Dot.WORKS) drawCircle(ink, 8.dp.toPx(), alpha = 0.2f); drawCircle(ink, 5.dp.toPx()) }
        }
    })
}

@Composable
private fun Pill(said: String, d: Dot) = Row(Modifier.padding(start = 8.dp).clip(CircleShape).background(ink(d).copy(alpha = 0.13f)).padding(start = 5.dp, end = 10.dp, top = 3.dp, bottom = 3.dp).testTag("ai-pill"), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) { Mark(d); Text(said, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1) }

private const val WORKS = "works"

/** A chat the line under the rooms counts: its name, what is with it, and when. */
@Composable
private fun ShortRow(c: AiShort, why: String, d: Dot, words: Words, open: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 4.dp).testTag("ai-short"), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Mark(d); Text(c.title.ifEmpty { words.aiChats.chat(c.id) }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(why.ifEmpty { short(utc(c.at), words) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
}

/** Where a chat below another one stands: further in with each step down, never so far that no name fits. */
private fun Modifier.below(deep: Int) = fillMaxWidth().padding(start = (28 + 14 * (minOf(deep, 4) - 1)).dp, end = 12.dp, top = 2.dp, bottom = 2.dp)

/** A chat under another one: one low pill, as in the browser: what it is, its name, a word where the mark is not enough, and the mark. */
@Composable
private fun SubRow(c: AiChat, deep: Int, stands: String, new: Boolean, open: () -> Unit) {
    val a = LocalWords.current.aiChats; val colours = MaterialTheme.colorScheme; val title = c.title.ifEmpty { a.subChat(c.id) }; val dot = dot(stands)
    val kind = if (c.kind == "fork") "🌿" to a.fork else if (c.reports == false) (if (c.kind == "peer") "⇄" to a.relay else "🔕" to a.quiet) else null
    val said = listOf(title, a.ends[stands] ?: a.brief[stands] ?: if (stands == "done") a.done else "", kind?.second.orEmpty(), if (new) LocalWords.current.unread else "").filter { it.isNotEmpty() }.joinToString(", ")
    Row(Modifier.below(deep).clip(CircleShape).background(colours.onSurface.copy(alpha = 0.06f)).clickable(role = Role.Button, onClick = open).heightIn(min = 44.dp).padding(start = 16.dp, end = 12.dp).testTag("ai-sub").clearAndSetSemantics { contentDescription = said; role = Role.Button; onClick { open(); true } }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (new) Box(Modifier.size(8.dp).clip(CircleShape).background(colours.primary))
        if (kind != null) Text(kind.first, style = MaterialTheme.typography.labelMedium, color = colours.onSurfaceVariant)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = if (new) FontWeight.SemiBold else FontWeight.Medium, color = if (new) colours.onSurface else colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        a.brief[stands]?.let { Text(it, Modifier.widthIn(max = 130.dp), style = MaterialTheme.typography.labelMedium, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Mark(dot)
    }
}

/** Those at rest, as one line: no chat, so no pill. */
@Composable
private fun RestRow(said: String, deep: Int, open: Boolean, press: () -> Unit) { val colours = MaterialTheme.colorScheme
    Row(Modifier.below(deep).clip(CircleShape).clickable(role = Role.Button, onClick = press).heightIn(min = 44.dp).padding(start = 16.dp, end = 12.dp).testTag("ai-rest"), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Text(said, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant); Box(Modifier.graphicsLayer { rotationZ = if (open) 180f else 0f }) { Sign(Signs.choose, 18.dp, colours.onSurfaceVariant) }
    }
}

/** A new chat: with whom, in a project or in none; its first message makes it, or a call begun here. */
@Composable
fun AiNewScreen(savy: Savy, space: Space, back: () -> Unit, made: (Int) -> Unit) {
    val words = LocalWords.current; val a = words.aiChats; val colours = MaterialTheme.colorScheme; val people = space.chat.list.collectAsState().value.people; val me = space.now.collectAsState().value.about.person.id
    val scoped = space.aiChats.shows.value; var project by rememberSaveable { mutableIntStateOf(maxOf(0, scoped.project)) }; var projectName by rememberSaveable { mutableStateOf(scoped.name) }; var asks by remember { mutableStateOf(false) }; var with by rememberSaveable { mutableStateOf("") }; var name by rememberSaveable { mutableStateOf("") }
    var all by remember { mutableStateOf<List<Colleague>?>(null) }; var lost by remember { mutableStateOf(false) }; var turn by remember { mutableIntStateOf(0) }; var busy by remember { mutableStateOf(false) }; val offline by space.aiChats.offline.collectAsState()
    val alone = space.now.collectAsState().value.about.features.aiAlone
    fun key(c: Colleague) = "${c.agent}/${c.slug}"
    LaunchedEffect(project, turn, offline, alone) {
        all = null; lost = false; if (project == 0 && !alone) return@LaunchedEffect; val got = space.aiChats.colleagues(project); all = got; lost = got == null
        // The one the CRM would take; whom the person chose stays where they work there too.
        if (got != null && got.none { key(it) == with }) with = (got.firstOrNull { it.chosen } ?: got.firstOrNull { it.first }.takeIf { got.count { c -> c.first } == 1 } ?: got.singleOrNull())?.let(::key).orEmpty()
    }
    var done by remember { mutableIntStateOf(0) }; LaunchedEffect(done) { if (done > 0) made(done) }
    val call = LocalCall.current; val c = call?.state?.collectAsState()?.value ?: Calling(); val boot by space.talks.boot.collectAsState(); val others = LocalPhoning.current?.state?.collectAsState()?.value?.on == true
    var which by remember { mutableStateOf(false) }; var way by rememberSaveable { mutableStateOf(true) }; LaunchedEffect(Unit) { if (call != null) space.talks.look() }
    val density = LocalDensity.current; val low = WindowInsets.ime.getBottom(density).let { it > 0 && with(density) { (LocalWindowInfo.current.containerSize.height - it).toDp() } < 320.dp }; val chosen = all?.firstOrNull { key(it) == with }
    // root -1: a refusal here stands on no other page that asks for the same colleague.
    val spot = Spot(space.now.value.address, 0, -1, with = chosen?.agent ?: 0); val phoning = LocalPhoning.current; val say = LocalToasts.current; var stays by remember { mutableStateOf(true) }; DisposableEffect(Unit) { onDispose { stays = false } }
    // The microphone first: without it no chat is made.
    val dial = micAsk { may -> if (call != null && chosen != null && !busy) { val how = How.Beside(chosen.name, way); if (!may) call.refused(space.talks, spot, how) else {
        busy = true; space.chat.scoped {
            // A call that runs here or on another device would take the place of this one, and the chat would stay empty.
            space.talks.look(); val runs = call.state.value.on || phoning?.state?.value?.on == true || space.talks.boot.value?.live != null
            if (runs) say.say(words.talk.says.getValue("running").let { (lead, more) -> "$lead $more" })
            val id = if (runs || !stays) null else space.aiChats.begin(project, chosen, name)
            if (id == null) busy = false else { if (stays) call.begin(space.talks, Spot(spot.company, 0, 0, id), how); done = id }
        }
    } } }
    Page({ Bar(a.new, chosen?.name.orEmpty(), back) }, low) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("ai-whom"), contentPadding = PaddingValues(top = 10.dp, bottom = 10.dp)) {
            item("project") { Way(Signs.folder, if (project > 0) projectName else if (alone) a.noProject else a.choose, if (project == 0 && alone) a.alone else words.rooms.project) { asks = true } }
            item("name") { OutlinedTextField(name, { name = it.take(120) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).testTag("ai-name"), label = { Text(a.name) }, singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) }
            item("who") { Heading(a.withWhom) }
            val now = all
            if (project == 0 && !alone) item("first") { Text(a.chooseFirst, Modifier.padding(24.dp), color = colours.onSurfaceVariant) }
            else if (now == null) item("wait") { if (lost) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Text(words.noAnswerNow, Modifier.padding(16.dp)); TextButton({ turn++ }) { Text(words.again) } } else Text(words.loading, Modifier.padding(24.dp), color = colours.onSurfaceVariant) }
            else if (now.isEmpty()) item("nobody") { Text(if (project > 0) a.nobodyHere else a.nobody, Modifier.padding(24.dp), color = colours.onSurfaceVariant) }
            items(now.orEmpty().distinctBy(::key), { key(it) }) { c ->
                Row(Modifier.fillMaxWidth().selectable(key(c) == with, role = Role.RadioButton) { with = key(c) }.heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 6.dp).testTag("ai-colleague"), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                    Face(c.name, c.agent, 42.dp, photo = people[c.agent]?.avatar.orEmpty())
                    Column(Modifier.weight(1f)) { Text(c.name, style = MaterialTheme.typography.bodyLarge); c.description.ifEmpty { if (project == 0) c.home?.title.orEmpty() else "" }.takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
                    RadioButton(key(c) == with, null)
                }
            }
        }
        if (chosen != null) Composer(space, 0, 0, low, emptyList(), AI_NEW, busy, keeps = true,
            voice = if (call == null || boot == null || others) null else Voice(!busy, if (c.on) words.talk.toCall else words.talk.talkWith(chosen.name)) { if (c.on) savy.toCall() else which = true },
            note = if (call != null && c.spot == spot && c.view.isNotEmpty()) ({ CallNote(call, c, allow = dial) }) else null) { text, files, _ ->
            busy = true
            // It goes on when the page is left: a chat that was made is not left without its message.
            space.chat.scoped {
                val id = space.aiChats.begin(project, chosen, name)
                if (id == null) { space.attached.add(AI_NEW, files); busy = false } else { space.aiChats.send(id, text, files); space.drafts.remove(AI_NEW); done = id }
            }
        }
    }
    if (which && chosen != null) WhichWay(space, chosen.name, both = true, overheard = false, { which = false }) { direct -> which = false; way = direct; dial() }
    if (asks) Choose(space, words.rooms.project, projects = true, people = false, none = project > 0 && alone, close = { asks = false }) { _, p -> project = p?.id ?: 0; projectName = p?.title.orEmpty(); asks = false }
}

/** Where the words of a chat not made yet wait. */
const val AI_NEW = "ai-new"
