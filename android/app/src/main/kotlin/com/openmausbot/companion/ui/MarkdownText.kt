package com.openmausbot.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmausbot.companion.core.Markdown
import com.openmausbot.companion.core.MarkdownBlock
import com.openmausbot.companion.core.TableAlignment

/**
 * Bot replies, rendered — the port of `ios/App/MarkdownText.swift`.
 *
 * `Markdown.blocks` (`:core`) does the splitting; this draws each block and hands
 * the inline run to [InlineMarkdown], which knows emphasis, code spans,
 * strikethrough and links. Links are tappable, which is most of why this is worth
 * doing at all — a reply full of sources was otherwise a wall of bracketed URLs.
 *
 * Only bot messages get this. The desktop makes the same split: what you typed is
 * shown as you typed it, because markdown you did not intend is worse than
 * markdown you did.
 */
@Composable
fun MarkdownText(
    source: String,
    modifier: Modifier = Modifier,
    /**
     * Draws a caret after the last block. The streaming bubble sets this so the
     * live reply and the settled one are the same view with the same layout — a
     * caret bolted on outside would sit on its own line the moment the reply ends
     * in a list item.
     */
    caret: Boolean = false,
    /**
     * Where a tapped link goes. Null hands every link to the system; a chat
     * supplies this so a bot's desktop path is fetched through the computer
     * instead of handed to a browser that cannot reach it.
     */
    openLink: ((String) -> Unit)? = null,
) {
    val blocks = Markdown.blocks(source)
    CompositionLocalProvider(LocalLinkOpener provides openLink) {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            blocks.forEachIndexed { index, block ->
                MarkdownBlockView(block, tail = caret && index == blocks.lastIndex)
            }
        }
    }
}

/** The opener [MarkdownText] was given, reachable from every block's inline run. */
private val LocalLinkOpener = compositionLocalOf<((String) -> Unit)?> { null }

@Composable
private fun MarkdownBlockView(block: MarkdownBlock, tail: Boolean) {
    val muted = secondaryTint
    when (block) {
        is MarkdownBlock.Paragraph ->
            Text(inline(block.text, tail, muted), fontSize = 17.sp)

        is MarkdownBlock.Heading ->
            // Three sizes, not six. A chat bubble is not a document, and an h4
            // that looks exactly like body text is a heading that failed.
            Text(
                text = inline(block.text, tail, muted),
                fontSize = when {
                    block.level <= 1 -> 21.sp
                    block.level == 2 -> 19.sp
                    else -> 17.sp
                },
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 2.dp),
            )

        is MarkdownBlock.Bullet -> MarkerRow("•", block.indent, block.text, tail, muted)

        is MarkdownBlock.Ordered -> MarkerRow("${block.number}.", block.indent, block.text, tail, muted)

        is MarkdownBlock.Quote ->
            Row(
                modifier = Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(muted.copy(alpha = 0.4f), RoundedCornerShape(1.5.dp)),
                )
                Text(inline(block.text, tail, muted), fontSize = 17.sp, color = muted)
            }

        is MarkdownBlock.Code ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(muted.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                block.language?.takeIf { it.isNotEmpty() }?.let {
                    Text(
                        text = it,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        color = muted,
                    )
                }
                // Horizontal scroll rather than wrapping: wrapped code is harder
                // to read than code you have to push sideways, and indentation is
                // most of what a snippet is saying.
                // Selection is the caller's to grant. A chat bubble does not: its
                // long press belongs to the message menu.
                Text(
                    text = buildAnnotatedString {
                        append(block.text)
                        appendCaret(tail, muted)
                    },
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                )
            }

        is MarkdownBlock.Table -> TableGrid(block, tail, muted)

        MarkdownBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = 2.dp))
    }
}

/**
 * A table inside a reply, scrolled sideways when it is wider than the bubble.
 *
 * The children go in as [tableGridMeasurePolicy] expects them — headings, rules,
 * then cells row by row — which is also the order a screen reader takes them in.
 * A long cell wraps at [TABLE_CELL_MAX_WIDTH], so one sentence in a table does
 * not push the next column a screen away.
 */
