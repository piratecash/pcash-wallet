@file:Suppress("PackageNaming")

package cash.p.terminal.modules.transactions.poison_status

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cash.p.terminal.strings.helpers.AddressDisplayParts
import cash.p.terminal.strings.helpers.SmartMiddleFinder
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

private const val SMART_MIDDLE_INLINE_ID = "smart_middle_pill"
private val PILL_CORNER_RADIUS = 4.dp
private val PILL_INNER_H_PADDING = 3.dp
private val PILL_OUTER_H_MARGIN = 2.dp

@Composable
fun SmartMiddleHighlightPill(
    fragment: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(PILL_CORNER_RADIUS))
            .background(ComposeAppTheme.colors.brandDefault18)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = PILL_INNER_H_PADDING),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = fragment,
            style = style,
            color = ComposeAppTheme.colors.brandDefault,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private data class AddressTextConfig(
    val style: TextStyle,
    val color: Color,
    val pillStyle: TextStyle,
    val textAlign: TextAlign,
    val maxLines: Int,
    val overflow: TextOverflow,
)

@Composable
fun SmartMiddleAddressText(
    parts: AddressDisplayParts,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    prefix: String = "",
    suffix: String = "",
    compact: Boolean = false,
    textAlign: TextAlign = TextAlign.Start,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    pillStyle: TextStyle = ComposeAppTheme.typography.subhead2,
    onHighlightClick: (() -> Unit)? = null,
) {
    val config = AddressTextConfig(style, color, pillStyle, textAlign, maxLines, overflow)
    val highlight = parts.highlight
    when {
        compact -> CompactSmartMiddleAddressText(
            parts = parts,
            prefix = prefix,
            suffix = suffix,
            config = config,
            modifier = modifier,
            onHighlightClick = onHighlightClick,
        )
        highlight == null -> Text(
            text = wrapIsolatedAddress(prefix, parts.scheme + parts.before + parts.after, suffix),
            style = style,
            color = color,
            textAlign = textAlign,
            maxLines = maxLines,
            overflow = overflow,
            modifier = modifier,
        )
        else -> InlineSmartMiddleAddressText(
            parts = parts,
            highlight = highlight,
            prefix = prefix,
            suffix = suffix,
            config = config,
            modifier = modifier,
            onHighlightClick = onHighlightClick,
        )
    }
}

@Composable
private fun CompactSmartMiddleAddressText(
    parts: AddressDisplayParts,
    prefix: String,
    suffix: String,
    config: AddressTextConfig,
    modifier: Modifier = Modifier,
    onHighlightClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (config.textAlign == TextAlign.End) Arrangement.End else Arrangement.Start,
    ) {
        if (prefix.isNotEmpty()) {
            EllipsizedEdgeText(text = prefix, config = config)
        }
        CompactLtrAddressBody(
            parts = parts,
            config = config,
            onHighlightClick = onHighlightClick,
        )
        if (suffix.isNotEmpty()) {
            EllipsizedEdgeText(text = suffix, config = config)
        }
    }
}

@Composable
private fun RowScope.EllipsizedEdgeText(
    text: String,
    config: AddressTextConfig,
) {
    Text(
        text = text,
        style = config.style,
        color = config.color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f, fill = false),
    )
}

