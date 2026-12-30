package im.savy.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import im.savy.app.Space
import im.savy.app.account.Company
import im.savy.app.ui.LocalWords
import im.savy.app.ui.drawn
import im.savy.app.words.Block
import im.savy.app.words.Span
import im.savy.app.words.bare
import im.savy.app.words.read
import io.ktor.websocket.close
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path as FilePath

/** The organization whose page this is: faces and marks come from there. */
val LocalSpace = staticCompositionLocalOf<Space?> { null }

/** A page: the bar in the organization's colours, and the sheet that lies over it. [bare] = the sheet alone, where every line counts; it stays the same sheet, or a field in it would lose the keyboard. */
@Composable
fun Page(bar: @Composable () -> Unit, bare: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val top = LocalBar.current ?: MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(top.surfaceContainer)) {
        if (bare) Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) else bar()
        // Its corners are painted over it: cut out of a talk that scrolls they would cost every picture.
        val behind = top.surfaceContainer
        Surface(Modifier.weight(1f).fillMaxWidth().clipToBounds().drawWithCache {
            val r = 22.dp.toPx(); val w = size.width
            val corners = Path().apply { moveTo(0f, 0f); lineTo(r, 0f); arcTo(Rect(0f, 0f, 2 * r, 2 * r), 270f, -90f, false); close(); moveTo(w, 0f); lineTo(w, r); arcTo(Rect(w - 2 * r, 0f, w, 2 * r), 0f, -90f, false); close() }
            onDrawWithContent { drawContent(); if (!bare) drawPath(corners, behind) }
        }, color = MaterialTheme.colorScheme.background) { Column(Modifier.fillMaxSize(), content = content) }
    }
}

/** The bar on top, in the colours the organization's own page has there. [large] = the first page: its name stands as a headline. [press] = what the whole of it does; the clock and signs of the phone above are not part of that. */
@Composable
fun Bar(title: String, below: String = "", back: (() -> Unit)? = null, titleTag: String = "title", large: Boolean = false, press: Modifier = Modifier, titlePress: (() -> Unit)? = null, titleSaid: String = "", start: @Composable () -> Unit = {}, end: @Composable RowScope.() -> Unit = {}) {
    val words = LocalWords.current
    MaterialTheme(LocalBar.current ?: MaterialTheme.colorScheme, typography = MaterialTheme.typography) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface) {
            Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).then(press).fillMaxWidth().heightIn(min = if (large) 72.dp else 60.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (back != null) Tap(Signs.back, words.back, onClick = back, modifier = Modifier.padding(horizontal = 4.dp)) else Box(Modifier.width(16.dp))
                start()
                Column(Modifier.weight(1f).then(if (titlePress == null) Modifier else Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = titleSaid, onClick = titlePress).testTag(titleTag).clearAndSetSemantics { text = AnnotatedString(title); stateDescription = below; role = Role.Button; heading(); onClick(titleSaid) { titlePress(); true } }).padding(vertical = 8.dp)) {
                    Text(title, if (titlePress != null) Modifier else Modifier.semantics { heading() }.testTag(titleTag), style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (below.isNotEmpty()) Text(below, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                end()
            }
        }
    }
}

/** A sign to press, with room for a finger; [said] = what it does. */
@Composable
fun Tap(sign: ImageVector, said: String, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, size: Dp = 24.dp, onClick: () -> Unit) =
    Box(modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = said }, Alignment.Center) { Sign(sign, size, tint) }

/** Small pictures already read: a list that scrolls draws them at once. */
private object Small {
    private val kept = LinkedHashMap<String, ImageBitmap>()
    operator fun get(of: String) = kept[of]
    fun put(of: String, picture: ImageBitmap) { kept[of] = picture; while (kept.size > 200) kept.remove(kept.keys.first()) }
}

@Composable
private fun small(of: String, load: suspend () -> FilePath?): ImageBitmap? = produceState(Small[of], of) {
    value = Small[of]
    if (value == null && of.isNotEmpty()) value = load()?.let { at -> withContext(Dispatchers.Default) { drawn(at.toString(), 200) } }?.also { Small.put(of, it) }
}.value

private fun lettersOf(name: String) = name.split(' ', ',').mapNotNull { it.firstOrNull(Char::isLetterOrDigit) }.take(2).joinToString("") { it.uppercase() }.ifEmpty { "?" }

/** A person is round, a room and an organization have corners. Letters first: no picture waits for the network. */
@Composable
fun Face(name: String, id: Int, size: Dp = 40.dp, tint: Color? = null, photo: String = "", square: Boolean = false, ink: Color? = null) {
    val space = LocalSpace.current; val picture = small(photo) { space?.face(photo) }; val colour = tint ?: Color(im.savy.app.faceColour(id))
    Box(Modifier.size(size).clip(if (square) RoundedCornerShape(size * 0.3f) else CircleShape).background(colour).clearAndSetSemantics {}, Alignment.Center) {
        if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Letters(name, size, colour, ink)
    }
}

