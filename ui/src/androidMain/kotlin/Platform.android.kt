package im.savy.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Composable actual fun PhoneBack(enabled: Boolean, back: () -> Unit) = BackHandler(enabled, back)

@Composable actual fun PhoneBar(dark: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    SideEffect { WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !dark }
}
