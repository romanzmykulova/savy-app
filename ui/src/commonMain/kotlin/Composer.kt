package im.savy.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import im.savy.app.Space
import im.savy.app.rooms.Attached
import im.savy.app.ui.LocalWords
import im.savy.app.words.Callable
import im.savy.app.words.among
import im.savy.app.words.named
import im.savy.app.words.naming
import im.savy.app.words.said
import im.savy.app.words.stored
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** The box to write in, docked above the keyboard. What was begun stays with its room, and so does a message being changed. [room] 0 = a new one, [among] = whom it can call then, [keeps] = the words stay until the page is left. */
@Composable
fun Composer(space: Space, room: Int, root: Int, tight: Boolean, among: List<Callable>? = null, place: String = "$room/$root", busy: Boolean = false, keeps: Boolean = false, send: (String, List<Attached>, Boolean) -> Unit) {
    val words = LocalWords.current; val w = words.rooms; val chosen by space.attached.waiting.collectAsState(); var unread by remember { mutableStateOf(false) }
    val ways = picker(space.outbox) { had, whole -> unread = !space.attached.add(place, had) || !whole }
    val calls by space.chat.doors.calls.collectAsState(); val rows = among ?: calls[room].orEmpty()
    val edits by space.edits.collectAsState(); val edit = edits[place]; val files = if (edit == null) chosen[place].orEmpty() else emptyList()
    var value by rememberSaveable(place, edit?.message?.id ?: 0, stateSaver = TextFieldValue.Saver) { val text = edit?.text ?: space.drafts[place].orEmpty(); mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    var also by rememberSaveable(place) { mutableStateOf(false) }
    val colours = MaterialTheme.colorScheme; val text = value.text; val full = (text.isNotBlank() || files.isNotEmpty() || edit != null && edit.message.files.isNotEmpty()) && !busy
    val focus = remember { FocusRequester() }
    LaunchedEffect(edit?.message?.id) { if (edit != null) { delay(80); runCatching { focus.requestFocus() } } }
    // The keyboard says once more what stands there when it goes: words already sent must not become a draft again.
    fun put(now: TextFieldValue) { val same = now.text == value.text; value = now; if (same) return; if (edit != null) space.edits.update { all -> all[place]?.let { all + (place to it.copy(text = now.text)) } ?: all } else space.drafts[place] = now.text }
    // Somebody is being named: from the @ on, until a whole name stands there.
    val typed = if (value.selection.collapsed) naming(text, value.selection.start) else null
    val from = typed?.let { value.selection.start - it.length - 1 } ?: -1
    val offered = if (typed == null || named(text, rows, edit?.was.orEmpty()).any { it.first.first == from && value.selection.start > it.first.last + 1 }) emptyList() else among(rows, typed).sortedBy { if (it.id == 0 && typed.isNotEmpty()) 1 else 0 }.take(30)
    fun call(whom: Callable) { val name = whom.said(rows) + " "; put(TextFieldValue(text.take(from) + name + text.drop(value.selection.start), TextRange(from + name.length))) }
    fun go() {
        if (edit == null) { send(stored(text.trim(), rows), space.attached.take(place), also && root > 0); if (keeps) return; value = TextFieldValue(""); also = false; space.drafts.remove(place); return }
        val m = edit.message; val now = stored(text.trim(), rows, edit.was); space.edits.update { it - place }
        if (now != m.md) space.chat.acts.edit(m, now) { space.edits.update { all -> if (place in all) all else all + (place to edit) } }
    }
    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
        if (unread) Line(words.leftOut)
        // Sideways over the keyboard there is one line for them, or the box itself would have no room.
        if (offered.isNotEmpty() && tight) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp).testTag("calls"), Arrangement.spacedBy(6.dp)) {
            for (one in offered) Row(Modifier.clip(CircleShape).background(colours.surfaceVariant).clickable(role = Role.Button) { call(one) }.heightIn(min = 40.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Text(one.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1); if (one.isAi) AiSign() }
        }
        else if (offered.isNotEmpty()) Column(Modifier.padding(horizontal = 10.dp).fillMaxWidth().heightIn(max = 232.dp).clip(RoundedCornerShape(20.dp)).background(colours.surfaceVariant).verticalScroll(rememberScrollState()).padding(vertical = 4.dp).testTag("calls")) {
            for (one in offered) Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { call(one) }.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 5.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                if (one.id > 0) Face(one.name, one.id, 32.dp, photo = one.avatar) else Box(Modifier.size(32.dp).clip(CircleShape).background(colours.primaryContainer), Alignment.Center) { Sign(Signs.people, 19.dp, colours.onPrimaryContainer) }
                Column(Modifier.weight(1f, false)) { Text(one.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis); if (one.note.isNotEmpty()) Text(one.note, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
                if (one.isAi) AiSign()
            }
        }
        // One field holds it all: what is added, what is written, and the way out.
        Column(Modifier.padding(horizontal = 10.dp, vertical = if (tight) 2.dp else 8.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(colours.surfaceVariant)) {
            if (edit != null && !tight) Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) { Sign(Signs.edit, 17.dp, colours.onPrimaryContainer); Text(w.editing, Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge, color = colours.onPrimaryContainer); Tap(Signs.off, words.cancel, Modifier.testTag("unedit"), colours.onSurfaceVariant, 20.dp) { space.edits.update { it - place } } }
            if (files.isNotEmpty() && !tight) ChosenOnes(files) { space.attached.drop(place, it) }
            Row(Modifier.fillMaxWidth().padding(2.dp), verticalAlignment = Alignment.Bottom) {
                if (ways != null && !tight && edit == null) Clip(ways) else Box(Modifier.width(14.dp))
                BasicTextField(value, ::put, Modifier.weight(1f).padding(vertical = 13.dp).focusRequester(focus).testTag("write").then(if (text.isEmpty()) Modifier.semantics { contentDescription = words.write } else Modifier), textStyle = MaterialTheme.typography.bodyLarge.copy(color = colours.onSurface), cursorBrush = SolidColor(colours.primary), maxLines = if (tight) 1 else 6, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), visualTransformation = remember(rows, edit?.was, colours) { Named(rows, edit?.was.orEmpty(), colours.onPrimaryContainer) }) { field ->
                    Box { if (text.isEmpty()) Text(words.write, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis); field() }
                }
                val ground by animateColorAsState(if (full) colours.primary else colours.primary.copy(alpha = 0f))
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(full, role = Role.Button, onClick = ::go).semantics { contentDescription = if (edit == null) words.send else w.save }.testTag("send").padding(4.dp).clip(CircleShape).background(ground), Alignment.Center) { Sign(if (edit == null) Signs.send else Signs.here, 22.dp, if (full) colours.onPrimary else colours.onSurfaceVariant) }
            }
            // A reply can stand in the room too.
            if (root > 0 && edit == null && full && !tight) Row(Modifier.fillMaxWidth().toggleable(also, role = Role.Checkbox) { also = it }.heightIn(min = 44.dp).padding(start = 6.dp, end = 16.dp).testTag("also"), verticalAlignment = Alignment.CenterVertically) { Checkbox(also, null, Modifier.padding(10.dp)); Text(w.also, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

/** Whom the text calls is seen while it is written. */
private class Named(private val rows: List<Callable>, private val was: List<Callable>, private val ink: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val names = named(text.text, rows, was); if (names.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        return TransformedText(buildAnnotatedString { append(text); names.forEach { (at, _) -> addStyle(SpanStyle(color = ink, fontWeight = FontWeight.SemiBold), at.first, at.last + 1) } }, OffsetMapping.Identity)
    }
}
