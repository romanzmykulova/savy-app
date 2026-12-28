package im.savy.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// The CRM's own tokens (`--crm-*`), so that the app and the page look like one thing.
private val light = lightColorScheme(
    primary = Color(0xFF2563EB), onPrimary = Color.White, primaryContainer = Color(0xFFD9E4F9), onPrimaryContainer = Color(0xFF1E40AF),
    background = Color.White, onBackground = Color(0xFF1E293B), surface = Color.White, onSurface = Color(0xFF1E293B),
    surfaceVariant = Color(0xFFF1F5F9), onSurfaceVariant = Color(0xFF475569), outline = Color(0xFF64748B), outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626), errorContainer = Color(0xFFFEE2E2), onErrorContainer = Color(0xFF7F1D1D),
)
private val dark = darkColorScheme(
    primary = Color(0xFF60A5FA), onPrimary = Color(0xFF0F172A), primaryContainer = Color(0xFF283C57), onPrimaryContainer = Color(0xFF93BBFD),
    background = Color(0xFF0F172A), onBackground = Color(0xFFF1F5F9), surface = Color(0xFF0F172A), onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF334155), onSurfaceVariant = Color(0xFFCBD5E1), outline = Color(0xFF94A3B8), outlineVariant = Color(0xFF334155),
    error = Color(0xFFF87171), errorContainer = Color(0xFF452A35), onErrorContainer = Color(0xFFFECACA),
)

@Composable
fun SavyTheme(isDark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) = MaterialTheme(if (isDark) dark else light, content = content)
