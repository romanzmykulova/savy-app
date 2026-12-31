@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalMaterial3Api::class)

package im.savy.app.ui

import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Space
import im.savy.app.calls.At
import im.savy.app.calls.Caller
import im.savy.app.calls.InCall
import im.savy.app.calls.Incoming
import im.savy.app.calls.Phoning
import im.savy.app.calls.TeamCall
import im.savy.app.calls.Want
import im.savy.app.rooms.Room
import im.savy.app.voice.Way
import im.savy.app.words.bare
import im.savy.app.words.local
import io.ktor.websocket.close
import kotlin.math.min
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** The person's calls with others, for every page; null = this phone holds none. */
val LocalPhoning = staticCompositionLocalOf<Phoning?> { null }

/** Is the app before somebody's eyes? What lies open asks for nothing else. */
val LocalSeen = compositionLocalOf { true }

/** Calls or joins, the microphone asked for first. */
@Composable
fun caller(): (Space, Want) -> Unit {
    val phoning = LocalPhoning.current; var next by remember { mutableStateOf<Pair<Space, Want>?>(null) }
    val ask = micAsk { may -> next?.let { (space, want) -> next = null; if (may) phoning?.open(space, want) else phoning?.refused(space, want, "denied") } }
    return { space, want -> next = space to want; ask() }
}

// ── what is so, in words ───────────────────────────────────────────────

fun length(seconds: Int, w: CallWords) = if (seconds < 60) w.seconds(seconds) else w.minutes((seconds + 30) / 60)
/** 3:12, or 1:03:12. */
fun ticks(s: Int): String = if (s >= 3600) "${s / 3600}:${two(s / 60 % 60)}:${two(s % 60)}" else "${s / 60}:${two(s % 60)}"
private fun two(n: Int) = n.toString().padStart(2, '0')
fun listed(names: List<String>, w: CallWords) = if (names.size > 3) w.more(names.take(2).joinToString(", "), names.size - 2) else names.joinToString(", ")

/** What is so, and what to do about it. */
fun InCall.words(w: CallWords, name: (Int) -> String): Pair<String, String> {
    if (view.isEmpty()) return "" to ""
    val (lead, say) = w.says[view] ?: w.says.getValue("away"); fun names(l: List<Caller>) = listed(l.map { name(it.id) }, w)
    val first = lead.replace("%", when (view) { "busy", "refused" -> why; "rest" -> title; "left" -> length(seconds, w); else -> "" })
    val then = when (view) {
        "ring" -> (if (muted) w.says.getValue("muted").first + ". " else "") + say.replace("%", names(rung)); "alone" -> (if (muted) w.says.getValue("muted").first + ". " else "") + say
        "muted" -> if (mumbling) w.mumbling else say; "rest" -> say.replace("%", local(until)?.let(::clock).orEmpty()); "noanswer", "declined" -> say.replace("%", title)
        "left" -> if (there.isEmpty()) "" else say.replace("%", names(there)); "ended" -> if (seconds > 0) length(seconds, w) else ""
        "heard" -> w.mine.getValue(if (call?.let(::writes) == "off") "off" else text.takeIf { it in w.mine && it != "off" } ?: "soon")
        else -> say
    }
    return first to then
}
/** The way on that a state offers, by its name in [CallWords.fix]; '' = none. */
fun InCall.fix() = when (view) { "none", "away", "unreached", "full", "phone" -> "retry"; "broke", "noanswer", "declined", "long", "over" -> "again"; "busy" -> "sure"; "taken" -> "here"; "left", "parted" -> "join"; "gone", "held" -> "talk"; "lost" -> "now"; "denied" -> "denied"; else -> "" }
private val fine = setOf("join", "ring", "alone", "heard", "ended", "left")

@Composable
private fun Space.namer(): (Int) -> String { val people = chat.list.collectAsState().value.people; val me = now.value.about.person.id; val words = LocalWords.current; return { id -> if (id == me) words.calls.you else people[id]?.name?.ifEmpty { null } ?: words.somebody } }

// ── around every page ──────────────────────────────────────────────────

