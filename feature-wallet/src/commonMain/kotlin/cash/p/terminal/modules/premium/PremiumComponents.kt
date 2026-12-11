package cash.p.terminal.modules.premium

import cash.p.terminal.premium.domain.rule.PremiumCoin
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_premium_crown_24
import cash.p.terminal.resources.premium_buy_coin
import cash.p.terminal.resources.premium_buy_coin_plain
import cash.p.terminal.resources.premium_header_title
import cash.p.terminal.ui.compose.components.ButtonPrimaryCustomColor
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsSwitch
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import cash.p.terminal.resources.premium_header_banner

private const val HEADER_FADE_START = 0.62f

internal enum class StatusTone { WARNING, SUCCESS, INACTIVE }

@Composable
internal fun PremiumHeaderRow(statusText: String, tone: StatusTone, modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier = modifier
            .padding(bottom = 12.dp)
            .fillMaxWidth()
            .height(96.dp)
            .clipToBounds()
    ) {
        PremiumHeaderBanner(maxWidth)
        PremiumHeaderTitle(statusText, tone)
    }
}

@Composable
private fun BoxScope.PremiumHeaderBanner(width: Dp) {
    val colors = ComposeAppTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val bannerWidth = 450.dp
    val visibleEnd = bannerWidth - 70.dp
    // RTL shows the same unmirrored part of the picture at the left edge, so its text stays readable.
    val left = if (rtl) (width * (1 - HEADER_FADE_START) - visibleEnd).coerceAtMost(0.dp) else width - visibleEnd
    Image(
        painter = painterResource(Res.drawable.premium_header_banner),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .align(AbsoluteAlignment.TopLeft)
            .absoluteOffset(x = left, y = (-30).dp)
            .wrapContentSize(align = AbsoluteAlignment.TopLeft, unbounded = true)
            .size(width = bannerWidth, height = 150.dp),
    )
    Box(
        modifier = Modifier
            .matchParentSize()
            .background(
                Brush.horizontalGradient(
                    0f to colors.backgroundBase,
                    HEADER_FADE_START to colors.backgroundBase,
                    0.78f to colors.premiumHeaderFade60,
                    0.95f to colors.premiumHeaderFade0,
                    startX = if (rtl) Float.POSITIVE_INFINITY else 0f,
                    endX = if (rtl) 0f else Float.POSITIVE_INFINITY,
                )
            )
            .background(Brush.verticalGradient(0.6f to colors.premiumHeaderFade0, 1f to colors.backgroundBase))
    )
}

@Composable
private fun PremiumHeaderTitle(statusText: String, tone: StatusTone) {
    val shadow = with(LocalDensity.current) {
        Shadow(ComposeAppTheme.colors.premiumTitleShadow, Offset(0f, 1.dp.toPx()), blurRadius = 8.dp.toPx())
    }
    Row(
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ComposeAppTheme.colors.statusWarning20)
                .border(1.dp, ComposeAppTheme.colors.statusWarning50, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_premium_crown_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.statusWarning,
                modifier = Modifier.size(26.dp),
            )
        }
        HSpacer(12.dp)
        Column {
            Text(
                text = stringResource(Res.string.premium_header_title),
                style = ComposeAppTheme.typography.title3.copy(shadow = shadow),
                color = ComposeAppTheme.colors.textPrimary,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(tone.color())
                )
                HSpacer(6.dp)
                Text(
                    text = statusText,
                    style = ComposeAppTheme.typography.caption,
                    color = ComposeAppTheme.colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun StatusTone.color(): Color = when (this) {
    StatusTone.WARNING -> ComposeAppTheme.colors.statusWarning
    StatusTone.SUCCESS -> ComposeAppTheme.colors.statusSuccess
    StatusTone.INACTIVE -> ComposeAppTheme.colors.textDisabled
}

/** A section row: title (with optional subtitle or badge) on the left, [value] on the right. */
@Composable
internal fun PremiumRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    valueTone: ColorName = ColorName.Secondary,
    badge: @Composable (() -> Unit)? = null,
) {
    RowUniversal(
        modifier = modifier.padding(horizontal = 16.dp),
        verticalPadding = 12.dp,
        minHeight = 24.dp,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            body_leah(text = title)
            subtitle?.let { subhead2_grey(text = it) }
        }
        badge?.let {
            HSpacer(8.dp)
            it()
        }
        value?.let {
            HSpacer(8.dp)
            Text(
                text = it,
                style = ComposeAppTheme.typography.subhead1,
                color = valueTone.compose(),
            )
        }
    }
}

