package im.savy.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import im.savy.app.rooms.Attached
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import org.jetbrains.skia.svg.SVGDOM
import org.jetbrains.skia.svg.SVGLength

// The bar follows the phone's own look until the first round on a simulator says what it needs.
@Composable actual fun PhoneBar(dark: Boolean, pageDark: Boolean) {}

// Ringing comes with Apple's account, choosing files with the first round on a simulator.
@Composable actual fun ringAsk(then: () -> Unit): () -> Unit = {}
@Composable actual fun micAsk(then: (Boolean) -> Unit): () -> Unit = { then(false) }
@Composable actual fun Awake() {}
@Composable actual fun picker(into: Path, got: (List<Attached>, Boolean) -> Unit): Picker? = null
actual fun drawn(path: String, most: Int): ImageBitmap? = runCatching {
    val bytes = SystemFileSystem.source(Path(path)).buffered().use { it.readByteArray() }
    // Read whole, so a huge one is none.
    if (!isDrawing(bytes)) return@runCatching if (Codec.makeFromData(Data.makeFromBytes(bytes)).run { width.toLong() * height } > 40_000_000) null else Image.makeFromEncoded(bytes).toComposeImageBitmap()
    val drawing = SVGDOM(Data.makeFromBytes(bytes)); val side = most.toFloat()
    drawing.setContainerSize(side, side); drawing.root?.apply { width = SVGLength(side); height = SVGLength(side) }
    Surface.makeRasterN32Premul(most, most).run { drawing.render(canvas); makeImageSnapshot().toComposeImageBitmap() }
}.getOrNull()