@Composable
private fun CompactLtrAddressBody(
    parts: AddressDisplayParts,
    config: AddressTextConfig,
    onHighlightClick: (() -> Unit)? = null,
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (parts.scheme.isNotEmpty()) {
                EllipsizedEdgeText(text = parts.scheme, config = config)
            }
            Text(
                text = parts.before,
                style = config.style,
                color = config.color,
                maxLines = 1,
                softWrap = false,
            )
            parts.highlight?.let { fragment ->
                Box(modifier = Modifier.padding(horizontal = PILL_OUTER_H_MARGIN)) {
                    SmartMiddleHighlightPill(
                        fragment = fragment,
                        style = config.pillStyle,
                        onClick = onHighlightClick,
                    )
                }
            }
            if (parts.after.isNotEmpty()) {
                Text(
                    text = parts.after,
                    style = config.style,
                    color = config.color,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun InlineSmartMiddleAddressText(
    parts: AddressDisplayParts,
    highlight: String,
    prefix: String,
    suffix: String,
    config: AddressTextConfig,
    modifier: Modifier = Modifier,
    onHighlightClick: (() -> Unit)? = null,
) {
    val inlineContent = rememberPillInlineContent(
        highlight = highlight,
        pillStyle = config.pillStyle,
        onHighlightClick = onHighlightClick,
    )
    val text = buildInlineAddressText(parts, highlight, prefix, suffix)
    Text(
        text = text,
        style = config.style,
        color = config.color,
        textAlign = config.textAlign,
        maxLines = config.maxLines,
        overflow = config.overflow,
        inlineContent = inlineContent,
        modifier = modifier,
    )
}

@Composable
private fun rememberPillInlineContent(
    highlight: String,
    pillStyle: TextStyle,
    onHighlightClick: (() -> Unit)? = null,
): Map<String, InlineTextContent> {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val horizontalChromePx = with(density) {
        (PILL_INNER_H_PADDING * 2 + PILL_OUTER_H_MARGIN * 2).toPx()
    }
    val pillLayout = remember(highlight, pillStyle, textMeasurer, density) {
        textMeasurer.measure(
            text = highlight,
            style = pillStyle,
            maxLines = 1,
            softWrap = false,
        )
    }
    val placeholderWidthSp = with(density) { (pillLayout.size.width + horizontalChromePx).toSp() }
    val placeholderHeightSp = with(density) { pillLayout.size.height.toSp() }

    return remember(highlight, pillStyle, onHighlightClick, placeholderWidthSp, placeholderHeightSp) {
        mapOf(
            SMART_MIDDLE_INLINE_ID to InlineTextContent(
                Placeholder(
                    width = placeholderWidthSp,
                    height = placeholderHeightSp,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = PILL_OUTER_H_MARGIN),
                    contentAlignment = Alignment.Center,
                ) {
                    SmartMiddleHighlightPill(
                        fragment = highlight,
                        style = pillStyle,
                        onClick = onHighlightClick,
                    )
                }
            }
        )
    }
}

private fun buildInlineAddressText(
    parts: AddressDisplayParts,
    highlight: String,
    prefix: String,
    suffix: String,
): AnnotatedString {
    val isolate = prefix.isNotEmpty() || suffix.isNotEmpty()
    return buildAnnotatedString {
        if (prefix.isNotEmpty()) append(prefix)
        if (isolate) append('\u2066')
        append(parts.scheme)
        append(parts.before)
        appendInlineContent(SMART_MIDDLE_INLINE_ID, highlight)
        append(parts.after)
        if (isolate) append('\u2069')
        if (suffix.isNotEmpty()) append(suffix)
    }
}

private fun wrapIsolatedAddress(prefix: String, address: String, suffix: String): String =
    if (prefix.isNotEmpty() || suffix.isNotEmpty()) {
        "$prefix\u2066$address\u2069$suffix"
    } else {
        address
    }

@Preview
@Composable
private fun SmartMiddleAddressTextPreview() {
    val evmAddress = "0x7a3B9c41De0f5c0ffee29d8b3a6e17f4E7c2d9A0"
    val bchAddress = "bitcoincash:qp492638477771234567890abcdef1234567lrhf"
    ComposeAppTheme {
        Column(
            modifier = Modifier
                .background(ComposeAppTheme.colors.backgroundBase)
                .padding(16.dp),
        ) {
            SmartMiddleAddressText(
                parts = SmartMiddleFinder.formatShortened(evmAddress, smartMiddleEnabled = true, compact = false),
                style = ComposeAppTheme.typography.body,
                color = ComposeAppTheme.colors.textPrimary,
                prefix = "to ",
                maxLines = 2,
                onHighlightClick = {},
            )
            VSpacer(12.dp)
            SmartMiddleAddressText(
                parts = SmartMiddleFinder.formatShortened(evmAddress, smartMiddleEnabled = true, compact = true),
                style = ComposeAppTheme.typography.subhead2,
                color = ComposeAppTheme.colors.textSecondary,
                prefix = "to ",
                compact = true,
                onHighlightClick = {},
            )
            VSpacer(12.dp)
            SmartMiddleAddressText(
                parts = SmartMiddleFinder.formatShortened(bchAddress, smartMiddleEnabled = true, compact = true),
                style = ComposeAppTheme.typography.subhead2,
                color = ComposeAppTheme.colors.textSecondary,
                suffix = " kişisinden",
                compact = true,
                modifier = Modifier.width(212.dp),
                onHighlightClick = {},
            )
            VSpacer(12.dp)
            SmartMiddleAddressText(
                parts = SmartMiddleFinder.formatFull(evmAddress, smartMiddleEnabled = true),
                style = ComposeAppTheme.typography.subhead1,
                color = ComposeAppTheme.colors.textPrimary,
                pillStyle = ComposeAppTheme.typography.subhead1,
                modifier = Modifier.fillMaxWidth(),
                onHighlightClick = {},
            )
            VSpacer(12.dp)
            SmartMiddleAddressText(
                parts = SmartMiddleFinder.formatShortened(evmAddress, smartMiddleEnabled = false, compact = false),
                style = ComposeAppTheme.typography.body,
                color = ComposeAppTheme.colors.textPrimary,
                prefix = "to ",
            )
        }
    }
}