/** Around the pages of the app: the bar of a call that runs over all of them, its own page above, and who calls. [talk] = to a room of an organization. */
@Composable
fun CallAround(savy: Savy, talk: (String, Int) -> Unit, pages: @Composable () -> Unit) {
    val phoning = savy.phoning; if (phoning == null) { pages(); return }
    val s by phoning.state.collectAsState(); val shown by phoning.shown.collectAsState(); val rings by savy.callers.state.collectAsState(); val spaces by savy.spaces.collectAsState(); val space = spaces.firstOrNull { it.now.value.address == s.company }
    val toasts = LocalToasts.current; val w = LocalWords.current.calls
    val name = space?.namer(); val nameNow by rememberUpdatedState(name)
    LaunchedEffect(phoning) { phoning.told.collect { (what, who) -> toasts.say(if (what == "mic") w.micStill else w.rests(who.joinToString(", ") { nameNow?.invoke(it.id).orEmpty() }, local(who.first().until)?.let(::clock).orEmpty())) } }
    // How it ended is read, or it goes by itself.
    LaunchedEffect(s.at, s.view) { if (s.view == "ended" || s.view == "left") { delay(12_000); phoning.calm() } }
    LaunchedEffect(s.at == At.IDLE) { if (s.at == At.IDLE) phoning.show(false) }
    val bar = space != null && s.at != At.IDLE && !shown
    val seen by savy.isSeen.collectAsState()
    CompositionLocalProvider(LocalPhoning provides phoning, LocalSeen provides seen) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                if (bar) PeopleBar(phoning, space!!, s)
                Box(Modifier.weight(1f).then(if (bar) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)) else Modifier)) { pages() }
            }
            AnimatedVisibility(shown && space != null && s.at != At.IDLE, enter = slideInVertically { it }, exit = slideOutVertically { it }) { if (space != null) Coloured(savy, space) { CallPage(phoning, space, s, false) { phoning.show(false); talk(s.company, s.room) } } }
            if (rings.isNotEmpty()) Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp).widthIn(max = 560.dp).align(Alignment.TopCenter), Arrangement.spacedBy(10.dp)) { for (one in rings) spaces.firstOrNull { it.now.value.address == one.company }?.let { of -> Ringing(savy, of, one, if (s.on) s.title else "", spaces.size > 1) } }
        }
    }
}

@Composable
private fun Coloured(savy: Savy, space: Space, content: @Composable () -> Unit) { val its by space.now.collectAsState(); val asPhone by savy.asPhone.collectAsState(); SavyTheme(its.about.colours, asPhone) { CompositionLocalProvider(LocalSpace provides space, content = content) } }

/** Somebody calls: over whatever the person does; it takes no focus. */
@Composable
private fun Ringing(savy: Savy, space: Space, one: Incoming, busy: String, many: Boolean) = Coloured(savy, space) {
    val w = LocalWords.current.calls; val colours = MaterialTheme.colorScheme; val all by space.rings.state.collectAsState(); val call = all.ringing.firstOrNull { it.id == one.call }
    val ask = micAsk { may -> if (may) savy.callers.answer(one) else savy.callers.refused(one, "denied") }
    Surface(Modifier.fillMaxWidth().testTag("rings").semantics { liveRegion = LiveRegionMode.Assertive; paneTitle = w.incoming }, RoundedCornerShape(24.dp), colours.background, shadowElevation = 12.dp, border = BorderStroke(1.dp, colours.outlineVariant)) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(one.name, one.by, 52.dp, photo = one.face)
                Column(Modifier.weight(1f)) { Text(w.calls(one.name), style = MaterialTheme.typography.titleMedium); Text((if (one.where.isEmpty()) w.inDirect else w.inRoom(one.where)) + if (many) " · " + space.now.value.name else "", style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant) }
            }
            if (call != null) Text(if (call.written) "✍️ " + w.writes.getValue("soon") + ". " + w.writeOn else w.writes.getValue("off") + ".", style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
            if (busy.isNotEmpty()) Text(w.leaves(busy), Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(warning()).padding(10.dp), style = MaterialTheme.typography.bodyMedium)
            FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ savy.callers.declines(one) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("decline")) { Text(w.decline) }
                Button(ask, Modifier.weight(1f).heightIn(min = 48.dp).testTag("answer")) { Sign(Signs.ear, 20.dp); Text(w.answer, Modifier.padding(start = 8.dp)) }
            }
        }
    }
}

