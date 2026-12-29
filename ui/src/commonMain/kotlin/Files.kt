package im.savy.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import im.savy.app.Space
import im.savy.app.rooms.Attached
import im.savy.app.rooms.FileOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun sizeOf(bytes: Long) = if (bytes < 1_000_000) "${(bytes + 999) / 1000} kB" else "${bytes / 1_000_000}.${bytes / 100_000 % 10} MB"

private val drawable = setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/heic", "image/heif", "image/avif")
private const val MOST = 900

/** Pictures already drawn: a list that scrolls does not read them again. */
private object Drawn {
    private val kept = LinkedHashMap<String, ImageBitmap>()
    operator fun get(of: String) = kept[of]
    fun put(of: String, picture: ImageBitmap) { kept[of] = picture; while (kept.size > 24) kept.remove(kept.keys.first()) }
}

/** A file of a message: a picture is seen, a tap opens it in the app the person has for it. */
@Composable
fun Filed(space: Space, file: FileOf) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme; val scope = rememberCoroutineScope()
    var goes by remember { mutableStateOf(false) }; var failed by remember { mutableStateOf(false) }
    val open = { if (!goes) { goes = true; failed = false; scope.launch { failed = !space.open(file); goes = false } }; Unit }
    val isPicture = file.mime in drawable && file.size < 15_000_000; val mark = "${space.site.address} ${file.id}"
    val picture by produceState(if (isPicture) Drawn[mark] else null, mark) { if (isPicture && value == null) value = space.picture(file)?.let { at -> withContext(Dispatchers.Default) { drawn(at.toString(), MOST) } }?.also { Drawn.put(mark, it) } }
    Column(Modifier.padding(top = 4.dp)) {
        val there = picture
        if (there != null) Image(there, file.name, Modifier.widthIn(max = 260.dp).heightIn(min = 48.dp, max = 320.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = open).testTag("picture"), contentScale = ContentScale.Fit)
        // Its place is kept while it comes: the talk does not jump.
        else if (isPicture) Box(Modifier.size(200.dp, 150.dp).clip(RoundedCornerShape(12.dp)).background(colours.surfaceVariant).clickable(onClick = open).padding(12.dp), Alignment.Center) { Text("🖼 ${file.name}", style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        else Text("📎 ${file.name} · ${sizeOf(file.size)}", Modifier.clip(RoundedCornerShape(10.dp)).background(colours.surfaceVariant).clickable(onClick = open).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 13.dp).testTag("file"), style = MaterialTheme.typography.bodyMedium)
        if (goes || failed) Text(if (goes) words.loading else words.noOpen, Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall, color = if (failed) colours.error else colours.onSurfaceVariant)
    }
}

/** A file on its way out: in the box, where it can be taken away ([drop]), or in a message that waits. */
@Composable
fun Chosen(file: Attached, drop: (() -> Unit)?) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme
    val picture by produceState<ImageBitmap?>(null, file.path) { if (file.isPicture) value = withContext(Dispatchers.Default) { drawn(file.path, 300) } }
    Row(Modifier.clip(RoundedCornerShape(12.dp)).background(colours.surfaceVariant).testTag("chosen"), verticalAlignment = Alignment.CenterVertically) {
        picture?.let { Image(it, null, Modifier.size(56.dp), contentScale = ContentScale.Crop) }
        Column(Modifier.widthIn(max = 150.dp).padding(start = 10.dp, end = if (drop == null) 10.dp else 0.dp, top = 8.dp, bottom = 8.dp)) {
            Text(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sizeOf(file.size), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
        }
        if (drop != null) Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = drop).semantics { contentDescription = words.takeOff(file.name) }, Alignment.Center) { Text("✕", Modifier.clearAndSetSemantics {}, fontSize = 16.sp) }
    }
}

@Composable
fun ChosenOnes(files: List<Attached>, drop: (Attached) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { files.forEach { Chosen(it) { drop(it) } } }

/** 📎 beside the box. */
@Composable
fun Clip(ways: Picker) {
    val words = LocalWords.current; var open by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(48.dp, 56.dp).clip(CircleShape).clickable { open = true }.semantics { contentDescription = words.attach }.testTag("attach"), Alignment.Center) { Text("📎", Modifier.clearAndSetSemantics {}, fontSize = 22.sp) }
        DropdownMenu(open, { open = false }) {
            for ((said, does) in listOf(words.photos to ways.photos, words.camera to ways.camera, words.file to ways.files)) DropdownMenuItem({ Text(said, style = MaterialTheme.typography.bodyLarge) }, { open = false; does() })
        }
    }
}
