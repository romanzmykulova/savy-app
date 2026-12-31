package im.savy.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import im.savy.app.Space
import im.savy.app.rooms.Job
import im.savy.app.rooms.Message
import im.savy.app.rooms.Person
import im.savy.app.rooms.Reaction
import im.savy.app.rooms.Room
import im.savy.app.rooms.Unsent
import im.savy.app.ui.LocalWords
import im.savy.app.voice.TalkOf
import im.savy.app.words.local
import im.savy.app.words.read
import im.savy.app.words.said
import im.savy.app.words.sentence
import io.ktor.websocket.close
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.put

@Composable
fun Event(said: String) = Text(said, Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

/** One's own talks with AI colleagues that began at this message. */
@Composable
fun TalksUnder(t: Talk, message: Int) { val w = LocalWords.current.talk; val colours = MaterialTheme.colorScheme
    for (one in t.talks(message)) Under(Signs.wave, if (one.live) w.with(one.name) else w.yours(one.name), if (one.live) "" else w.minutes(maxOf(1, (one.seconds + 30) / 60)) + " · " + w.onlyYou, Modifier.testTag("talk"), if (one.live) colours.primary else colours.onSurfaceVariant) { t.talk(one.id) }
}

@Composable
fun Day(said: String) = Box(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), Alignment.Center) {
    Text(said, Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 14.dp, vertical = 5.dp).semantics { heading() }, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What one person says in a row hangs together: the corners towards it are small. */
internal fun bubble(mine: Boolean, headed: Boolean, ends: Boolean): Shape {
    val far = 19.dp; val near = 6.dp
    return if (mine) RoundedCornerShape(far, if (headed) far else near, if (ends) far else near, far) else RoundedCornerShape(if (headed) far else near, far, far, if (ends) far else near)
}

/** What a message needs to know of the column it stands in. [thread] null = this is a thread already; [bare] = there is room for the words alone; [go] leads to a room, a thread in it and a message of either. */
class Talk(
    val space: Space, val people: Map<Int, Person>, val me: Int, val room: Room?, val root: Int, val thread: ((Int) -> Unit)?, val ask: (Message) -> Unit,
    val go: (Int, Int, Int) -> Unit, val opened: MutableMap<Int, Boolean>, val bare: Boolean, /** One's own talks that stand under a message, and the way into one. */ val talks: (Int) -> List<TalkOf>, val talk: (Int) -> Unit, val page: (String) -> Unit, val messages: () -> List<Message>,
) {
    /** May one put a sign there. */
    val reacts = room?.can?.write == true && room.inside
    fun name(id: Int, words: Words) = people[id]?.name.orEmpty().ifEmpty { words.somebody }
    fun photo(id: Int) = people[id]?.avatar.orEmpty()
}

@Composable
fun Said(t: Talk, m: Message, headed: Boolean, ends: Boolean, lit: Boolean, notes: List<String>) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme; val replies = m.replies?.count ?: 0
    val mine = m.author == t.me && !m.byAi; val name = t.name(m.author, words)
    val thread = t.thread?.let { open -> { open(if (m.root > 0) m.root else m.id) } }
    val glow by animateColorAsState(if (lit) colours.primaryContainer else colours.primaryContainer.copy(alpha = 0f), tween(500))
    Row(Modifier.fillMaxWidth().drawBehind { if (glow.alpha > 0f) drawRoundRect(glow, cornerRadius = CornerRadius(16.dp.toPx())) }.padding(top = if (headed) 12.dp else 2.dp), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        if (!mine) Box(Modifier.width(45.dp)) { if (headed) Face(name, m.author, 36.dp, photo = t.photo(m.author)) }
        Column(Modifier.weight(1f, false).widthIn(max = 560.dp).padding(start = if (mine) 48.dp else 0.dp, end = if (mine) 0.dp else 24.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            if (headed) Row(Modifier.padding(bottom = if (m.byAi && !m.deleted) 1.dp else 4.dp, start = 2.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!mine) Text(name, Modifier.weight(1f, false), style = MaterialTheme.typography.titleSmall)
                if (!mine && m.byAi) AiSign(Modifier.padding(start = 6.dp))
                local(m.at)?.let { Text(clock(it), Modifier.padding(start = if (mine) 0.dp else 8.dp), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
            }
            // With whose access an AI colleague spoke, or when it does by itself.
            if (headed && !m.deleted && m.byAi) (m.routine?.let { rhythm(it.weekdays, it.at, words.rooms) } ?: if (m.whose > 0) words.rooms.access(t.name(m.whose, words)) else if (m.unasked) words.rooms.unasked else "").takeIf { it.isNotEmpty() }?.let { said ->
                Row(Modifier.padding(start = 2.dp, bottom = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { if (m.routine != null) Sign(Signs.repeat, 14.dp, colours.onSurfaceVariant); Text(said, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
            }
            // What it belongs to: the job it brings a word of, or in the room the message it answers.
            val about = m.about; val answers = if (about == null && m.root > 0 && t.root == 0 && !m.deleted) t.messages().firstOrNull { it.id == m.root } else null
            if (about != null) From(about.title) { if (t.messages().any { it.id == about.message }) t.go(m.room, t.root, about.message) else t.go(m.room, if (m.root > 0) m.root else about.message, about.message) }
            else if (m.root > 0 && t.root == 0 && !m.deleted) From(words.rooms.answersTo(answers?.let { gist(it) }?.ifEmpty { null } ?: words.rooms.inThread)) { t.go(m.room, m.root, m.id) }
            if (m.deleted) Text(words.deleted, Modifier.clip(bubble(mine, headed, ends)).border(1.dp, colours.outlineVariant, bubble(mine, headed, ends)).padding(horizontal = 14.dp, vertical = 9.dp), style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = colours.onSurfaceVariant)
            else {
                // A tap leads into the thread, a long press asks what to do; in the thread itself both ask.
                val press = Modifier.pressed(words, thread, { t.ask(m) }).testTag("said")
                if (m.call != null) CallCard(t, m) { call, at -> t.page("words/${m.room}/${m.id}/$call/$at") }
                else if (m.md.isNotEmpty()) Bubble(mine, bubble(mine, headed, ends), press) { Read(remember(m.id, m.seq, m.md) { read(m.text) }, t.me) }
                m.files.forEach { Filed(t.space, it) }
                val uri = LocalUriHandler.current
                for (task in m.tasks) Under(Signs.task, task.title.ifEmpty { words.rooms.task }, task.status, Modifier.semantics { contentDescription = "${words.rooms.task}: ${task.title}, ${task.status}" }) { if (task.url.startsWith("${t.space.site.address}/")) uri.openUri(task.url) }
                for (job in m.jobs) JobUnder(t, m, job)
                if (notes.isNotEmpty()) Column(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                    notes.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = colours.onSurface) }
                    Text(words.rooms.onlyYou, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
                }
            }
            TalksUnder(t, m.id)
            if (!t.bare && (!m.deleted || replies > 0)) Foot(t, m, mine, thread)
        }
    }
}

@Composable
fun AiSign(modifier: Modifier = Modifier) = Text("AI", modifier.clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 5.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)

/** What a message says; of a call the CRM's own sentence. */
val Message.text get() = if (call == null) md else sentence(html)

/** The words of a message in one line; without any, the names of its files. */
fun gist(m: Message): String = (if (m.md.isEmpty()) sentence(m.html.replace(Regex("</(?:td|th|p|li|pre|h[1-6]|div)>|<br[^>]*>"), " ")) else im.savy.app.words.plain(m.text)).replace(Regex("\\s+"), " ").trim().take(200).ifEmpty { m.files.joinToString(", ") { it.name } }

fun ahead(at: String) = runCatching { kotlin.time.Instant.parse(at) > kotlin.time.Clock.System.now() }.getOrDefault(false)

/** "14:05" of today, else the day before it. */
fun moment(at: String, words: Words): String {
    val then = local(at) ?: return ""; val today = local(kotlin.time.Clock.System.now().toString())!!.date
    return if (then.date == today) clock(then) else words.date(then.date.day, then.date.month.ordinal + 1, if (then.date.year == today.year) 0 else then.date.year) + " " + clock(then)
}

@Composable
private fun From(said: String, press: () -> Unit) = Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = press).heightIn(min = LOW).padding(horizontal = 4.dp).testTag("from"), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    Sign(Signs.reply, 14.dp, MaterialTheme.colorScheme.onSurfaceVariant); Text(said, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Marked(sign: ImageVector, said: String, shown: String = "") = Row(Modifier.clearAndSetSemantics { contentDescription = said }, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
    Sign(sign, 15.dp, MaterialTheme.colorScheme.onPrimaryContainer); if (shown.isNotEmpty()) Text(shown, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A line that hangs under a message: what it is, and where it stands. */
@Composable
fun Under(sign: ImageVector, said: String, state: String, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, press: () -> Unit) {
    val colours = MaterialTheme.colorScheme; val shape = RoundedCornerShape(14.dp)
    Row(Modifier.padding(top = 4.dp).background(colours.background, shape).border(1.dp, colours.outlineVariant, shape).clip(shape).clickable(role = Role.Button, onClick = press).then(modifier).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 7.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Sign(sign, 20.dp, tint)
        Column(Modifier.weight(1f, false)) { Text(said, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis); if (state.isNotEmpty()) Text(state, style = MaterialTheme.typography.bodySmall, color = if (tint == colours.onSurfaceVariant) tint else colours.onSurface) }
    }
}

/** The work of an AI colleague under the message that asked for it: one line, and opened its steps and what can be done. */
@Composable
private fun JobUnder(t: Talk, m: Message, job: Job) {
    val words = LocalWords.current; val w = words.rooms; val colours = MaterialTheme.colorScheme; val open = t.opened[job.id] == true; val uri = LocalUriHandler.current; var sure by remember { mutableStateOf(false) }
    val (sign, tint) = when (job.state) { "asks" -> Signs.asks to colours.primary; "done" -> Signs.here to colours.onSurfaceVariant; "undone" -> Signs.off to colours.error; else -> Signs.waits to colours.onSurfaceVariant }
    val state = when (job.state) { "asks" -> if (job.whose == t.me) w.asksYou else w.asks; "done" -> w.jobDone; "undone" -> w.jobUndone; else -> if (job.all > 0) w.stepOf("${job.done}", "${job.all}") else w.works }
    Under(sign, "${t.name(job.agent, words)}: ${job.title}", state, Modifier.semantics { stateDescription = if (open) "" else w.details }.testTag("job"), tint) { t.opened[job.id] = !open }
    if (open) Column(Modifier.padding(start = 8.dp, top = 6.dp), Arrangement.spacedBy(6.dp)) {
        for (step in job.steps) Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp)) {
            val at = when (step.state) { "done" -> Signs.here; "failed" -> Signs.off; "now" -> Signs.waits; else -> null }
            Box(Modifier.size(18.dp), Alignment.Center) { if (at != null) Sign(at, 16.dp, if (step.state == "failed") colours.error else colours.onSurfaceVariant) else Box(Modifier.size(6.dp).clip(CircleShape).background(colours.outline)) }
            Column { Text(step.title, style = MaterialTheme.typography.bodyMedium, fontWeight = if (step.state == "now") FontWeight.SemiBold else null); step.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) } }
        }
        if (job.note.isNotEmpty()) Text(job.note, style = MaterialTheme.typography.bodyMedium)
        if (job.whose != t.me && job.whose > 0) Text(w.theirs(t.name(job.whose, words), t.name(job.agent, words)), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            val brought = t.messages().lastOrNull { it.about?.job == job.id && !it.deleted }
            if (brought != null && job.state != "works") TextButton({ t.go(m.room, t.root, brought.id) }) { Text(if (job.state == "asks") w.toQuestion else w.toResult) }
            if (job.can.retry) TextButton({
                val root = if (m.root > 0) m.root else m.id
                // A name in its title calls nobody.
                t.space.chat.send(m.room, root, "@[${t.name(job.agent, words)}](user:${job.agent}) " + w.retryText(job.title.replace(Regex("""@\[([^]\r\n]+)]\([^)\r\n]*\)"""), "$1"))); t.thread?.invoke(root)
            }) { Text(words.again) }
            if (job.url?.startsWith("${t.space.site.address}/") == true) TextButton({ uri.openUri(job.url!!) }) { Text(w.openChat) }
            if (job.can.stop) TextButton({ sure = true }) { Text(w.stop, color = colours.error) }
        }
    }
    if (sure) AlertDialog({ sure = false }, text = { Text(w.stopAsk(job.title), style = MaterialTheme.typography.bodyLarge) }, confirmButton = { TextButton({ sure = false; t.space.chat.acts.stop(m.room, job.id) }) { Text(w.stop, color = colours.error) } }, dismissButton = { TextButton({ sure = false }) { Text(words.cancel) } })
}

/** Under each message, small and quiet: the way into its thread, the signs people put there, and one to add another. Low as it is, a finger is heard around it (Compose hears 48 dp where nothing else is hit). */
@Composable
private fun Foot(t: Talk, m: Message, mine: Boolean, thread: (() -> Unit)?) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme; val replies = m.replies?.count ?: 0; val reacts = t.reacts && !m.deleted; var picks by remember { mutableStateOf(false) }
    val marked = !m.deleted && (m.edited || m.pinned != null || m.saved != null)
    if (thread == null && !reacts && m.reactions.isEmpty() && !marked) return
    FlowRow(Modifier.padding(horizontal = 2.dp), Arrangement.spacedBy(2.dp, if (mine) Alignment.End else Alignment.Start), itemVerticalAlignment = Alignment.CenterVertically) {
        if (thread != null) Row(Modifier.clip(CircleShape).clickable(role = Role.Button, onClickLabel = words.reply, onClick = thread).heightIn(min = LOW).padding(horizontal = 6.dp).testTag(if (replies > 0) "thread" else "reply"), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            val faces = m.replies?.faces.orEmpty().take(3)
            if (replies == 0 || faces.isEmpty()) Sign(Signs.reply, 15.dp, if (replies > 0) colours.onPrimaryContainer else colours.onSurfaceVariant)
            else Row(horizontalArrangement = Arrangement.spacedBy((-7).dp)) { faces.forEach { id -> Box(Modifier.clip(CircleShape).background(colours.background).padding(1.5.dp)) { Face(t.name(id, words), id, 20.dp, photo = t.photo(id)) } } }
            if (replies > 0) Text(words.replies(replies), style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), color = colours.onPrimaryContainer)
            else Text(if (m.root > 0) words.thread else words.answer, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
            if (replies > 0) m.replies?.lastAt?.let { Text(short(it, words), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
        }
        for (r in m.reactions) Reacted(r, reacts) { t.space.chat.acts.react(m, r.emoji, !r.me) }
        if (reacts) Box {
            Box(Modifier.size(40.dp, LOW).clip(CircleShape).clickable(role = Role.Button) { picks = true }.semantics { contentDescription = words.react }.testTag("react"), Alignment.Center) { Sign(Signs.smile, 17.dp, colours.onSurfaceVariant) }
            if (picks) Picks({ picks = false }) { picks = false; t.space.chat.acts.react(m, it, true) }
        }
        if (marked) Row(Modifier.heightIn(min = LOW).padding(horizontal = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (m.edited) Text(words.edited, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
            m.pinned?.let { Marked(Signs.pin, words.rooms.pinnedBy(t.name(it.by, words))) }
            m.saved?.let { val until = it.until?.takeIf(::ahead); Marked(Signs.mark, if (until == null) words.rooms.savedMark else words.rooms.savedUntil(moment(until, words)), until?.let { at -> moment(at, words) }.orEmpty()) }
        }
    }
}

private val LOW = 32.dp

@Composable
private fun Reacted(r: Reaction, may: Boolean, press: () -> Unit) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme
    Box(Modifier.heightIn(min = LOW).padding(vertical = 3.dp), Alignment.Center) {
        Row(Modifier.clip(CircleShape).background(if (r.me) colours.primaryContainer else colours.surfaceVariant).then(if (r.me) Modifier.border(1.dp, colours.primary, CircleShape) else Modifier)
            .then(if (may) Modifier.clickable(role = Role.Button, onClick = press) else Modifier).testTag("reaction").clearAndSetSemantics { contentDescription = words.reacted(r.emoji, r.count, r.me); if (may) { role = Role.Button; onClick { press(); true } } }
            .heightIn(min = 26.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Text(r.emoji, fontSize = 14.sp, lineHeight = 18.sp)
            Text("${r.count}", style = MaterialTheme.typography.labelMedium, color = if (r.me) colours.onPrimaryContainer else colours.onSurfaceVariant)
        }
    }
}

/** The signs to choose from: the CRM's own set (`crm-reactions.js`). */
val EMOJI = listOf("👍", "🎉", "❤️", "😄", "🙏", "👀", "🔥", "💪", "✅", "❌", "⚠️", "❓", "🚀", "💡", "🐛", "😅", "😍", "🤝", "👏", "🤔", "😢", "🙌", "⏳", "💯")

/** They open over the message, where the finger is. */
@Composable
private fun Picks(close: () -> Unit, chosen: (String) -> Unit) {
    val colours = MaterialTheme.colorScheme; val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val stands = remember(gap) { object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset(
            (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(gap, maxOf(gap, windowSize.width - popupContentSize.width - gap)),
            (anchorBounds.top - popupContentSize.height).let { if (it >= gap * 5) it else minOf(anchorBounds.bottom, windowSize.height - popupContentSize.height - gap) }.coerceAtLeast(gap))
    } }
    Popup(stands, close, PopupProperties(focusable = true)) {
        Surface(shape = RoundedCornerShape(22.dp), color = colours.background, contentColor = colours.onSurface, shadowElevation = 6.dp, border = BorderStroke(1.dp, colours.outlineVariant)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(6.dp).testTag("picks")) { EMOJI.chunked(6).forEach { row -> Row { row.forEach { Pick(it) { chosen(it) } } } } }
        }
    }
}

@Composable
fun Pick(emoji: String, size: Dp = 48.dp, press: () -> Unit) = Box(Modifier.size(size).clip(CircleShape).clickable(role = Role.Button, onClick = press), Alignment.Center) { Text(emoji, fontSize = with(LocalDensity.current) { (size * 0.5f).toSp() }, lineHeight = with(LocalDensity.current) { (size * 0.6f).toSp() }) }

/** A long press is seen before anything in the bubble hears of it: held, a link offers what every message does, and opens nothing. */
@Composable
private fun Modifier.pressed(words: Words, thread: (() -> Unit)?, ask: () -> Unit): Modifier {
    val feel = LocalHapticFeedback.current; val asks by rememberUpdatedState(ask); val touch = remember { MutableInteractionSource() }; val down by touch.collectIsPressedAsState()
    return drawWithContent { drawContent(); if (down) drawRoundRect(Color.Black, alpha = 0.06f, cornerRadius = CornerRadius(19.dp.toPx())) }
        .pointerInput(Unit) {
            awaitEachGesture {
                val at = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val now = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == at.id }
                        if (now == null || !now.pressed || (now.position - at.position).getDistance() > viewConfiguration.touchSlop) break
                    }
                } != null
                if (!ended) { feel.performHapticFeedback(HapticFeedbackType.LongPress); asks(); do { val rest = awaitPointerEvent(PointerEventPass.Initial).changes; rest.forEach { it.consume() } } while (rest.any { it.pressed }) }
            }
        }
        .clickable(touch, null, onClickLabel = if (thread == null) words.more else words.reply, onClick = thread ?: ask)
        .semantics { onLongClick(words.more) { asks(); true } }
}

/** One's own stands on the organization's colour, what others say on the quiet one. */
@Composable
internal fun Bubble(mine: Boolean, shape: Shape, press: Modifier, said: @Composable () -> Unit) {
    val own = LocalMine.current.takeIf { mine } ?: MaterialTheme.colorScheme
    // Painted, not cut out: four different corners cut out of each bubble cost a talk that scrolls dearly.
    val body: @Composable () -> Unit = { CompositionLocalProvider(LocalContentColor provides own.onSurface) { Box(Modifier.background(own.surfaceVariant, shape).then(press).padding(horizontal = 14.dp, vertical = 9.dp)) { said() } } }
    if (mine) MaterialTheme(own, typography = MaterialTheme.typography, content = body) else body()
}

@Composable
fun Way(sign: ImageVector, said: String, below: String = "", tint: Color = MaterialTheme.colorScheme.onSurface, does: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = does).heightIn(min = 54.dp).padding(horizontal = 24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Sign(sign, tint = if (tint == MaterialTheme.colorScheme.onSurface) MaterialTheme.colorScheme.onSurfaceVariant else tint); Column(Modifier.padding(vertical = 4.dp)) { Text(said, style = MaterialTheme.typography.bodyLarge, color = tint); if (below.isNotEmpty()) Text(below, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }

@Composable
fun Waits(m: Unsent, stuck: Boolean, again: () -> Unit, drop: () -> Unit) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, start = 48.dp), horizontalAlignment = Alignment.End) {
        if (m.text.isNotEmpty() && m.refused.isEmpty()) Bubble(true, bubble(true, true, true), Modifier) { Read(remember(m.text) { read(m.text) }, 0) }
        else if (m.text.isNotEmpty()) Surface(shape = bubble(true, true, true), color = colours.errorContainer, contentColor = colours.onErrorContainer) { Box(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) { Read(remember(m.text) { read(m.text) }, 0) } }
        for (file in m.files) Box(Modifier.padding(top = 4.dp)) { Chosen(file, null) }
        if (m.refused.isEmpty()) Box(Modifier.padding(horizontal = 4.dp, vertical = 3.dp).semantics { contentDescription = words.waiting }) { Sign(Signs.waits, 15.dp, colours.onSurfaceVariant) }
        else Text(words.notSent(m.refused), Modifier.padding(4.dp), color = colours.error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
        if (stuck || m.refused.isNotEmpty()) Row { TextButton(drop) { Text(words.drop) }; TextButton(again) { Text(words.again) } }
    }
}

