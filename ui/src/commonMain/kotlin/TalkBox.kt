package im.savy.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import im.savy.app.Space
import im.savy.app.voice.Call
import im.savy.app.voice.Calling
import im.savy.app.voice.Step
import im.savy.app.voice.Way as Out
import im.savy.app.words.Callable
import im.savy.app.words.local
import kotlin.time.Instant

/** The person's call with an AI colleague; null = this phone cannot. */
val LocalCall = staticCompositionLocalOf<Call?> { null }

/** The voice button of a box: [shown] false = nobody can be called here. */
class Voice(val shown: Boolean, val said: String, val press: () -> Unit)

private val calm = setOf("join", "listen", "think", "speak", "ask", "wait", "free", "over", "elsewhere")

/** The line of a call: what is so, and what to do about it. */
@Composable
fun saysOf(c: Calling): Pair<String, String> {
    val w = LocalWords.current.talk; val v = c.view; val (lead, more) = w.says[v] ?: ("" to ""); val named = more.replace("%s", c.name)
    return when {
        v == "over" -> (w.ends[c.ended] ?: w.ends.getValue("bye")) to if (c.worded && c.ended != "taken_over") w.inChat else ""
        v == "said" -> "" to c.message.ifEmpty { w.says.getValue("away").let { "${it.first} ${it.second}" } }
        v == "dead" -> lead to w.dropped(local(kotlin.time.Instant.fromEpochMilliseconds(c.lostAt).toString())?.let(::clock).orEmpty(), c.name)
        c.on && c.muted && v in setOf("listen", "think", "speak", "ask", "muted") -> lead to if (c.mumbling) w.mumbling(c.name) else w.says.getValue("muted").second.replace("%s", c.name)
        v == "listen" -> lead to if (c.heard) named else w.quiet(c.name)
        else -> lead to named
    }
}

private fun timed(s: Int) = "${s / 60}:${(s % 60).toString().padStart(2, '0')}"

/** Five bars that move with the person's voice. */
@Composable
fun Wave(level: () -> Float, tint: Color = MaterialTheme.colorScheme.primary) = Canvas(Modifier.size(26.dp, 20.dp)) { wave(Offset(size.width / 2, size.height / 2), 0.35f + 0.65f * level(), tint) }

/** Before a call why there is none, after it how it ended: the last line of the box it was asked for in. */
@Composable
fun CallNote(call: Call, c: Calling, elsewhere: (() -> Unit)? = null, allow: () -> Unit) {
    val w = LocalWords.current.talk; val colours = MaterialTheme.colorScheme; val v = if (elsewhere != null) "elsewhere" else c.view; if (v.isEmpty()) return
    val (lead, say) = if (elsewhere != null) w.says.getValue(v) else saysOf(c)
    val act = when (v) { "busy" -> w.tell; "free" -> w.talk; "denied" -> w.allow; "none", "running", "other", "away", "said" -> w.retry; "over" -> if (c.ended == "taken_over") w.talkHere else w.again; "elsewhere" -> w.talkHere; else -> "" }
    Column(Modifier.fillMaxWidth().background(if (v in calm) colours.primaryContainer else warning()).padding(start = 16.dp, end = 6.dp, top = 7.dp, bottom = if (act.isEmpty()) 7.dp else 0.dp).testTag("call-note")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(buildAnnotatedString { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(lead) }; if (lead.isNotEmpty() && say.isNotEmpty()) append(" "); append(say) }, Modifier.weight(1f).padding(vertical = 3.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = colours.onSurface)
            if (c.on) TextButton(call::hang, Modifier.testTag("hang")) { Text(w.cancel, color = colours.onPrimaryContainer) }
            else if (elsewhere == null) Tap(Signs.off, LocalWords.current.voice.putAway, Modifier.testTag("call-off"), colours.onSurfaceVariant, 20.dp, call::calm)
        }
        // A new call needs the microphone: the phone is asked where it has not given it.
        if (act.isNotEmpty()) TextButton({ if (elsewhere != null) elsewhere() else if (v == "busy") call.mend() else allow() }, Modifier.align(Alignment.End).testTag("call-mend")) { Text(act, color = colours.onPrimaryContainer) }
    }
}

