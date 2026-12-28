package im.savy.app.ui

import androidx.compose.runtime.Composable

/** The phone's own way back (Android's button and gesture; an iPhone has none, there the arrow on the screen leads). */
@Composable expect fun PhoneBack(enabled: Boolean, back: () -> Unit)

/** The clock and signs of the phone over our bar: light ones on a dark bar. */
@Composable expect fun PhoneBar(dark: Boolean)
