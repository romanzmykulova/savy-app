package im.savy.app.ui

import androidx.compose.runtime.Composable

@Composable actual fun PhoneBack(enabled: Boolean, back: () -> Unit) {}
// The bar follows the phone's own look until the first round on a simulator says what it needs.
@Composable actual fun PhoneBar(dark: Boolean, pageDark: Boolean) {}
