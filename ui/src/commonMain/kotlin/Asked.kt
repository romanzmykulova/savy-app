package im.savy.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import im.savy.app.net.newest
import im.savy.app.rooms.Message
import im.savy.app.ui.LocalWords
import im.savy.app.words.forBox
import im.savy.app.words.read
import io.ktor.websocket.close
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.put

/** What stands under the bar for a moment, clear of the newest message and of the box: what was done, and the way back. */
data class Toast(val said: String, val act: String, val does: () -> Unit, val turn: Int)
class Toasts {
    var now by mutableStateOf<Toast?>(null); private var turn = 0
    fun say(said: String, act: String = "", does: () -> Unit = {}) { if (said.isNotEmpty()) now = Toast(said, act, does, ++turn) }
}
val LocalToasts = staticCompositionLocalOf { Toasts() }

@Composable
fun Toasted(toasts: Toasts, modifier: Modifier = Modifier) {
    val one = toasts.now; val colours = MaterialTheme.colorScheme
    LaunchedEffect(one) { if (one != null) { delay(if (one.act.isEmpty()) 4_000 else 5_800); if (toasts.now === one) toasts.now = null } }
    if (one != null) Row(modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 12.dp, end = 12.dp, top = 70.dp).widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colours.onSurface).clickable(remember(one) { MutableInteractionSource() }, null) { toasts.now = null }.padding(start = 16.dp, end = 6.dp).heightIn(min = 50.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("toast"), verticalAlignment = Alignment.CenterVertically) {
        Text(one.said, Modifier.weight(1f).padding(vertical = 12.dp), color = colours.background, style = MaterialTheme.typography.bodyMedium)
        if (one.act.isNotEmpty()) TextButton({ toasts.now = null; one.does() }, Modifier.testTag("undo")) { Text(one.act, color = colours.background, fontWeight = FontWeight.Bold) }
    }
}

/** What can be done with a message; its words stand on top, to take a part of them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Asked(t: Talk, m: Message, page: String, edit: (Message) -> Unit, unread: (Message) -> Unit, task: (Message) -> Unit, close: () -> Unit) {
    val words = LocalWords.current; val w = words.rooms; val colours = MaterialTheme.colorScheme; val board = LocalClipboardManager.current; val say = LocalToasts.current; val acts = t.space.chat.acts
    var later by remember { mutableStateOf(false) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colours.background, contentColor = colours.onSurface) {
        // Sideways or with large letters it is all scrolled, or the last way would stand under the edge.
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(bottom = 12.dp).testTag("asked")) {
            if (later) { Later(m.saved?.until?.let(::ahead) == true) { until -> close(); acts.save(m, true, until) { now -> say.say(now?.until?.let { w.savedUntil(moment(it, words)) } ?: w.isSaved) } }; return@Column }
            if (t.reacts) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 8.dp)) { EMOJI.forEach { e -> Pick(e) { close(); acts.react(m, e, m.reactions.none { it.emoji == e && it.me }) } } }
            if (m.md.isNotEmpty()) SelectionContainer { Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().heightIn(max = 160.dp).clip(RoundedCornerShape(16.dp)).background(colours.surfaceVariant).verticalScroll(rememberScrollState()).padding(14.dp)) { Read(remember(m.text) { read(m.text) }, t.me) } }
            // Who put which sign there.
            for (r in m.reactions) Text(r.emoji + "  " + r.names.joinToString(", ") + if (r.more > 0) " +${r.more}" else "", Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            t.thread?.let { open -> Way(Signs.reply, words.reply) { close(); open(if (m.root > 0) m.root else m.id) } }
            if (m.can.edit) Way(Signs.edit, w.edit) { close(); edit(m) }
            if (m.md.isNotEmpty()) Way(Signs.copy, words.copy) { board.setText(AnnotatedString(im.savy.app.words.forBox(m.text, emptyList()).first)); close(); say.say(w.textCopied) }
            if (m.call == null) Way(Signs.task, w.makeTask) { close(); task(m) }
            if (t.room?.can?.pin == true) Way(Signs.pin, if (m.pinned == null) w.pin else w.unpin) { close(); val on = m.pinned == null; acts.pin(m, on) { if (on) say.say(w.isPinned) else say.say(w.notPinned, w.undo) { acts.pin(m, true) } } }
            Way(Signs.mark, if (m.saved == null) w.later else w.notLater) { close(); val on = m.saved == null; acts.save(m, on, if (on) null else "") { say.say(if (on) w.isSaved else w.notSaved) } }
            Way(Signs.waits, w.remind, m.saved?.until?.takeIf(::ahead)?.let { moment(it, words) }.orEmpty()) { later = true }
            if (t.room?.inside == true && (t.root == 0 || m.root > 0)) Way(Signs.unread, w.unreadFrom) { close(); unread(m) }
            if (page.isNotEmpty()) Way(Signs.link, w.copyLink) { board.setText(AnnotatedString(page + (if ('?' in page) "&" else "?") + "room=${m.room}&message=${m.id}")); close(); say.say(w.linkCopied) }
            if (m.can.delete) Way(Signs.bin, w.delete, tint = colours.error) { close(); acts.delete(m); say.say(w.isDeleted, w.undo) { acts.undelete(m.id) } }
        }
    }
}

/** When something comes back: the same choices as on the web, mornings at 9:00 of this phone's clock. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Later(withNone: Boolean, chosen: (String?) -> Unit) {
    val words = LocalWords.current; val w = words.rooms; val zone = remember { TimeZone.currentSystemDefault() }; val now = remember { Clock.System.now() }; val today = now.toLocalDateTime(zone).date
    fun morning(day: LocalDate) = LocalDateTime(day, LocalTime(9, 0)).toInstant(zone)
    fun said(at: Instant) = moment(at.toString(), words)
    var picks by remember { mutableStateOf(0) }; var day by remember { mutableStateOf<LocalDate?>(null) }; var wrong by remember { mutableStateOf(false) }
    // The clock stands in the sheet itself: a window of its own would lie under the keyboard of a phone held sideways.
    if (picks == 2) {
        var at by remember { mutableStateOf(LocalTime(9, 0)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            TimeField(at) { at = it; wrong = false }
            TextButton({ val then = LocalDateTime(day!!, at).toInstant(zone); if (then > Clock.System.now()) chosen(then.toString()) else wrong = true }, Modifier.testTag("time-ok")) { Text(w.ok) }
            TextButton({ picks = 0 }) { Text(words.cancel) }
        }
        if (wrong) Text(w.past, Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
        return
    }
    val hour = Instant.fromEpochSeconds(now.epochSeconds / 60 * 60 + 3_600); val tomorrow = today.plus(1, DateTimeUnit.DAY); val monday = today.plus(7 - today.dayOfWeek.ordinal, DateTimeUnit.DAY)
    Text(w.remind, Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Way(Signs.waits, w.inHour, said(hour)) { chosen(hour.toString()) }
    Way(Signs.waits, w.tomorrow, said(morning(tomorrow))) { chosen(morning(tomorrow).toString()) }
    // On a Sunday tomorrow morning is Monday's.
    if (monday != tomorrow) Way(Signs.waits, w.monday, said(morning(monday))) { chosen(morning(monday).toString()) }
    Way(Signs.edit, w.pickTime) { picks = 1 }
    if (withNone) Way(Signs.off, w.noTime) { chosen(null) }
    if (picks == 1) DayPick(tomorrow, { picks = 0 }, w.next) { day = it; picks = 2 }
}

/** What stands in a field of two digits after a key: into a full one a digit begins anew, wherever the cursor stood. */
internal fun digits(was: String, now: String): String {
    val all = now.filter(Char::isDigit); if (all.length <= 2) return all
    var i = 0; while (i < was.length && i < all.length && was[i] == all[i]) i++
    return all.substring(i, minOf(all.length, i + all.length - was.length)).take(2).ifEmpty { all.takeLast(1) }
}

