package im.savy.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.ui.LocalWords
import im.savy.app.ui.drawn
import im.savy.app.voice.Box as Where
import im.savy.app.voice.Dictating
import im.savy.app.voice.Speech
import im.savy.app.voice.Stage
import im.savy.app.voice.spaced
import kotlinx.coroutines.flow.update
import im.savy.app.words.sentence
import kotlinx.coroutines.flow.first

/** The phone's microphone; null = it has none. */
val LocalSpeech = staticCompositionLocalOf<Speech?> { null }
/** The boxes on the screen that take words. */
val LocalBoxes = staticCompositionLocalOf { Boxes() }
class Boxes { val into = HashMap<Where, (String) -> Unit>() }

/** Every finished sentence into its box, or into what was begun there when that box is not on the screen. */
@Composable
fun Written(savy: Savy, boxes: Boxes) {
    val speech = savy.speech ?: return
    LaunchedEffect(speech) {
        speech.spoken.collect { all ->
            val one = all.firstOrNull() ?: return@collect
            boxes.into[one.box]?.invoke(one.text) ?: savy.spaces.value.firstOrNull { it.now.value.address == one.box.company }?.let { space ->
                val at = one.box.place; fun behind(was: String) = was + spaced(was, one.text, "").first
                // A change that was given up takes nothing any more.
                if (one.box.edit > 0) space.edits.update { all -> all[at]?.takeIf { it.message.id == one.box.edit }?.let { all + (at to it.copy(text = behind(it.text))) } ?: all } else space.drafts[at] = behind(space.drafts[at].orEmpty())
            }
            speech.taken(one)
        }
    }
}

/** What the line under a box shows: the name of its sentence in [VoiceWords.says]. */
fun viewOf(d: Dictating): String = when (d.stage) {
    Stage.IDLE -> d.note
    Stage.ASKING -> "asking"
    Stage.LOST -> if (d.full) "full" else if (d.ending) "lostEnd" else "lost"
    Stage.FINISHING -> "finishing"
    Stage.PAUSED -> "paused"
    Stage.STARTING, Stage.LISTENING -> if (d.stage == Stage.LISTENING && d.mute) "mute" else if (d.heard) "listening" else if (d.ever) "quiet" else "ready"
}
private val calm = setOf("asking", "ready", "listening", "quiet", "finishing", "wait", "free")

fun inTheWay(d: Dictating) = viewOf(d).let { it.isNotEmpty() && it !in calm }

/** The ground of something in the way, on a light page and a dark one. */
@Composable
fun warning(): Color = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) Color(0xFFFDF0C8) else Color(0x40F5B942).compositeOver(MaterialTheme.colorScheme.background)

/** The line under a box somebody dictates into: what is so, the clock, and what mends it. */
@Composable
fun DictationLine(d: Dictating, again: () -> Unit, allow: () -> Unit, tell: () -> Unit, drop: () -> Unit, away: () -> Unit) {
    val words = LocalWords.current.voice; val colours = MaterialTheme.colorScheme; val view = viewOf(d); if (view.isEmpty()) return
    val (lead, more) = words.says[view] ?: words.says.getValue(if (view == "refused") "error" else "voice_away").let { if (d.message.isNotEmpty()) "" to d.message else it }
    val say = more + if (d.unheard > 0 && view != "unheard") " " + words.unheardToo(d.unheard) else ""
    val ground by animateColorAsState(if (view in calm) colours.primaryContainer else warning())
    val (act, does) = when (view) { "denied" -> words.settings to allow; "voice_busy" -> words.tell to tell; "full", "lostEnd" -> words.leaveOut to drop; "none", "other", "voice_away", "mute" -> words.again to again; else -> "" to {} }
    // Heard: whether the microphone is on, and what is in the way; not every pause.
    val told = if (view == "ready" || view == "listening" || view == "quiet") words.micOn else "$lead $say".trim()
    Column(Modifier.fillMaxWidth().background(ground).padding(start = 16.dp, end = 6.dp, top = 7.dp, bottom = if (act.isEmpty()) 7.dp else 0.dp).testTag("dictation")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(buildAnnotatedString { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(lead) }; if (lead.isNotEmpty() && say.isNotEmpty()) append(" "); append(say) }, Modifier.weight(1f).padding(vertical = 3.dp).clearAndSetSemantics { contentDescription = told; liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = colours.onSurface)
            if (d.runs && view != "asking") Text("${d.seconds / 60}:${(d.seconds % 60).toString().padStart(2, '0')}", Modifier.padding(start = 10.dp, end = 10.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = colours.onSurface)
            if (!d.runs) Tap(Signs.off, words.putAway, Modifier.testTag("unsay"), colours.onSurfaceVariant, 20.dp, away)
        }
        if (act.isNotEmpty()) TextButton(does, Modifier.align(Alignment.End).testTag("mend")) { Text(act, color = colours.onPrimaryContainer) }
    }
}

