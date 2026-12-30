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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
        if (there != null) Image(there, file.name, Modifier.widthIn(max = 260.dp).heightIn(min = 48.dp, max = 320.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = open).testTag("picture"), contentScale = ContentScale.Fit)
        // Its place is kept while it comes: the talk does not jump.
        else if (isPicture) Column(Modifier.size(200.dp, 150.dp).clip(RoundedCornerShape(18.dp)).background(colours.surfaceVariant).clickable(onClick = open).padding(12.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Sign(Signs.picture, 28.dp, colours.onSurfaceVariant); Text(file.name, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        else Row(Modifier.clip(RoundedCornerShape(18.dp)).background(colours.surfaceVariant).clickable(onClick = open).padding(horizontal = 10.dp, vertical = 4.dp).testTag("file"), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Kind(file.name); Column(Modifier.weight(1f, false).padding(end = 6.dp)) { Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis); if (file.size > 0) Text(sizeOf(file.size), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) } }
        if (goes || failed) Text(if (goes) words.loading else words.noOpen, Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall, color = if (failed) colours.error else colours.onSurfaceVariant)
    }
}

/** A file on its way out: in the box, where it can be taken away ([drop]), or in a message that waits. */
@Composable
fun Chosen(file: Attached, drop: (() -> Unit)?) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme
    val picture by produceState<ImageBitmap?>(null, file.path) { if (file.isPicture) value = withContext(Dispatchers.Default) { drawn(file.path, 300) } }
    Row(Modifier.clip(RoundedCornerShape(18.dp)).background(if (drop == null) colours.surfaceVariant else colours.background).testTag("chosen").padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        picture?.let { Image(it, null, Modifier.padding(vertical = 6.dp).size(44.dp).clip(RoundedCornerShape(13.dp)), contentScale = ContentScale.Crop) } ?: Kind(file.name)
        Column(Modifier.widthIn(max = 150.dp).padding(start = 10.dp, end = if (drop == null) 10.dp else 0.dp, top = 8.dp, bottom = 8.dp)) {
            Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sizeOf(file.size), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
        }
        if (drop != null) Tap(Signs.off, words.takeOff(file.name), tint = colours.onSurfaceVariant, size = 20.dp, onClick = drop)
    }
}

@Composable
fun ChosenOnes(files: List<Attached>, drop: (Attached) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { files.forEach { Chosen(it) { drop(it) } } }

/** What a file is, by the end of its name. */
@Composable
private fun Kind(name: String) = Column(Modifier.padding(vertical = 6.dp).size(44.dp).clip(RoundedCornerShape(13.dp)).background(MaterialTheme.colorScheme.primaryContainer), Arrangement.Center, Alignment.CenterHorizontally) {
    val end = name.substringAfterLast('.', "").takeIf { it.length in 1..4 }; val ink = MaterialTheme.colorScheme.onPrimaryContainer
    if (end == null) Sign(Signs.file, 24.dp, ink) else Text(end.uppercase(), color = ink, fontSize = with(LocalDensity.current) { 12.dp.toSp() }, lineHeight = with(LocalDensity.current) { 14.dp.toSp() }, fontWeight = FontWeight.Bold, maxLines = 1)
}

/** The ways to a file, inside the box. */
@Composable
fun Clip(ways: Picker) {
    val words = LocalWords.current; var open by remember { mutableStateOf(false) }
    Box {
        Tap(Signs.add, words.attach, Modifier.testTag("attach"), MaterialTheme.colorScheme.onSurfaceVariant) { open = true }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(18.dp), containerColor = MaterialTheme.colorScheme.background) {
            for ((sign, said, does) in listOf(Triple(Signs.picture, words.photos, ways.photos), Triple(Signs.camera, words.camera, ways.camera), Triple(Signs.file, words.file, ways.files))) DropdownMenuItem({ Text(said, style = MaterialTheme.typography.bodyLarge) }, { open = false; does() }, leadingIcon = { Sign(sign, 22.dp) })
        }
    }
}