/** Hour and minute, typed one after the other: 1 4 3 5 is 14:35. */
@Composable
private fun TimeField(at: LocalTime, set: (LocalTime) -> Unit) {
    val w = LocalWords.current.rooms; val next = remember { FocusRequester() }
    fun two(n: Int) = n.toString().padStart(2, '0')
    var hour by remember { mutableStateOf(two(at.hour)) }; var minute by remember { mutableStateOf(two(at.minute)) }
    fun tell() = set(LocalTime(hour.toIntOrNull() ?: 0, minute.toIntOrNull() ?: 0))
    @Composable fun field(text: String, tag: String, said: String, most: Int, modifier: Modifier, put: (String) -> Unit) = OutlinedTextField(TextFieldValue(text, TextRange(text.length)), { val now = digits(text, it.text); if (now != text && (now.toIntOrNull() ?: 0) <= most) put(now) },
        modifier.width(76.dp).testTag(tag).semantics { contentDescription = said }, textStyle = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        field(hour, "hour", w.hour, 23, Modifier) { hour = it; tell(); if (it.length > 1 || (it.toIntOrNull() ?: 0) > 2) next.requestFocus() }
        Text(":", style = MaterialTheme.typography.titleLarge)
        field(minute, "minute", w.minute, 59, Modifier.focusRequester(next)) { minute = it; tell() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayPick(first: LocalDate, close: () -> Unit, go: String, chosen: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(first.toEpochDays() * 86_400_000L)
    DatePickerDialog(close, { TextButton({ state.selectedDateMillis?.let { chosen(LocalDate.fromEpochDays((it / 86_400_000L).toInt())) } }) { Text(go) } }, dismissButton = { TextButton(close) { Text(LocalWords.current.cancel) } }) {
        // Held sideways there is no room for a headline, and the days are scrolled.
        val low = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 520.dp
        if (low) DatePicker(state, Modifier.verticalScroll(rememberScrollState()), title = null, headline = null, showModeToggle = false) else DatePicker(state, showModeToggle = false)
    }
}