@Composable
private fun Letters(name: String, size: Dp, on: Color, ink: Color? = null) {
    // The field does not grow with the phone's letters, so its own do not either. A light colour of a skin or a project carries dark letters.
    val density = LocalDensity.current
    Text(remember(name) { lettersOf(name) }, color = ink ?: if (on.luminance() > 0.3f) Color(0xFF0F172A) else Color.White, fontSize = with(density) { (size * 0.36f).toSp() }, lineHeight = with(density) { (size * 0.4f).toSp() }, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

/** The mark of an organization as its own page shows it, or its letters in its colour. */
@Composable
fun Mark(space: Space, company: Company, size: Dp = 44.dp) = Mark(company.name, company.logo, size, colour(company.about.colours.let { if (it.mode == "dark") it.dark else it.light }["primary"]) ?: MaterialTheme.colorScheme.primary) { space.face(company.logo) }

@Composable
fun Mark(name: String, mark: String, size: Dp, tint: Color, load: suspend () -> FilePath?) {
    val picture = small(mark, load); val how = remember(picture) { picture?.let(::groundOf) }
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(how?.ground ?: tint).clearAndSetSemantics {}, Alignment.Center) {
        if (picture == null || how == null) Letters(name, size, tint)
        else Image(picture, null, Modifier.fillMaxSize().padding(if (how.fills) 0.dp else size * 0.14f), contentScale = if (how.fills) ContentScale.Crop else ContentScale.Fit)
    }
}

class Ground(val ground: Color, val fills: Boolean)

/** A mark that leaves its corners free stands on white, a white one on dark; one with a ground of its own fills the field. */
fun groundOf(picture: ImageBitmap): Ground? = runCatching {
    val dots = picture.toPixelMap(); var seen = 0; var light = 0f
    for (i in 0 until 16) for (j in 0 until 16) { val dot = dots[(dots.width - 1) * i / 15, (dots.height - 1) * j / 15]; if (dot.alpha > 0.5f) { seen++; light += dot.luminance() } }
    val free = listOf(dots[0, 0], dots[dots.width - 1, 0], dots[0, dots.height - 1], dots[dots.width - 1, dots.height - 1]).any { it.alpha < 0.5f }
    Ground(if (seen > 0 && light / seen > 0.8f && free) Color(0xFF0F172A) else Color.White, !free)
}.getOrNull()

/** The words of a message as they were meant. */
@Composable
fun Read(blocks: List<Block>, me: Int, style: TextStyle = MaterialTheme.typography.bodyLarge) {
    val colours = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (block in blocks) when (block) {
            is Block.Text -> Text(styled(block.words, me), style = if (block.heading > 0) (if (block.heading < 3) MaterialTheme.typography.titleMedium else style).copy(fontWeight = FontWeight.SemiBold) else style)
            is Block.Item -> Row(Modifier.padding(start = (block.level * 16).dp)) { Text(block.mark, Modifier.width(if (block.mark.length > 2) 30.dp else 20.dp), style = style); Text(styled(block.words, me), style = style) }
            is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) { Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(colours.outline)); Column(Modifier.padding(start = 10.dp)) { Read(block.blocks, me, style.copy(color = colours.onSurfaceVariant)) } }
            is Block.Code -> Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colours.background).horizontalScroll(rememberScrollState()).padding(10.dp)) {
                // A line without an end is wider than a screen can be measured.
                Text(remember(block) { block.text.split('\n').joinToString("\n") { line -> line.chunked(500).joinToString("\n") } }, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, color = colours.onSurface)
            }
            is Block.Table -> Table(block, me)
            Block.Rule -> HorizontalDivider()
        }
    }
}

@Composable
private fun Table(table: Block.Table, me: Int) {
    val letters = LocalDensity.current.fontScale
    val widths = remember(table, letters) { (0 until table.rows.maxOf { it.size }).map { c -> (table.rows.maxOf { r -> r.getOrNull(c)?.sumOf { it.text.length } ?: 0 } * 8.5f * letters + 20).coerceIn(48f, 220 * letters).dp } }
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        table.rows.forEachIndexed { n, row ->
            Row { row.forEachIndexed { c, cell -> Text(styled(cell, me), Modifier.width(widths[c]).padding(horizontal = 6.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = if (n == 0) FontWeight.SemiBold else null) } }
            HorizontalDivider(Modifier.width(widths.fold(0.dp) { a, w -> a + w }))
        }
    }
}

@Composable
private fun styled(spans: List<Span>, me: Int): AnnotatedString {
    val colours = MaterialTheme.colorScheme
    return remember(spans, me, colours) {
        buildAnnotatedString {
            for (s in spans) {
                val named = s.mention
                val look = SpanStyle(
                    fontWeight = if (s.bold || named != null) FontWeight.SemiBold else null, fontStyle = if (s.italic) FontStyle.Italic else null,
                    textDecoration = if (s.struck) TextDecoration.LineThrough else null, fontFamily = if (s.code) FontFamily.Monospace else null,
                    background = if (s.code) colours.background else if (named != null && (named.id == me || named.id == 0)) colours.primaryContainer else Color.Unspecified,
                    color = if (named != null) colours.onPrimaryContainer else Color.Unspecified,
                )
                val to = s.link
                if (to == null) withStyle(look) { append(s.text) }
                else withLink(LinkAnnotation.Url(to, TextLinkStyles(look.copy(color = colours.onPrimaryContainer, textDecoration = TextDecoration.Underline)))) { append(s.text) }
            }
        }
    }
}
