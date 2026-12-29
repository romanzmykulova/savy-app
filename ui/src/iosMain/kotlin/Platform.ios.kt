package im.savy.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import im.savy.app.rooms.Attached
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import org.jetbrains.skia.Image

@Composable actual fun PhoneBack(enabled: Boolean, back: () -> Unit) {}
// The bar follows the phone's own look until the first round on a simulator says what it needs.
@Composable actual fun PhoneBar(dark: Boolean, pageDark: Boolean) {}

// Ringing comes with Apple's account, choosing files with the first round on a simulator.
@Composable actual fun ringAsk(then: () -> Unit): () -> Unit = {}
@Composable actual fun picker(into: Path, got: (List<Attached>, Boolean) -> Unit): Picker? = null
actual fun drawn(path: String, most: Int): ImageBitmap? = runCatching { Image.makeFromEncoded(SystemFileSystem.source(Path(path)).buffered().use { it.readByteArray() }).toComposeImageBitmap() }.getOrNull()
