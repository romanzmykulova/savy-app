package im.savy.app.ui

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect

@Composable actual fun PhoneBack(enabled: Boolean, back: () -> Unit) = BackHandler(enabled, back)

@Composable actual fun PhoneBar(dark: Boolean, pageDark: Boolean) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    // Android asks again whenever something of the phone changes (letters, night), and by the phone's own look: so it is told ours.
    SideEffect { activity.enableEdgeToEdge(SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }, SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { pageDark }) }
}
