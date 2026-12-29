package im.savy.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import im.savy.app.account.Colours

// The CRM's base skin (`--crm-*`): before the first company, and for what a company's colours do not say.
private val baseLight = mapOf(
    "primary" to "#2563eb", "text-on-primary" to "#ffffff", "primary-soft" to "#d9e4f9", "primary-text" to "#1e40af", "bg" to "#ffffff", "bg-alt" to "#eef2f7", "surface" to "#ffffff",
    "surface-2" to "#f1f5f9", "border" to "#e2e8f0", "border-strong" to "#64748b", "text" to "#1e293b", "text-secondary" to "#475569", "text-muted" to "#64748b", "danger" to "#dc2626", "danger-soft" to "#fee2e2",
)
private val baseDark = mapOf(
    "primary" to "#60a5fa", "text-on-primary" to "#0f172a", "primary-soft" to "#283c57", "primary-text" to "#93bbfd", "bg" to "#0f172a", "bg-alt" to "#0a1020", "surface" to "#0f172a",
    "surface-2" to "#334155", "border" to "#334155", "border-strong" to "#94a3b8", "text" to "#f1f5f9", "text-secondary" to "#cbd5e1", "text-muted" to "#94a3b8", "danger" to "#f87171", "danger-soft" to "#452a35",
)

/** `#rrggbb` or `#rrggbbaa`; null = that was no colour. */
fun colour(hex: String?): Color? {
    val n = hex?.removePrefix("#")?.takeIf { it.length == 6 || it.length == 8 }?.toLongOrNull(16) ?: return null
    return if (hex.length == 7) Color(0xFF000000 or n) else Color((n and 0xFF shl 24) or (n shr 8))
}

/** One look of a skin as the parts of Material the app draws with. */
class Look(said: Map<String, String>, val dark: Boolean) {
    private val base = if (dark) baseDark else baseLight
    // A colour that lets what is behind it through is laid on the surface once: text stands on what is seen.
    private val ground = colour(said["surface"]) ?: colour(base["surface"])!!
    private val of: (String) -> Color = { name -> (colour(said[name]) ?: colour(base[name])!!).compositeOver(ground) }
    val scheme: ColorScheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = of("primary"), onPrimary = of("text-on-primary"), primaryContainer = of("primary-soft"), onPrimaryContainer = of("primary-text"),
        secondaryContainer = of("primary-soft"), onSecondaryContainer = of("primary-text"),
        background = of("bg"), onBackground = of("text"), surface = of("surface"), onSurface = of("text"), surfaceVariant = of("surface-2"), onSurfaceVariant = of("text-secondary"),
        surfaceContainer = of("bg-alt"), surfaceContainerLow = of("surface"), surfaceContainerHigh = of("surface-2"), surfaceContainerHighest = of("surface-2"),
        outline = of("border-strong"), outlineVariant = of("border"), error = of("danger"), errorContainer = of("danger-soft"), onErrorContainer = of("text"),
    )
}

/** The phone's own letters, set for reading: no air between them, and one step from each size to the next. */
private val letters = Typography().let { base ->
    fun TextStyle.set(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, air: Float = 0f) = copy(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = air.sp)
    base.copy(
        headlineMedium = base.headlineMedium.set(30, 36, FontWeight.Bold, -0.4f), titleLarge = base.titleLarge.set(21, 26, FontWeight.Bold, -0.2f),
        titleMedium = base.titleMedium.set(17, 22, FontWeight.SemiBold, -0.1f), titleSmall = base.titleSmall.set(14, 19, FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.set(16, 22), bodyMedium = base.bodyMedium.set(15, 20), bodySmall = base.bodySmall.set(13, 17),
        labelLarge = base.labelLarge.set(15, 20, FontWeight.SemiBold), labelMedium = base.labelMedium.set(12, 16, FontWeight.SemiBold), labelSmall = base.labelSmall.set(11, 14, FontWeight.SemiBold),
    )
}

/**
 * What the person wrote themselves stands on the organization's own colour; in the dark on a deep shade of it, the full one would glare.
 * Everything drawn on it, links and code too, takes the ink the CRM found readable there.
 */
fun ColorScheme.mine(dark: Boolean): ColorScheme = if (dark) {
    val ground = listOf(0.34f, 0.26f, 0.18f, 0.1f).map { lerp(primaryContainer, primary, it) }.firstOrNull { apart(onSurface, it) >= 5.5f } ?: primaryContainer
    copy(surfaceVariant = ground, onSurfaceVariant = onSurface, onPrimaryContainer = onSurface, outlineVariant = onSurface)
} else {
    val ground = primary; val ink = onPrimary
    copy(surfaceVariant = ground, onSurface = ink, onSurfaceVariant = ink, onPrimaryContainer = ink, outline = ink, outlineVariant = ink,
        // Away from the ink, so that what stands on it only gets clearer.
        background = lerp(ground, if (ink.luminance() > 0.5f) Color.Black else Color.White, 0.16f), primaryContainer = lerp(ground, if (ink.luminance() > 0.5f) Color.Black else Color.White, 0.22f))
}

/** How far two colours stand apart (WCAG): 4.5 is what small letters need. */
private fun apart(a: Color, b: Color): Float { val x = a.luminance() + 0.05f; val y = b.luminance() + 0.05f; return if (x > y) x / y else y / x }

/** What one's own messages are drawn in, worked out once for a skin. */
val LocalMine = staticCompositionLocalOf<ColorScheme?> { null }

/** The look of the bar on top: dark over a light page where the person has "mixed". */
val LocalBar = staticCompositionLocalOf<ColorScheme?> { null }

/** [colours] = the open company's, as its person has them there; [asPhone] = light and dark as the phone instead. */
@Composable
fun SavyTheme(colours: Colours = Colours(), asPhone: Boolean = false, isDark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val dark = if (asPhone || colours.mode.isEmpty()) isDark else colours.mode == "dark"
    val page = remember(colours, dark) { Look(if (dark) colours.dark else colours.light, dark) }
    val bar = remember(colours, page) { if (!asPhone && colours.mode == "mixed") Look(colours.dark, true) else page }
    PhoneBar(bar.dark, page.dark)
    CompositionLocalProvider(LocalBar provides bar.scheme, LocalMine provides remember(page) { page.scheme.mine(page.dark) }) { MaterialTheme(page.scheme, typography = letters, content = content) }
}
