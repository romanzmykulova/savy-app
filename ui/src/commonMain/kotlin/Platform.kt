package im.savy.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import im.savy.app.rooms.Attached
import kotlinx.io.files.Path

/** The phone's own way back (Android's button and gesture; an iPhone has none, there the arrow on the screen leads). */
@Composable expect fun PhoneBack(enabled: Boolean, back: () -> Unit)

/** The clock and signs of the phone over our bar, its way back under our page: light ones on what is dark. */
@Composable expect fun PhoneBar(dark: Boolean, pageDark: Boolean)

/** Asks the phone whether the app may ring; where the phone does not ask any more, its settings open. [then] when the person is back. */
@Composable expect fun ringAsk(then: () -> Unit): () -> Unit

/** The ways to a file: each opens the phone's own window and copies what was chosen into the app. */
class Picker(val photos: () -> Unit, val camera: () -> Unit, val files: () -> Unit)
/** null = this phone cannot choose one yet. [got] an empty list = something was chosen that could not be read. */
@Composable expect fun picker(into: Path, got: (List<Attached>) -> Unit): Picker?

/** A picture of ours, no larger than it is drawn. null = that is none. */
expect fun drawn(path: String, most: Int): ImageBitmap?
