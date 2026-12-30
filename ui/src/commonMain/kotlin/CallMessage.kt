package im.savy.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.unit.dp
import im.savy.app.calls.InCall
import im.savy.app.calls.Want
import im.savy.app.rooms.Message
import im.savy.app.words.sentence
import kotlin.math.min
import kotlin.time.TimeSource
import kotlinx.coroutines.delay

private val VAIN_TOO = setOf("missed", "declined", "nobody", "away")

/** The one message of a call: while it runs who is in it and the way in; then who was, how long, and what was said. */
@Composable
fun CallCard(t: Talk, m: Message, words: (Int, Int) -> Unit) {
    val w = LocalWords.current.calls; val all = LocalWords.current; val colours = MaterialTheme.colorScheme; val phoning = LocalPhoning.current; val running by t.space.rings.state.collectAsState(); val may by t.space.rings.offered.collectAsState()
    val s = phoning?.state?.collectAsState()?.value; val held = s != null && s.on && s.company == t.space.now.value.address && s.id == m.call!!.id; val c = (if (held) s!!.call else null) ?: running.running.firstOrNull { it.id == m.call!!.id && !m.call!!.over } ?: m.call!!
    val quiet = ButtonDefaults.filledTonalButtonColors(colours.background, colours.onSurface); val open = caller(); val shape = RoundedCornerShape(18.dp); val writes = may && t.room?.can?.write == true && !t.room.archived
    Column(Modifier.widthIn(min = 220.dp).background(if (held) colours.primaryContainer else colours.surfaceVariant, shape).padding(horizontal = 14.dp, vertical = 11.dp).testTag("callmessage"), Arrangement.spacedBy(8.dp)) {
        val there = c.people.filter { if (c.over) it.came != null else it.here }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Sign(if (c.over) Signs.hang else Signs.ear, 20.dp, if (c.vain) colours.error else colours.primary)
            Text(when { c.vain -> sentence(m.html).removePrefix("📞").trim(); c.over -> listOfNotNull(w.call, if (there.size > 2) all.people(there.size) else null, length(c.seconds, w)).joinToString(", "); c.state == "ringing" && c.by != t.me -> w.calls(t.name(c.by, all)); else -> w.call }, Modifier.weight(1f, false), style = MaterialTheme.typography.titleSmall)
            if (!c.over && c.answered != null) { val from = remember(c) { TimeSource.Monotonic.markNow() }; val now by produceState(c.seconds, c) { while (true) { value = c.seconds + from.elapsedNow().inWholeSeconds.toInt(); delay(1_000) } }; Text(ticks(if (held) s!!.seconds else now), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")) }
        }
        if (there.isNotEmpty() && !c.vain) Text(there.joinToString(", ") { if (it.id == t.me) w.you else t.name(it.id, all) }, style = MaterialTheme.typography.bodyMedium)
        if (!c.over) { val how = (s ?: InCall(me = t.me)).writes(c); Text((if (how == "off") "🚫 " else if (how == "some" || how == "none") "⚠️ " else "✍️ ") + w.writes.getValue(how), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (held) FilledTonalButton({ phoning!!.show() }, Modifier.heightIn(min = 48.dp).testTag("tocall"), colors = quiet) { Text(w.toCall) }
            else if (!c.over && writes && phoning != null) Button({ open(t.space, Want(c.room, c.id, direct = c.direct, title = c.title)) }, Modifier.heightIn(min = 48.dp).testTag("cardjoin")) { Text(if (c.me in setOf("coming", "in", "lost")) w.here else if (there.size > 1) w.joinN(there.size) else w.join) }
            if (c.text.seq > 0) FilledTonalButton({ words(c.id, 0) }, Modifier.heightIn(min = 48.dp).testTag("transcript"), colors = quiet) { Text("✍️ " + w.open) }
            else if (c.over && !c.vain) Text("🚫 " + if (c.writing.any { it.on }) w.noWords else w.without, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
            if (c.why in VAIN_TOO && writes && phoning != null && t.room?.direct == true && running.running.none { it.room == c.room }) FilledTonalButton({ open(t.space, Want(c.room, direct = true, title = t.room.title)) }, Modifier.heightIn(min = 48.dp).testTag("callback"), colors = quiet) { Sign(Signs.ear, 18.dp); Text(if (c.by == t.me) w.again else w.back, Modifier.padding(start = 6.dp)) }
        }
    }
}