@Composable
private fun TableGrid(table: MarkdownBlock.Table, tail: Boolean, muted: Color) {
    val columns = table.headers.size
    Layout(
        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        content = {
            table.headers.forEachIndexed { column, header ->
                TableCell(
                    text = header,
                    alignment = table.alignments[column],
                    tail = tail && table.rows.isEmpty() && column == columns - 1,
                    muted = muted,
                    weight = FontWeight.SemiBold,
                )
            }
            repeat(columns) { HorizontalDivider(color = muted.copy(alpha = 0.4f)) }
            table.rows.forEachIndexed { index, row ->
                row.forEachIndexed { column, cell ->
                    TableCell(
                        text = cell,
                        alignment = table.alignments[column],
                        tail = tail && index == table.rows.lastIndex && column == columns - 1,
                        muted = muted,
                    )
                }
            }
        },
        measurePolicy = tableGridMeasurePolicy(
            columnCount = columns,
            minColumnWidth = 24.dp,
            columnGap = 16.dp,
            rowGap = 8.dp,
            alignment = { column ->
                when (table.alignments[column]) {
                    TableAlignment.LEADING -> Alignment.Start
                    TableAlignment.CENTER -> Alignment.CenterHorizontally
                    TableAlignment.TRAILING -> Alignment.End
                }
            },
        ),
    )
}

@Composable
private fun TableCell(
    text: String,
    alignment: TableAlignment,
    tail: Boolean,
    muted: Color,
    weight: FontWeight? = null,
) {
    Text(
        text = inline(text, tail, muted),
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = weight,
        textAlign = when (alignment) {
            TableAlignment.LEADING -> TextAlign.Start
            TableAlignment.CENTER -> TextAlign.Center
            TableAlignment.TRAILING -> TextAlign.End
        },
        modifier = Modifier.widthIn(max = TABLE_CELL_MAX_WIDTH),
    )
}

private val TABLE_CELL_MAX_WIDTH = 140.dp

@Composable
private fun MarkerRow(symbol: String, indent: Int, text: String, tail: Boolean, muted: Color) {
    Row(
        modifier = Modifier.padding(start = (indent * 14).dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = symbol,
            fontSize = 17.sp,
            color = muted,
            modifier = Modifier.widthIn(min = 16.dp),
        )
        Text(inline(text, tail, muted), fontSize = 17.sp)
    }
}

@Composable
private fun inline(text: String, tail: Boolean, muted: Color): AnnotatedString {
    val linkColor = MaterialTheme.colorScheme.primary
    val opener = LocalLinkOpener.current
    return buildAnnotatedString {
        for (span in InlineMarkdown.parse(text)) {
            val style = SpanStyle(
                fontWeight = if (InlineStyle.BOLD in span.styles) FontWeight.Bold else null,
                fontStyle = if (InlineStyle.ITALIC in span.styles) FontStyle.Italic else null,
                fontFamily = if (InlineStyle.CODE in span.styles) FontFamily.Monospace else null,
                textDecoration = if (InlineStyle.STRIKE in span.styles) TextDecoration.LineThrough else null,
            )
            // An empty destination is a legal link (`[x]()`), but there is
            // nothing to open — render the label and leave it inert rather than
            // handing the UriHandler a blank URI.
            val url = span.link?.takeIf { it.isNotBlank() }
            if (url == null) {
                withStyle(style) { append(span.text) }
            } else {
                withLink(
                    LinkAnnotation.Url(
                        url,
                        TextLinkStyles(
                            style = style.copy(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                            ),
                        ),
                        // With an opener the UriHandler is never consulted.
                        linkInteractionListener = opener?.let { open -> LinkInteractionListener { open(url) } },
                    ),
                ) { append(span.text) }
            }
        }
        appendCaret(tail, muted)
    }
}

/**
 * A figure space then a block, so the caret sits off the last glyph rather than
 * touching it. It does not blink, deliberately — a caret that blinks twice and
 * stops looks more broken than one that never blinks.
 */
private fun androidx.compose.ui.text.AnnotatedString.Builder.appendCaret(tail: Boolean, muted: Color) {
    if (!tail) return
    withStyle(SpanStyle(color = muted)) { append(" ▍") }
}