/** The call in the box one writes in. [write] = the keyboard is wanted beside it. */
@Composable
fun CallBox(call: Call, c: Calling, tight: Boolean, writes: Boolean, write: () -> Unit) {
    val words = LocalWords.current; val w = words.talk; val colours = MaterialTheme.colorScheme; val level by call.level.collectAsState(); val v = c.view; val speaks = v == "speak"
    val bad = v !in calm || c.muted; val ground by animateColorAsState(if (bad) warning() else colours.surfaceVariant)
    val (lead, say) = saysOf(c)
    Column(Modifier.padding(horizontal = 10.dp, vertical = if (tight) 2.dp else 8.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(ground).then(if (speaks) Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = w.interrupt, onClick = call::interrupt) else Modifier).testTag("call")) {
        c.news?.takeIf { !c.broken }?.let { news ->
            Row(Modifier.fillMaxWidth().background(colours.primaryContainer).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                val what = news.title.let { if (it.length > 40) it.take(39).trimEnd() + "…" else it }
                Text(if (news.n > 1 || what.isEmpty()) w.news(news.n, c.name) else if (news.question) w.asks(what, c.name) else w.done(what, c.name), Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = colours.onPrimaryContainer)
                TextButton(call::tell, Modifier.testTag("say-now")) { Text(w.sayNow, color = colours.onPrimaryContainer) }
            }
        }
        c.ask?.takeIf { !c.broken }?.let { ask ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (tight) 4.dp else 12.dp).semantics { liveRegion = LiveRegionMode.Assertive }.testTag("ask"), Arrangement.spacedBy(10.dp)) {
                Text(ask.value, Modifier.semantics { contentDescription = w.waitsYes(ask.value) }, style = if (ask.value.length > 24) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Button({ call.answer(true) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("yes")) { Text(w.yes) }; OutlinedButton({ call.answer(false) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("no")) { Text(w.no) } }
            }
        }
        if (!writes && !tight && !c.broken && (c.ask == null || c.live.isNotEmpty())) Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 16.dp, top = 12.dp), Alignment.CenterStart) {
            // The end of a long sentence is what one follows.
            if (c.live.isNotEmpty()) Text(buildAnnotatedString { append(c.live.take(c.sure)); withStyle(SpanStyle(color = colours.onSurfaceVariant.copy(alpha = 0.8f))) { append(c.live.drop(c.sure)) } }, Modifier.clearAndSetSemantics {}.testTag("live"), style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.StartEllipsis)
            else Text(if (speaks) (if (c.muted) w.interruptTap else w.interruptBy) else if (v == "listen" && !c.heard) w.whenever else "", style = MaterialTheme.typography.bodyLarge, color = colours.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 14.dp, end = 16.dp, top = if (writes || c.broken) 10.dp else 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Wave({ level }, if (bad) colours.onSurfaceVariant else colours.primary)
            Text(buildAnnotatedString { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(lead) }; if (lead.isNotEmpty() && say.isNotEmpty()) append(if (lead.last() in ".!?…") " " else ". "); append(say) },
                // Heard: whose turn it is and what is in the way; not every pause.
                Modifier.weight(1f).clearAndSetSemantics { contentDescription = if (bad) "$lead. $say" else lead; liveRegion = LiveRegionMode.Polite }.testTag("call-says"), style = MaterialTheme.typography.bodyMedium)
            if (c.step == Step.LIVE) Text(timed(c.seconds), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"))
        }
        val fix = when (v) { "lost" -> w.tryNow; "dead" -> w.again; "gone", "held" -> w.talkOn; else -> "" }
        if (fix.isNotEmpty()) Button(call::mend, Modifier.padding(horizontal = 14.dp).fillMaxWidth().heightIn(min = 48.dp).testTag("call-mend")) { Text(fix) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = if (tight) 2.dp else 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            if (speaks) Round(Signs.stop, w.interrupt, "interrupt", strong = true, press = call::interrupt)
            else Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(CircleShape).clickable(c.step == Step.LIVE && !c.broken, role = Role.Button, onClick = call::faster).padding(horizontal = 8.dp).testTag("pace").semantics(mergeDescendants = true) { stateDescription = w.paces[c.pace].orEmpty() }, Alignment.Center) {
                Text(if (c.pace == 100) "0.9×" else if (c.pace == 130) "1.1×" else "1×", Modifier.clearAndSetSemantics { contentDescription = w.speed }, style = MaterialTheme.typography.labelLarge, color = colours.onSurface)
            }
            Round(Signs.keys, w.write, "call-write", on = writes, press = write)
            Sounds(call)
            Round(if (c.muted) Signs.muted else Signs.microphone, if (c.muted) w.unmute else w.mute, "call-mute", on = c.muted, may = !c.broken && c.step == Step.LIVE, press = call::mute)
            Box(Modifier.size(56.dp, 48.dp).clip(CircleShape).background(colours.error).clickable(role = Role.Button, onClick = call::hang).semantics { contentDescription = if (c.step == Step.CALLING) w.cancel else if (v == "dead") w.close else w.hangUp }.testTag("hang"), Alignment.Center) { Sign(if (v == "dead") Signs.off else Signs.hang, 26.dp, colours.onError) }
        }
    }
}

