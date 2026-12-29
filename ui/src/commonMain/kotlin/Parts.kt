package im.savy.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import im.savy.app.words.Block
import im.savy.app.words.Span

/** The bar on top, in the colours the company's own page has there. */
@Composable
fun Bar(title: String, below: String = "", back: (() -> Unit)? = null, titleTag: String = "title", start: @Composable () -> Unit = {}, end: @Composable RowScope.() -> Unit = {}) {
    val words = LocalWords.current
    MaterialTheme(LocalBar.current ?: MaterialTheme.colorScheme) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface) {
            Column {
                Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).fillMaxWidth().heightIn(min = 56.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (back != null) TextButton(back, Modifier.size(56.dp).semantics { contentDescription = words.back }) { Text("←", Modifier.clearAndSetSemantics {}, fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurface) } else Box(Modifier.width(16.dp))
                    start()
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text(title, Modifier.semantics { heading() }.testTag(titleTag), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (below.isNotEmpty()) Text(below, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    end()
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

/** A face of letters: no picture waits for the network. */
@Composable
fun Face(name: String, id: Int, size: Dp = 40.dp, tint: Color? = null) {
    val letters = remember(name) { name.split(' ', ',').mapNotNull { it.firstOrNull(Char::isLetterOrDigit) }.take(2).joinToString("") { it.uppercase() }.ifEmpty { "?" } }
    Box(Modifier.size(size).clip(CircleShape).background(tint ?: Color(im.savy.app.faceColour(id))).clearAndSetSemantics {}, Alignment.Center) {
        // The circle does not grow with the phone's letters, so its own do not either.
        val density = androidx.compose.ui.platform.LocalDensity.current
        // A light colour of a skin or a project carries dark letters.
        Text(letters, color = if ((tint?.luminance() ?: 0f) > 0.3f) Color(0xFF0F172A) else Color.White, fontSize = with(density) { (size * 0.36f).toSp() }, lineHeight = with(density) { (size * 0.4f).toSp() }, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** The words of a message as they were meant. */
@Composable
fun Read(blocks: List<Block>, me: Int, style: TextStyle = MaterialTheme.typography.bodyLarge) {
    val colours = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (block in blocks) when (block) {
            is Block.Text -> Text(styled(block.words, me), style = if (block.heading > 0) (if (block.heading < 3) MaterialTheme.typography.titleMedium else style).copy(fontWeight = FontWeight.SemiBold) else style)
            is Block.Item -> Row(Modifier.padding(start = (block.level * 16).dp)) { Text(block.mark, Modifier.width(if (block.mark.length > 2) 30.dp else 20.dp), style = style); Text(styled(block.words, me), style = style) }
            is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) { Box(Modifier.width(3.dp).fillMaxHeight().background(colours.outline)); Column(Modifier.padding(start = 10.dp)) { Read(block.blocks, me, style.copy(color = colours.onSurfaceVariant)) } }
            is Block.Code -> Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colours.background).horizontalScroll(rememberScrollState()).padding(10.dp)) {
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
