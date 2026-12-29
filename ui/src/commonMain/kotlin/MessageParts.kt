package im.savy.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import im.savy.app.rooms.Message
import im.savy.app.rooms.Person
import im.savy.app.rooms.Reaction
import im.savy.app.rooms.Unsent
import im.savy.app.words.local
import im.savy.app.words.read

@Composable
fun Event(said: String) = Text(said, Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

@Composable
fun Day(said: String) = Box(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), Alignment.Center) {
    Text(said, Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 14.dp, vertical = 5.dp).semantics { heading() }, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What one person says in a row hangs together: the corners towards it are small. */
private fun bubble(mine: Boolean, headed: Boolean, ends: Boolean): Shape {
    val far = 19.dp; val near = 6.dp
    return if (mine) RoundedCornerShape(far, if (headed) far else near, if (ends) far else near, far) else RoundedCornerShape(if (headed) far else near, far, far, if (ends) far else near)
}

/** What a message needs to know of the column it stands in. [thread] null = this is a thread already; [reacts] = may one put a sign there. */
class Talk(val space: Space, val people: Map<Int, Person>, val me: Int, val reacts: Boolean, val thread: ((Int) -> Unit)?, val ask: (Message) -> Unit) {
    fun name(id: Int, words: Words) = people[id]?.name.orEmpty().ifEmpty { words.somebody }
    fun photo(id: Int) = people[id]?.avatar.orEmpty()
}

@Composable
fun Said(t: Talk, m: Message, headed: Boolean, ends: Boolean) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme; val replies = m.replies?.count ?: 0
    val mine = m.author == t.me && !m.byAi; val name = t.name(m.author, words)
    val thread = t.thread?.let { open -> { open(if (m.root > 0) m.root else m.id) } }
    Row(Modifier.fillMaxWidth().padding(top = if (headed) 12.dp else 2.dp), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        if (!mine) Box(Modifier.width(45.dp)) { if (headed) Face(name, m.author, 36.dp, photo = t.photo(m.author)) }
        Column(Modifier.weight(1f, false).widthIn(max = 560.dp).padding(start = if (mine) 48.dp else 0.dp, end = if (mine) 0.dp else 24.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            if (headed) Row(Modifier.padding(bottom = 4.dp, start = 2.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!mine) Text(name, Modifier.weight(1f, false), style = MaterialTheme.typography.titleSmall)
                if (!mine && m.byAi) Text("AI", Modifier.padding(start = 6.dp).clip(RoundedCornerShape(5.dp)).background(colours.primaryContainer).padding(horizontal = 5.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall, color = colours.onPrimaryContainer)
                local(m.at)?.let { Text(clock(it), Modifier.padding(start = if (mine) 0.dp else 8.dp), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
            }
            if (m.deleted) Text(words.deleted, Modifier.clip(bubble(mine, headed, ends)).border(1.dp, colours.outlineVariant, bubble(mine, headed, ends)).padding(horizontal = 14.dp, vertical = 9.dp), style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = colours.onSurfaceVariant)
            else {
                // A tap leads into the thread, a long press asks what to do; in the thread itself both ask.
                val press = Modifier.pressed(words, thread, { t.ask(m) }).testTag("said")
                if (m.md.isNotEmpty()) Bubble(mine, bubble(mine, headed, ends), press) { Read(remember(m.id, m.seq, m.md) { read(m.md) }, t.me) }
                m.files.forEach { Filed(t.space, it) }
                if (m.edited) Text(words.edited, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
                for (job in m.jobs) Row(Modifier.padding(horizontal = 4.dp, vertical = 5.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    val who = t.name(job.agent, words)
                    Face(who, job.agent, 22.dp, photo = t.photo(job.agent))
                    Text("$who ${words.job[job.state].orEmpty()}${if (job.title.isEmpty()) "" else ": ${job.title}"}", style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
                }
            }
            if (!m.deleted || replies > 0) Foot(t, m, mine, thread)
        }
    }
}

/** Under each message, small and quiet: the way into its thread, the signs people put there, and one to add another. Low as it is, a finger is heard around it (Compose hears 48 dp where nothing else is hit). */
@Composable
private fun Foot(t: Talk, m: Message, mine: Boolean, thread: (() -> Unit)?) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme; val replies = m.replies?.count ?: 0; val reacts = t.reacts && !m.deleted; var picks by remember { mutableStateOf(false) }
    if (thread == null && !reacts && m.reactions.isEmpty()) return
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
    }
}

private val LOW = 32.dp

@Composable
private fun Reacted(r: Reaction, may: Boolean, press: () -> Unit) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme
    Box(Modifier.heightIn(min = LOW).padding(vertical = 3.dp), Alignment.Center) {
        Row(Modifier.clip(CircleShape).background(if (r.me) colours.primaryContainer else colours.surfaceVariant).then(if (r.me) Modifier.border(1.dp, colours.primary, CircleShape) else Modifier)
            .then(if (may) Modifier.clickable(role = Role.Button, onClick = press) else Modifier).clearAndSetSemantics { contentDescription = words.reacted(r.emoji, r.count, r.me); if (may) { role = Role.Button; onClick { press(); true } } }.testTag("reaction")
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
private fun Pick(emoji: String, size: Dp = 48.dp, press: () -> Unit) = Box(Modifier.size(size).clip(CircleShape).clickable(role = Role.Button, onClick = press), Alignment.Center) { Text(emoji, fontSize = with(LocalDensity.current) { (size * 0.5f).toSp() }, lineHeight = with(LocalDensity.current) { (size * 0.6f).toSp() }) }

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
private fun Bubble(mine: Boolean, shape: Shape, press: Modifier, said: @Composable () -> Unit) {
    val own = LocalMine.current.takeIf { mine } ?: MaterialTheme.colorScheme
    // Painted, not cut out: four different corners cut out of each bubble cost a talk that scrolls dearly.
    val body: @Composable () -> Unit = { CompositionLocalProvider(LocalContentColor provides own.onSurface) { Box(Modifier.background(own.surfaceVariant, shape).then(press).padding(horizontal = 14.dp, vertical = 9.dp)) { said() } } }
    if (mine) MaterialTheme(own, typography = MaterialTheme.typography, content = body) else body()
}

/** What can be done with a message; its words stand on top, to take a part of them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Asked(t: Talk, m: Message, close: () -> Unit) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme; val board = LocalClipboardManager.current
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colours.background, contentColor = colours.onSurface) {
        // Sideways or with large letters it is all scrolled, or the last way would stand under the edge.
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            if (t.reacts) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 8.dp)) { EMOJI.forEach { e -> Pick(e) { close(); t.space.chat.acts.react(m, e, m.reactions.none { it.emoji == e && it.me }) } } }
            if (m.md.isNotEmpty()) SelectionContainer { Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(16.dp)).background(colours.surfaceVariant).verticalScroll(rememberScrollState()).padding(14.dp)) { Read(remember(m.md) { read(m.md) }, t.me) } }
            // Who put which sign there.
            for (r in m.reactions) Text(r.emoji + "  " + r.names.joinToString(", ") + if (r.more > 0) " +${r.more}" else "", Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            t.thread?.let { open -> Way(Signs.reply, words.reply) { close(); open(if (m.root > 0) m.root else m.id) } }
            if (m.md.isNotEmpty()) Way(Signs.copy, words.copy) { board.setText(AnnotatedString(m.md)); close() }
        }
    }
}

@Composable
private fun Way(sign: ImageVector, said: String, does: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = does).heightIn(min = 54.dp).padding(horizontal = 24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Sign(sign, tint = MaterialTheme.colorScheme.onSurfaceVariant); Text(said, style = MaterialTheme.typography.bodyLarge) }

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

