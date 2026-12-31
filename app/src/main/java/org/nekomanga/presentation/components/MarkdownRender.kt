package org.nekomanga.presentation.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.coil3.Coil3ImageTransformerImpl
import com.mikepenz.markdown.compose.LocalBulletListHandler
import com.mikepenz.markdown.compose.Markdown
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownBulletList
import com.mikepenz.markdown.compose.elements.MarkdownDivider
import com.mikepenz.markdown.compose.elements.MarkdownOrderedList
import com.mikepenz.markdown.compose.elements.MarkdownTable
import com.mikepenz.markdown.compose.elements.MarkdownTableHeader
import com.mikepenz.markdown.compose.elements.MarkdownTableRow
import com.mikepenz.markdown.compose.elements.listDepth
import com.mikepenz.markdown.model.DefaultMarkdownColors
import com.mikepenz.markdown.model.DefaultMarkdownInlineContent
import com.mikepenz.markdown.model.DefaultMarkdownTypography
import com.mikepenz.markdown.model.MarkdownAnnotator
import com.mikepenz.markdown.model.MarkdownColors
import com.mikepenz.markdown.model.MarkdownPadding
import com.mikepenz.markdown.model.MarkdownState
import com.mikepenz.markdown.model.MarkdownTypography
import com.mikepenz.markdown.model.NoOpImageTransformerImpl
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.model.rememberMarkdownState
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.MarkdownFlavourDescriptor
import org.intellij.markdown.flavours.commonmark.CommonMarkFlavourDescriptor
import org.intellij.markdown.flavours.commonmark.CommonMarkMarkerProcessor
import org.intellij.markdown.flavours.gfm.table.GitHubTableMarkerProvider
import org.intellij.markdown.parser.MarkerProcessor
import org.intellij.markdown.parser.MarkerProcessorFactory
import org.intellij.markdown.parser.ProductionHolder
import org.intellij.markdown.parser.constraints.CommonMarkdownConstraints
import org.intellij.markdown.parser.constraints.MarkdownConstraints
import org.intellij.markdown.parser.markerblocks.MarkerBlockProvider
import org.intellij.markdown.parser.markerblocks.providers.HtmlBlockProvider
import org.intellij.markdown.parser.markerblocks.providers.LinkReferenceDefinitionProvider
import org.nekomanga.presentation.theme.Size

const val MARKDOWN_INLINE_IMAGE_TAG = "MARKDOWN_INLINE_IMAGE"

/**
 * The renderer drops inline html tokens, so `[Original Webtoon <Webtoon kakao>](url)` would lose
 * everything from `<` on. MangaDex shows such tags as plain text, and html blocks are already
 * rendered as text (see [SimpleMarkdownMarkerProcessor]), so inline tags get the same treatment,
 * with html line breaks (`<br>`, `<br/>`, `<br />`) converted into newlines.
 */
internal val NekoMarkdownAnnotator: MarkdownAnnotator =
    markdownAnnotator(
        annotate = { content, child ->
            if (child.type == MarkdownTokenTypes.HTML_TAG) {
                val tag = child.getTextInNode(content)
                if (tag.isHtmlLineBreak()) {
                    append('\n')
                } else {
                    append(tag)
                }
                true
            } else {
                false
            }
        },
    )

private fun CharSequence.isHtmlLineBreak(): Boolean {
    val trimmed = trim()
    if (!trimmed.startsWith("<br", ignoreCase = true) || !trimmed.endsWith(">")) return false
    val remainder = trimmed.substring(3, trimmed.length - 1).trim()
    return remainder.isEmpty() || remainder == "/"
}

@Composable
fun MarkdownRender(
    content: String,
    modifier: Modifier = Modifier,
    flavour: MarkdownFlavourDescriptor = SimpleMarkdownFlavourDescriptor,
    annotator: MarkdownAnnotator = NekoMarkdownAnnotator,
    loadImages: Boolean = true,
) {
    Markdown(
        markdownState =
            rememberMarkdownState(
                content = content,
                flavour = flavour,
                immediate = true,
            ),
        annotator = annotator,
        colors = getMarkdownColors(),
        typography = getMarkdownTypography(),
        padding = getMarkdownPadding(),
        components = markdownComponents,
        imageTransformer =
            remember(loadImages) {
                if (loadImages) Coil3ImageTransformerImpl else NoOpImageTransformerImpl()
            },
        inlineContent = getMarkdownInlineContent(),
        modifier = modifier,
    )
}

@Composable
fun MarkdownRender(
    markdownState: MarkdownState,
    modifier: Modifier = Modifier,
    annotator: MarkdownAnnotator = NekoMarkdownAnnotator,
    loadImages: Boolean = true,
) {
    Markdown(
        markdownState = markdownState,
        annotator = annotator,
        colors = getMarkdownColors(),
        typography = getMarkdownTypography(),
        padding = getMarkdownPadding(),
        components = markdownComponents,
        imageTransformer =
            remember(loadImages) {
                if (loadImages) Coil3ImageTransformerImpl else NoOpImageTransformerImpl()
            },
        inlineContent = getMarkdownInlineContent(),
        modifier = modifier,
    )
}

@Composable
@ReadOnlyComposable
private fun getMarkdownColors(): MarkdownColors {
    val codeBackground = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
    return DefaultMarkdownColors(
        text = MaterialTheme.colorScheme.onSurface.copy(alpha = NekoColors.mediumAlphaLowContrast),
        codeBackground = codeBackground,
        inlineCodeBackground = codeBackground,
        dividerColor = MaterialTheme.colorScheme.outlineVariant,
        tableBackground = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
        highlightText = MaterialTheme.colorScheme.onSecondaryContainer,
        highlightBackground = MaterialTheme.colorScheme.secondaryContainer,
    )
}