/** The call goes on and another page is on the screen: one line above it, which leads back. */
@Composable
private fun PeopleBar(phoning: Phoning, space: Space, s: InCall) {
    val w = LocalWords.current.calls; val colours = MaterialTheme.colorScheme; val (lead, say) = s.words(w, space.namer()); val bad = s.view !in fine; val level = phoning.level.collectAsState()
    val ground = if (bad) warning() else colours.primaryContainer; val ink = if (bad) colours.onSurface else colours.onPrimaryContainer
    Row(Modifier.fillMaxWidth().background(ground).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).clickable(role = Role.Button, onClickLabel = w.toCall) { phoning.show() }.heightIn(min = 52.dp).padding(start = 14.dp, end = 4.dp).testTag("callbar"), verticalAlignment = Alignment.CenterVertically) {
        if (s.view == "heard") Canvas(Modifier.size(26.dp)) { wave(center, 0.2f + level.value, ink) } else Sign(if (s.on) Signs.ear else Signs.hang, 22.dp, ink)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(s.title, style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (s.on) lead.trimEnd('.') else "$lead $say".trim(), Modifier.weight(1f, false).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (s.at == At.LIVE && s.call?.answered != null) Text(ticks(s.seconds), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = ink)
                // Whether it is written down is always in sight.
                s.call?.takeIf { s.at == At.LIVE }?.let { c -> val how = s.writes(c); Text(if (how == "off") "🚫" else if (how == "some" || how == "none") "⚠️" else "✍️", Modifier.semantics { contentDescription = w.writes.getValue(how) }, style = MaterialTheme.typography.bodySmall) }
            }
        }
        if (s.at == At.LIVE) Tap(if (s.muted) Signs.muted else Signs.microphone, if (s.muted) w.unmute else w.mute, Modifier.testTag("bar-mute"), ink) { phoning.mute() }
        if (s.on) Tap(Signs.hang, if (s.at == At.JOIN) w.cancel else if (s.pair) w.hangUp else w.leave, Modifier.testTag("bar-hang"), colours.error, 28.dp) { phoning.leave() }
        else Tap(Signs.off, w.close, Modifier.testTag("bar-close"), ink, 20.dp) { phoning.calm() }
    }
}

// ── the call's own page ────────────────────────────────────────────────