@Composable
private fun Round(sign: ImageVector, said: String, tag: String, on: Boolean = false, strong: Boolean = false, may: Boolean = true, press: () -> Unit) {
    val colours = MaterialTheme.colorScheme; val ink = if (strong) colours.onPrimary else if (on) colours.background else colours.onSurface
    Box(Modifier.size(48.dp).clip(CircleShape).background(if (strong) colours.primary else if (on) colours.onSurface else Color.Transparent).clickable(may, role = Role.Button, onClick = press).semantics { contentDescription = said }.testTag(tag), Alignment.Center) { Sign(sign, 24.dp, if (may) ink else ink.copy(alpha = 0.4f)) }
}

private fun signOf(o: Out?) = when (o) { Out.EAR -> Signs.ear; Out.WIRE -> Signs.wire; Out.BLUETOOTH -> Signs.blue; else -> Signs.loud }

/** Where the voice comes from: of two ways the other one, of more a list. */
@Composable
private fun Sounds(call: Call) {
    val w = LocalWords.current.talk; val ways by call.speaker.ways.collectAsState(); var asks by remember { mutableStateOf(false) }; if (ways.all.size < 2) return
    Box {
        Round(signOf(ways.now), w.sound + ": " + w.ways[ways.now].orEmpty(), "sound") { if (ways.all.size == 2 && ways.now != null) call.speaker.go(ways.all.first { it != ways.now }) else asks = true }
        DropdownMenu(asks, { asks = false }) { for (one in ways.all) DropdownMenuItem({ Text(w.ways.getValue(one), fontWeight = if (one == ways.now) FontWeight.SemiBold else null) }, { asks = false; call.speaker.go(one) }, leadingIcon = { Sign(signOf(one)) }) }
    }
}