@Composable
@ReadOnlyComposable
fun getMarkdownLinkStyle() =
    MaterialTheme.typography.bodyLarge.copy(
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
    )

@Composable
@ReadOnlyComposable
private fun getMarkdownTypography(): MarkdownTypography {
    val link = getMarkdownLinkStyle()
    return DefaultMarkdownTypography(
        h1 = MaterialTheme.typography.headlineMedium,
        h2 = MaterialTheme.typography.headlineSmall,
        h3 = MaterialTheme.typography.titleLarge,
        h4 = MaterialTheme.typography.titleMedium,
        h5 = MaterialTheme.typography.titleSmall,
        h6 = MaterialTheme.typography.bodyLarge,
        text = MaterialTheme.typography.bodyLarge,
        code = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
        inlineCode = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
        quote = MaterialTheme.typography.bodyLarge.plus(SpanStyle(fontStyle = FontStyle.Italic)),
        paragraph = MaterialTheme.typography.bodyLarge,
        ordered = MaterialTheme.typography.bodyLarge,
        bullet = MaterialTheme.typography.bodyLarge,
        list = MaterialTheme.typography.bodyLarge,
        textLink = TextLinkStyles(style = link.toSpanStyle()),
        table = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
private fun getMarkdownPadding(): MarkdownPadding =
    markdownPadding(
        block = 2.dp,
        blockQuote = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
        blockQuoteBar =
            PaddingValues.Absolute(
                left = 4.dp,
                top = 2.dp,
                right = 4.dp,
                bottom = 2.dp,
            ),
        blockQuoteText = PaddingValues(vertical = 4.dp),
        codeBlock = PaddingValues(8.dp),
        list = 0.dp,
        listIndent = 8.dp,
        listItemBottom = 0.dp,
        listItemTop = 0.dp,
    )

private val markdownComponents =
    markdownComponents(
        horizontalRule = {
            MarkdownDivider(modifier = Modifier.padding(vertical = Size.extraTiny).fillMaxWidth())
        },
        orderedList = { ol ->
            MarkdownOrderedList(
                content = ol.content,
                node = ol.node,
                style = ol.typography.ordered,
                depth = ol.listDepth,
                markerModifier = { Modifier.alignBy(FirstBaseline) },
                listModifier = { Modifier.alignBy(FirstBaseline) },
            )
        },
        unorderedList = { ul ->
            val markers = listOf("•", "◦", "▸", "▹")

            CompositionLocalProvider(
                LocalBulletListHandler provides
                    { _, _, _, _, _ ->
                        "${markers[ul.listDepth % markers.size]} "
                    },
            ) {
                MarkdownBulletList(
                    content = ul.content,
                    node = ul.node,
                    style = ul.typography.bullet,
                    markerModifier = { Modifier.alignBy(FirstBaseline) },
                    listModifier = { Modifier.alignBy(FirstBaseline) },
                )
            }
        },
        table = { t ->
            MarkdownTable(
                content = t.content,
                node = t.node,
                style = t.typography.text,
                headerBlock = { content, header, tableWidth, style ->
                    MarkdownTableHeader(
                        content = content,
                        header = header,
                        tableWidth = tableWidth,
                        style = style,
                        maxLines = Int.MAX_VALUE,
                    )
                },
                rowBlock = { content, header, tableWidth, style ->
                    MarkdownTableRow(
                        content = content,
                        header = header,
                        tableWidth = tableWidth,
                        style = style,
                        maxLines = Int.MAX_VALUE,
                    )
                },
            )
        },
    )

@Composable
@ReadOnlyComposable
private fun getMarkdownInlineContent() =
    DefaultMarkdownInlineContent(
        inlineContent =
            mapOf(
                MARKDOWN_INLINE_IMAGE_TAG to
                    InlineTextContent(
                        placeholder =
                            Placeholder(
                                width = MaterialTheme.typography.bodyMedium.fontSize * 1.25,
                                height = MaterialTheme.typography.bodyMedium.fontSize * 1.25,
                                placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                            ),
                        children = {
                            Icon(
                                imageVector = Icons.Outlined.Image,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                    ),
            ),
    )

object SimpleMarkdownFlavourDescriptor : CommonMarkFlavourDescriptor() {
    override val markerProcessorFactory: MarkerProcessorFactory = SimpleMarkdownProcessFactory
}

private object SimpleMarkdownProcessFactory : MarkerProcessorFactory {
    override fun createMarkerProcessor(productionHolder: ProductionHolder): MarkerProcessor<*> {
        return SimpleMarkdownMarkerProcessor(productionHolder, CommonMarkdownConstraints.BASE)
    }
}

/**
 * Like `CommonMarkFlavour`, but with html blocks and reference links removed and table support
 * added
 */
private class SimpleMarkdownMarkerProcessor(
    productionHolder: ProductionHolder,
    constraints: MarkdownConstraints,
) : CommonMarkMarkerProcessor(productionHolder, constraints) {
    override fun getMarkerBlockProviders(): List<MarkerBlockProvider<StateInfo>> {
        return super.getMarkerBlockProviders().filter { provider ->
            provider !is HtmlBlockProvider && provider !is LinkReferenceDefinitionProvider
        } + GitHubTableMarkerProvider()
    }
}