/** [locked] = it lies on a locked phone: who is there and the buttons, nothing that was written. */
@Composable
fun CallPage(phoning: Phoning, space: Space, s: InCall, locked: Boolean, talk: () -> Unit) {
    val words = LocalWords.current; val w = words.calls; val colours = MaterialTheme.colorScheme; val c = s.call; val name = space.namer(); val people by space.chat.list.collectAsState(); val ways by phoning.ways.collectAsState(); val level = phoning.level.collectAsState(); val speaking by remember { derivedStateOf { level.value > 0.3f } }
    var picks by remember { mutableStateOf(false) }; var out by remember { mutableStateOf(false) }; val open = caller(); val (lead, say) = s.words(w, name)
    if (!locked) BackHandler(true) { phoning.show(false) }; if (s.on) Awake()
    val low = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 520.dp
    Page({
        Bar(s.title, if (s.at == At.LIVE && c?.answered != null) ticks(s.seconds) else "", if (locked) null else ({ phoning.show(false) }), titleTag = "calltitle", end = { Tap(Signs.talk, w.toTalk, Modifier.testTag("totalk"), onClick = talk) })
    }) {
        Column(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            val reads = !locked && s.at == At.LIVE && c != null && (c.written || c.text.seq > 0) && !low
            val here = c?.people.orEmpty().filter { it.state != "left" && it.state != "out" }
            FlowRow(Modifier.then(if (reads) Modifier.heightIn(max = 260.dp) else Modifier.weight(1f)).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 18.dp).testTag("people"), Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(14.dp)) {
                if (here.isEmpty()) people.people.values.firstOrNull { it.name == s.title }.let { p -> Face(s.title, p?.id ?: s.room, 92.dp, photo = p?.avatar.orEmpty()) }
                for (p in here) { val mine = p.id == s.me; val quiet = if (mine) s.muted else p.id in s.mutes
                    Somebody(name(p.id), people.people[p.id]?.name.orEmpty(), p.id, people.people[p.id]?.avatar.orEmpty(), p.here, s.at == At.LIVE && p.here && !quiet && (p.id in s.speaks || mine && speaking), when { p.state != "in" -> w.notes[p.state].orEmpty(); else -> listOfNotNull(w.notes["muted"].takeIf { quiet && s.at == At.LIVE }, w.notes["unwritten"].takeIf { c!!.written && c.state != "ringing" && s.at == At.LIVE && s.lineOf(c, p) == "no" }).joinToString(", ") }, if (here.size > 4) 52.dp else if (here.size > 2) 64.dp else 84.dp)
                }
            }
            if (reads) CallTalk(space, c!!, Modifier.weight(1f))
        }
        val bad = s.view !in fine; val ground by animateColorAsState(if (bad) warning() else colours.surfaceVariant); val fix = s.fix()
        Column(Modifier.fillMaxWidth().background(ground).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = 16.dp, vertical = 10.dp).testTag("callline"), Arrangement.spacedBy(8.dp)) {
            if (lead.isNotEmpty()) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                if (s.view == "heard") Canvas(Modifier.size(26.dp)) { wave(center, 0.2f + level.value, colours.primary) }
                Text(buildAnnotatedString { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(lead + if (lead.last() in ".!?…:" || say.isEmpty()) "" else ".") }; if (say.isNotEmpty()) append(" $say") }, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }.testTag("says"), style = MaterialTheme.typography.bodyMedium, color = colours.onSurface)
            }
            if (s.at == At.LIVE && c != null) {
                if (!(low && bad)) Written(s, c, name, locked) { phoning.write(!c.written) }
                FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Arrangement.spacedBy(8.dp)) {
                    Round(if (s.muted) Signs.muted else Signs.microphone, if (s.muted) w.unmute else w.mute, "mute", s.muted) { phoning.mute() }
                    val two = ways.all.size == 2 && Way.LOUD in ways.all
                    if (ways.all.size > 1) Box { Round(Signs.loud, w.ways[(if (two) Way.LOUD else ways.now ?: Way.LOUD).ordinal], "way", ways.now == Way.LOUD) { if (two) phoning.go(if (ways.now == Way.LOUD) ways.all.first { it != Way.LOUD } else Way.LOUD) else out = true }
                        DropdownMenu(out, { out = false }) { for (one in ways.all) DropdownMenuItem({ Text(w.ways[one.ordinal]) }, { out = false; phoning.go(one) }, trailingIcon = if (one == ways.now) ({ Sign(Signs.here, 20.dp) }) else null) } }
                    if (!locked && !s.pair) Round(Signs.add, w.add, "more", false, w.addSaid) { picks = true }
                    Round(Signs.hang, if (s.pair) w.hangUp else w.leave, "hang", true, danger = true) { phoning.leave() }
                }
            }
            if (s.at == At.JOIN) Row(Modifier.fillMaxWidth(), Arrangement.Center) { Round(Signs.hang, w.cancel, "hang", true, danger = true) { phoning.leave() } }
            if (fix.isNotEmpty() || s.at == At.NOTE) FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp, Alignment.End), Arrangement.spacedBy(6.dp)) {
                if (s.at == At.NOTE) OutlinedButton({ phoning.calm() }, Modifier.heightIn(min = 48.dp).testTag("close")) { Text(if (s.view == "busy") w.stay else w.close) }
                // On a locked phone nobody is called anew.
                if (fix.isNotEmpty() && (!locked || s.at == At.LIVE)) Button({ if (fix == "denied") open(space, s.want) else phoning.mend() }, Modifier.heightIn(min = 48.dp).testTag("fix")) { Text(if (fix == "denied") w.allow else w.fix.getValue(fix)) }
            }
        }
    }
    if (picks) RingWhom(space, s.room, c, { picks = false }) { ids, _ -> picks = false; phoning.ring(ids) }
}

