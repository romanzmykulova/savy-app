package im.savy.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import im.savy.app.Space
import im.savy.app.rooms.Attached

/** The box to write in, docked above the keyboard. What was begun stays with its room. */
@Composable
fun Composer(space: Space, place: String, tight: Boolean, send: (String, List<Attached>) -> Unit) {
    val words = LocalWords.current; val chosen by space.attached.waiting.collectAsState(); val files = chosen[place].orEmpty(); var unread by remember { mutableStateOf(false) }
    val ways = picker(space.outbox) { had, whole -> unread = !space.attached.add(place, had) || !whole }
    var text by rememberSaveable(place) { mutableStateOf(space.drafts[place].orEmpty()) }
    val colours = MaterialTheme.colorScheme; val full = text.isNotBlank() || files.isNotEmpty()
    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
        if (unread) Line(words.leftOut)
        // One field holds it all: what is added, what is written, and the way out.
        Column(Modifier.padding(horizontal = 10.dp, vertical = if (tight) 2.dp else 8.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(colours.surfaceVariant)) {
            if (files.isNotEmpty() && !tight) ChosenOnes(files) { space.attached.drop(place, it) }
            Row(Modifier.fillMaxWidth().padding(2.dp), verticalAlignment = Alignment.Bottom) {
                if (ways != null && !tight) Clip(ways) else Box(Modifier.width(14.dp))
                BasicTextField(text, { text = it; space.drafts[place] = it }, Modifier.weight(1f).padding(vertical = 13.dp).testTag("write").then(if (text.isEmpty()) Modifier.semantics { contentDescription = words.write } else Modifier), textStyle = MaterialTheme.typography.bodyLarge.copy(color = colours.onSurface), cursorBrush = SolidColor(colours.primary), maxLines = if (tight) 1 else 6, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) { field ->
                    Box { if (text.isEmpty()) Text(words.write, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis); field() }
                }
                val ground by animateColorAsState(if (full) colours.primary else colours.primary.copy(alpha = 0f))
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(full, role = Role.Button) { send(text, space.attached.take(place)); text = ""; space.drafts.remove(place) }.semantics { contentDescription = words.send }.testTag("send").padding(4.dp).clip(CircleShape).background(ground), Alignment.Center) { Sign(Signs.send, 22.dp, if (full) colours.onPrimary else colours.onSurfaceVariant) }
            }
        }
    }
}