/** The call goes on and its talk is not on the screen: over every page. */
@Composable
fun CallBar(call: Call, c: Calling, back: () -> Unit) {
    val words = LocalWords.current; val w = words.talk; val top = LocalBar.current ?: MaterialTheme.colorScheme; val level by call.level.collectAsState(); val (lead, _) = saysOf(c)
    MaterialTheme(top, typography = MaterialTheme.typography) {
        Column(Modifier.fillMaxWidth().background(top.surfaceContainer).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(top.primaryContainer).clickable(role = Role.Button, onClickLabel = w.toCall, onClick = back).heightIn(min = 52.dp).padding(start = 14.dp).testTag("call-bar"), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Wave({ level }, top.onPrimaryContainer)
                Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
                    Text(c.name.ifEmpty { w.toCall }, style = MaterialTheme.typography.titleSmall, color = top.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(lead + if (c.step == Step.LIVE) "  " + timed(c.seconds) else "", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = top.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (c.step == Step.LIVE && !c.broken) Tap(if (c.muted) Signs.muted else Signs.microphone, if (c.muted) w.unmute else w.mute, Modifier.testTag("call-mute"), top.onPrimaryContainer, onClick = call::mute)
                Box(Modifier.size(56.dp, 52.dp).background(top.error).clickable(role = Role.Button, onClick = call::hang).semantics { contentDescription = w.hangUp }.testTag("hang"), Alignment.Center) { Sign(Signs.hang, 24.dp, top.onError) }
            }
        }
    }
}

/** From an AI chat: in it, or in a private one beside it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhichWay(space: Space, name: String, both: Boolean, overheard: Boolean, close: () -> Unit, chosen: (Boolean) -> Unit) {
    val w = LocalWords.current.talk; val colours = MaterialTheme.colorScheme; val boot by space.talks.boot.collectAsState(); val call = LocalCall.current
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colours.background, contentColor = colours.onSurface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp).testTag("which-way")) {
            Text(w.talkWith(name), Modifier.padding(horizontal = 24.dp, vertical = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            for (direct in if (both) listOf(true, false) else listOf(false)) Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { chosen(direct) }.heightIn(min = 60.dp).padding(horizontal = 24.dp, vertical = 10.dp).testTag(if (direct) "way-direct" else "way-linked"), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Sign(if (direct) Signs.talk else Signs.link, 24.dp, colours.onPrimaryContainer)
                Column(Modifier.weight(1f)) {
                    Text(if (!both) w.talk else if (direct) w.direct else w.linked, style = MaterialTheme.typography.bodyLarge)
                    if (both) { Text(if (direct) w.directHow else w.linkedHow, style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant); if (overheard) Text(if (direct) w.directRead else w.linkedRead, style = MaterialTheme.typography.bodyMedium, color = colours.error) }
                }
            }
            for (note in listOf(if (boot?.first == true) (if (boot?.kept == true) w.firstKept else w.first) else "", if (call?.speaker?.cancels == false) w.headset else "")) if (note.isNotEmpty()) Text(note, Modifier.padding(horizontal = 24.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
        }
    }
}

/** With whom: one's own AI colleagues, who spoke there last first, those outside the room last. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Whom(space: Space, room: Int, /** Nobody but this one. */ only: Callable?, last: Int, close: () -> Unit, chosen: (Callable) -> Unit) {
    val words = LocalWords.current; val w = words.talk; val colours = MaterialTheme.colorScheme; val calls by space.chat.doors.calls.collectAsState(); val boot by space.talks.boot.collectAsState(); val call = LocalCall.current
    val rows = only?.let(::listOf) ?: calls[room]?.filter { it.isAi && it.id > 0 }?.sortedBy { if (it.id == last) 0 else if (it.outside) 2 else 1 }
    LaunchedEffect(room) { if (only == null) space.chat.doors.callable(room); space.talks.look() }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colours.background, contentColor = colours.onSurface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp).testTag("whom")) {
            Text(w.whom, Modifier.padding(horizontal = 24.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(w.about, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
            if (rows == null || rows.isEmpty()) Text(if (rows == null) words.loading else w.nobody, Modifier.padding(horizontal = 24.dp, vertical = 14.dp), style = MaterialTheme.typography.bodyLarge)
            for (one in rows.orEmpty()) Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { chosen(one) }.heightIn(min = 60.dp).padding(horizontal = 24.dp, vertical = 8.dp).testTag("whom-one"), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Face(one.name, one.id, 40.dp, photo = one.avatar)
                Column(Modifier.weight(1f)) { Text(one.name, style = MaterialTheme.typography.bodyLarge); (if (one.id == last) w.spokeLast else if (one.outside) w.notHere else "").takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) } }
                Wave({ 1f })
            }
            for (note in listOf(if (boot?.first == true) (if (boot?.kept == true) w.firstKept else w.first) else "", if (call?.speaker?.cancels == false) w.headset else "")) if (note.isNotEmpty()) Text(note, Modifier.padding(horizontal = 24.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
        }
    }
}