@Composable
private fun Somebody(name: String, full: String, id: Int, photo: String, here: Boolean, speaks: Boolean, note: String, size: Dp) {
    val w = LocalWords.current.calls; val colours = MaterialTheme.colorScheme; val ring by animateColorAsState(if (speaks) colours.primary else colours.primary.copy(alpha = 0f))
    Column(Modifier.width(size + 28.dp).semantics(mergeDescendants = true) { stateDescription = listOf(if (speaks) w.speaks else "", note).filter { it.isNotEmpty() }.joinToString(", ") }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.border(3.dp, ring, CircleShape).padding(6.dp).alpha(if (here) 1f else 0.45f)) { Face(full.ifEmpty { name }, id, size, photo = photo) }
        Text(name, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (note.isNotEmpty()) Text(note, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Round(sign: ImageVector, said: String, tag: String, on: Boolean, label: String = said, danger: Boolean = false, press: () -> Unit) {
    val colours = MaterialTheme.colorScheme; val ground = if (danger) colours.error else if (on) colours.primary else colours.background; val ink = if (danger) colours.onError else if (on) colours.onPrimary else colours.onSurface
    Column(Modifier.widthIn(min = 72.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = press).padding(4.dp).testTag(tag).semantics(mergeDescendants = true) { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).background(ground, CircleShape), Alignment.Center) { Sign(sign, 26.dp, ink) }
        Text(said, Modifier.padding(top = 4.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium, color = colours.onSurface)
    }
}

/** What is so of the writing, always in sight, and the switch that asks for it, for everybody. */
@Composable
private fun Written(s: InCall, c: TeamCall, name: (Int) -> String, locked: Boolean, turn: () -> Unit) {
    val w = LocalWords.current.calls; val how = s.writes(c); val last = c.writing.lastOrNull()?.takeIf { c.writing.size > 1 }
    Row(Modifier.fillMaxWidth().then(if (locked) Modifier else Modifier.toggleable(c.written, role = Role.Switch) { turn() }).heightIn(min = 48.dp).testTag("written"), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Text(if (how == "off") "🚫" else if (how == "some" || how == "none") "⚠️" else "✍️", Modifier.clearAndSetSemantics {})
        Column(Modifier.weight(1f)) {
            Text(w.writes.getValue(how), style = MaterialTheme.typography.titleSmall)
            if (last != null) Text(ticks(((last.ms - c.lead) / 1000).toInt().coerceAtLeast(0)).let { at -> if (last.on) w.turnedOn(name(last.by), at) else w.turnedOff(name(last.by), at) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!locked) Switch(c.written, null, Modifier.semantics { contentDescription = w.write })
    }
}

/** All that a locked phone shows of the app: who calls, or the call that was answered there. [answers] = *Answer* was pressed in the notice. */
@Composable
fun LockedCall(savy: Savy, answers: MutableStateFlow<Incoming?>, close: () -> Unit, talk: () -> Unit, locked: () -> Boolean, modifier: Modifier = Modifier) {
    val phoning = savy.phoning ?: return close(); val s by phoning.state.collectAsState(); val rings by savy.callers.state.collectAsState(); val spaces by savy.spaces.collectAsState(); val pressed by answers.collectAsState()
    var taken by remember { mutableStateOf<Incoming?>(null) }; val ask = micAsk { may -> taken?.let { if (may) savy.callers.answer(it) else savy.callers.refused(it, "denied") } }
    LaunchedEffect(pressed) { pressed?.let { taken = it; answers.value = null; ask() } }
    val one = rings.firstOrNull(); val space = spaces.firstOrNull { it.now.value.address == (one?.company ?: s.company.ifEmpty { taken?.company }) }; val any = one != null || s.at != At.IDLE
    // Nobody calls any more, and no call was answered: a moment, for what was pressed is on its way.
    LaunchedEffect(any, s.view) { if (!any) { delay(if (taken == null) 300 else 4_000); close() } else if (one == null && s.at == At.NOTE && s.view in fine) { delay(3_000); phoning.calm(); close() } }
    // On an open phone the call goes on in the app itself.
    LaunchedEffect(s.on) { if (s.on && taken != null && !locked()) talk() }
    if (space == null) return
    Coloured(savy, space) { CompositionLocalProvider(LocalPhoning provides phoning, LocalWords provides wordsOf(Locale.current.language)) { Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (one != null) CallerPage(space, one, if (s.on) s.title else "", { taken = one; ask() }) { savy.callers.declines(one) } else if (s.at != At.IDLE) CallPage(phoning, space, s, true, talk)
    } } }
}

@Composable
private fun CallerPage(space: Space, one: Incoming, busy: String, yes: () -> Unit, no: () -> Unit) {
    val w = LocalWords.current.calls; val colours = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(24.dp).testTag("caller"), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) {
        Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }, Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Text(space.now.value.name, style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant); Face(one.name, one.by, 120.dp, photo = one.face)
            Text(w.calls(one.name), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center); Text(if (one.where.isEmpty()) w.inDirect else w.inRoom(one.where), style = MaterialTheme.typography.bodyLarge, color = colours.onSurfaceVariant, textAlign = TextAlign.Center)
            if (busy.isNotEmpty()) Text(w.leaves(busy), Modifier.clip(RoundedCornerShape(12.dp)).background(warning()).padding(12.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 24.dp), Arrangement.SpaceEvenly) { Round(Signs.hang, w.decline, "decline", true, danger = true, press = no); Round(Signs.ear, w.answer, "answer", true, press = yes) }
    }
}

// ── to call ────────────────────────────────────────────────────────────

/** In the head of a room and a direct: call, or into the call that runs there. */
@Composable
fun CallButton(space: Space, room: Room?) {
    val phoning = LocalPhoning.current ?: return; val may by space.rings.offered.collectAsState(); if (!may || room == null || !room.can.write || room.archived) return
    val s by phoning.state.collectAsState(); val all by space.rings.state.collectAsState(); val people = space.chat.list.collectAsState().value.people; val w = LocalWords.current.calls; val me = space.now.value.about.person.id
    if (s.on && s.company == space.now.value.address && s.room == room.id) return
    // Nobody but AI colleagues: they are not called.
    if (room.direct && room.faces.filter { it != me }.let { l -> l.isNotEmpty() && l.all { people[it]?.isAi == true } }) return
    val open = caller(); var asks by rememberSaveable { mutableStateOf(false) }; val runs = all.running.firstOrNull { it.room == room.id }
    if (runs != null) { val there = runs.people.count { it.here }
        Button({ open(space, Want(room.id, runs.id, direct = runs.direct, title = runs.title)) }, Modifier.heightIn(min = 48.dp).testTag("joincall"), contentPadding = PaddingValues(horizontal = 14.dp)) { Sign(Signs.ear, 18.dp); Text(if (runs.me in setOf("coming", "in", "lost")) w.here else if (there > 1) w.joinN(there) else w.join, Modifier.padding(start = 6.dp), maxLines = 1) }
    } else Tap(Signs.ear, w.callThem, Modifier.testTag("call")) { asks = true }
    if (asks) RingWhom(space, room.id, null, { asks = false }, room) { ids, written -> asks = false; open(space, Want(room.id, ring = ids, written = written, direct = room.direct, title = room.title)) }
}

/** To people one has no conversation open with: [room] finds or makes it (0 = that failed), then it rings; [made] = the call stands there. */
@Composable
fun CallNew(space: Space, title: String, room: suspend () -> Int, made: (Int) -> Unit) {
    val phoning = LocalPhoning.current ?: return; val may by space.rings.offered.collectAsState(); if (!may) return
    val s by phoning.state.collectAsState(); val w = LocalWords.current.calls; val say = LocalToasts.current; var asks by rememberSaveable { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }; var ready by remember { mutableIntStateOf(0) }; var wish by remember { mutableStateOf<(suspend () -> Unit)?>(null) }
    // The microphone first: nothing is made for a call that cannot be. Then it goes on also when this page changes.
    val go = micAsk { may -> val does = wish; wish = null; if (!may) say.say(w.says.getValue("denied").second) else if (does != null) { busy = true; space.chat.scoped { does(); busy = false } } }
    LaunchedEffect(s.at, s.want.room, ready) { if (ready > 0 && s.at != At.IDLE && s.want.room == ready) made(ready) }
    if (s.on) return
    Tap(Signs.ear, w.callThem, Modifier.testTag("call")) { if (!busy) asks = true }
    if (asks) RingWhom(space, 0, null, { asks = false }, Room(title = title, direct = true)) { _, written -> asks = false; wish = { val id = room(); if (id > 0) { ready = id; phoning.open(space, Want(id, written = written, direct = true, title = title)) } }; go() }
}

/** Whom to ring at, and whether it is written down. In a direct it rings at everybody; [call] = into the call that runs. */
@Composable
private fun RingWhom(space: Space, room: Int, call: TeamCall?, close: () -> Unit, direct: Room? = null, go: (List<Int>, Boolean) -> Unit) {
    val w = LocalWords.current.calls; val colours = MaterialTheme.colorScheme; val people = space.chat.list.collectAsState().value.people; val me = space.now.value.about.person.id; val all = direct?.direct == true
    var picked by remember { mutableStateOf(emptySet<Int>()) }; var written by remember { mutableStateOf(true) }; var q by remember { mutableStateOf("") }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colours.background, contentColor = colours.onSurface) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(bottom = 16.dp).testTag("whom")) {
            Text(if (all) w.callThis(direct!!.title) else w.whom, Modifier.padding(horizontal = 24.dp, vertical = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            if (!all) {
                if (call == null) Text(w.whomNote, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
                val folk by produceState<List<Int>?>(null, room, call?.people) { if (!all) value = space.chat.doors.inside(room)?.members?.filter { m -> m.id != me && !m.isAi && call?.people?.none { it.id == m.id && (it.here || it.state == "rung") } != false }?.map { it.id }.orEmpty() }
                val list = folk; if ((list?.size ?: 0) > 7) SearchField(q, w.search, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { q = it }
                if (list == null) Text(w.loading, Modifier.padding(24.dp)) else if (list.isEmpty()) Text(w.nobodyLeft, Modifier.padding(24.dp))
                else {
                    val found = list.filter { bare(q).trim() in bare(people[it]?.name.orEmpty()) }; val every = picked.size == list.size
                    if (list.size > 1 && q.isBlank()) TextButton({ picked = if (every) emptySet() else list.toSet() }, Modifier.padding(horizontal = 12.dp).testTag("every")) { Text(if (every) w.none else w.all) }
                    for (id in found) PersonRow(people[id], id, id in picked) { picked = if (id in picked) picked - id else picked + id }
                    if (found.isEmpty()) Text(w.noneFound, Modifier.padding(24.dp))
                }
            }
            if (call == null) Row(Modifier.fillMaxWidth().toggleable(written, role = Role.Switch) { written = it }.padding(horizontal = 24.dp, vertical = 10.dp).testTag("write-it"), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text((if (written) "✍️ " else "🚫 ") + w.write, style = MaterialTheme.typography.titleSmall); Text(if (written) w.writeOn else w.writeOff, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
                Switch(written, null)
            }
            Button({ go(picked.toList(), written) }, Modifier.padding(horizontal = 24.dp, vertical = 8.dp).fillMaxWidth().heightIn(min = 52.dp).testTag("go"), enabled = all || call == null || picked.isNotEmpty()) { Sign(Signs.ear, 20.dp); Text(if (all) w.callThem else if (picked.isEmpty() && call == null) w.noRing else w.callN(picked.size), Modifier.padding(start = 8.dp)) }
        }
    }
}
