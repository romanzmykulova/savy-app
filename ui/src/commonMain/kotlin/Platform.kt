package im.savy.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import im.savy.app.rooms.Attached
import kotlinx.io.files.Path

/** The clock and signs of the phone over our bar, its way back under our page: light ones on what is dark. */
@Composable expect fun PhoneBar(dark: Boolean, pageDark: Boolean)

/** Asks the phone whether the app may ring; where the phone does not ask any more, its settings open. [then] when the person is back. */
@Composable expect fun ringAsk(then: () -> Unit): () -> Unit

/** Asks the phone for the microphone, if it did not give it yet; [then] with its answer. Refused for good, its settings open and [then] hears what came of it. */
@Composable expect fun micAsk(then: (Boolean) -> Unit): () -> Unit

/** The screen stays on while this is drawn. */
@Composable expect fun Awake()

/** The ways to a file: each opens the phone's own window and copies what was chosen into the app. */
class Picker(val photos: () -> Unit, val camera: () -> Unit, val files: () -> Unit)
/** null = this phone cannot choose one yet. [got] false = not all that was chosen could be read. */
@Composable expect fun picker(into: Path, got: (List<Attached>, Boolean) -> Unit): Picker?

/** A picture of ours, no larger than it is drawn; a drawing (SVG) as large as [most]. null = that is none. */
expect fun drawn(path: String, most: Int): ImageBitmap?

/** Is that a drawing (SVG), not a picture of dots? */
fun isDrawing(bytes: ByteArray) = bytes.copyOf(minOf(bytes.size, 600)).decodeToString().let { "<svg" in it || it.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("<?xml") }