/** Begins to listen, and once it does ends it: in one place, for the thumb is there. */
@Composable
fun MicButton(runs: Boolean, level: State<Float>, press: () -> Unit) {
    val words = LocalWords.current.voice; val colours = MaterialTheme.colorScheme
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = press).semantics { contentDescription = if (runs) words.stop else words.dictate }.testTag(if (runs) "stop" else "dictate"), Alignment.Center) {
        if (runs) {
            // It breathes with the voice: am I heard?
            Canvas(Modifier.size(48.dp)) { drawCircle(colours.primary.copy(alpha = 0.22f), (17 + 7 * level.value).dp.toPx()); drawCircle(colours.primary, 17.dp.toPx()) }
            Sign(Signs.stop, 20.dp, colours.onPrimary)
        } else Sign(Signs.microphone, 22.dp, colours.onSurfaceVariant)
    }
}

/** Five bars, the sign of a voice, around the middle of [at]: they grow with it and their middle stays. */
fun DrawScope.wave(at: Offset, level: Float, ink: Color) {
    val wide = 2.6.dp.toPx(); val step = 4.6.dp.toPx(); val most = 15.dp.toPx()
    for ((i, share) in listOf(0.45f, 0.8f, 1f, 0.7f, 0.4f).withIndex()) { val high = maxOf(wide, most * share * level); drawRoundRect(ink, Offset(at.x + (i - 2) * step - wide / 2, at.y - high / 2), Size(wide, high), CornerRadius(wide / 2)) }
}

private const val PAD = "\u00a0\u00a0\u00a0\u00a0\u00a0\u00a0\u00a0"

/** The words still being heard stand where the cursor is, those not settled yet paler, and room for the sign of the voice behind them. They are no part of the text. */
class Listening(private val at: Int, before: String, private val live: String, private val sure: Int, private val under: VisualTransformation, private val ink: Color, private val pale: Color) : VisualTransformation {
    private val gap = if (live.isNotEmpty()) spaced(before, live, "").first.length - live.length else 0
    private val shown = " ".repeat(gap) + live + PAD
    /** Where the sign stands, in the text as it is drawn. */
    val sign = at + shown.length - PAD.length
    override fun filter(text: AnnotatedString): TransformedText {
        val had = under.filter(text).text; val place = at.coerceIn(0, had.length)
        val all = buildAnnotatedString {
            append(had.subSequence(0, place)); withStyle(SpanStyle(color = ink)) { append(shown.take(gap + sure)) }; withStyle(SpanStyle(color = pale)) { append(shown.drop(gap + sure)) }; append(had.subSequence(place, had.length))
        }
        return TransformedText(all, object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = if (offset < place) offset else offset + shown.length
            override fun transformedToOriginal(offset: Int) = if (offset <= place) offset else maxOf(place, offset - shown.length)
        })
    }
}

/** Where the sign of the voice is drawn, or null: the text is longer than its field and does not end with it. */
fun signAt(layout: TextLayoutResult?, sign: Int, field: Float): Offset? {
    if (layout == null || sign + PAD.length > layout.layoutInput.text.length) return null
    val up = maxOf(0f, layout.size.height - field); if (up > 0f && sign + PAD.length < layout.layoutInput.text.length) return null
    val from = runCatching { layout.getBoundingBox(sign + 1) }.getOrNull() ?: return null; val to = layout.getBoundingBox(sign + PAD.length - 1).takeIf { it.top == from.top } ?: Rect(from.left, from.top, from.left + from.width * 6, from.bottom)
    return Offset((from.left + to.right) / 2, from.center.y - up)
}
