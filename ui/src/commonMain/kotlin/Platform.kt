package im.savy.app.ui

import androidx.compose.runtime.Composable

/** The phone's own way back (Android's button and gesture; an iPhone has none, there the arrow on the screen leads). */
@Composable expect fun PhoneBack(enabled: Boolean, back: () -> Unit)

/** The clock and signs of the phone over our bar, its way back under our page: light ones on what is dark. */
@Composable expect fun PhoneBar(dark: Boolean, pageDark: Boolean)