@Composable
internal fun PremiumSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    RowUniversal(
        modifier = Modifier
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp),
        verticalPadding = 12.dp,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            body_leah(text = title)
            Text(
                text = subtitle,
                style = ComposeAppTheme.typography.subhead2.copy(lineHeight = 18.sp),
                color = ComposeAppTheme.colors.textSecondary,
            )
        }
        HSpacer(12.dp)
        HsSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Replaces `%N$s` placeholders of [template] with [args], bolding the ones in [boldIndices] (all by default). */
@Composable
internal fun boldArgs(template: String, vararg args: String, boldIndices: Set<Int>? = null): AnnotatedString =
    remember(template, args.toList(), boldIndices) {
        buildAnnotatedString {
            var last = 0
            PLACEHOLDER.findAll(template).forEach { match ->
                append(template.substring(last, match.range.first))
                val index = match.groupValues[1].toInt()
                val style = if (boldIndices == null || index in boldIndices) FontWeight.Bold else FontWeight.Normal
                withStyle(SpanStyle(fontWeight = style)) { append(args[index - 1]) }
                last = match.range.last + 1
            }
            append(template.substring(last))
        }
    }

private val PLACEHOLDER = Regex("%(\\d)[$]s")

/** [template] holds `%1$s` where the link goes. */
@Composable
internal fun linkText(template: String, linkLabel: String, onClick: () -> Unit): AnnotatedString {
    val linkColor = ComposeAppTheme.colors.brandDefault
    return remember(template, linkLabel, linkColor) {
        val index = template.indexOf("%1\$s")
        buildAnnotatedString {
            append(template.substring(0, index))
            withLink(
                LinkAnnotation.Clickable(
                    tag = "link",
                    styles = TextLinkStyles(
                        SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                    ),
                ) { onClick() }
            ) { append(linkLabel) }
            append(template.substring(index + "%1\$s".length))
        }
    }
}

@Composable
internal fun premiumButtonBrush(): Brush = Brush.horizontalGradient(
    listOf(ComposeAppTheme.colors.premiumGradientStart, ComposeAppTheme.colors.premiumGradientEnd)
)

/** COSA is the cheaper way to Premium, so it gets the accent button; PIRATE the neutral one. */
@Composable
internal fun BuyButtons(
    offers: List<CoinAmount>,
    formatter: PremiumFormatter,
    onBuy: (PremiumCoin) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        offers.sortedByDescending { it.coin }.forEach { offer ->
            val title = buyTitle(offer, formatter)
            val buttonModifier = Modifier.fillMaxWidth()
            if (offer.coin == PremiumCoin.COSA) {
                ButtonPrimaryCustomColor(
                    modifier = buttonModifier,
                    title = title,
                    brush = premiumButtonBrush(),
                    onClick = { onBuy(offer.coin) },
                )
            } else {
                ButtonPrimaryDefault(
                    modifier = buttonModifier,
                    title = title,
                    onClick = { onBuy(offer.coin) },
                )
            }
        }
    }
}

@Composable
private fun buyTitle(offer: CoinAmount, formatter: PremiumFormatter): String =
    if (offer.usd == null) {
        stringResource(Res.string.premium_buy_coin_plain, formatter.coin(offer))
    } else {
        stringResource(Res.string.premium_buy_coin, formatter.coin(offer), formatter.approxUsd(offer.usd))
    }
