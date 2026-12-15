package cash.p.terminal.modules.configuredtoken

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.configuredtoken.VariantDetails.AddressFormat
import cash.p.terminal.modules.configuredtoken.VariantDetails.Network
import cash.p.terminal.modules.configuredtoken.VariantDetails.OwnAddress
import cash.p.terminal.modules.manageaccount.shamirbackup.withEmphasis
import cash.p.terminal.modules.manageaccount.ui.rememberCopyWithHud
import cash.p.terminal.resources.Balance_Address
import cash.p.terminal.resources.Button_Browser
import cash.p.terminal.resources.Button_Copy
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Restore_BirthdayHeight
import cash.p.terminal.resources.ic_blocks_24
import cash.p.terminal.resources.ic_copy_20
import cash.p.terminal.resources.ic_globe_20
import cash.p.terminal.resources.ic_info_24
import cash.p.terminal.resources.ic_platform_placeholder_32
import cash.p.terminal.resources.token_guide_birthday_description
import cash.p.terminal.resources.token_guide_hint_title
import cash.p.terminal.resources.token_guide_staking
import cash.p.terminal.resources.token_guide_staking_available
import cash.p.terminal.resources.token_guide_staking_unavailable
import cash.p.terminal.ui.compose.components.coinIconPlate
import cash.p.terminal.ui_compose.components.BadgeText
import cash.p.terminal.ui_compose.components.ButtonSecondaryCircle
import cash.p.terminal.ui_compose.components.HsDivider
import cash.p.terminal.ui_compose.components.InfoTextBody
import cash.p.terminal.ui_compose.components.LocalUrlOpener
import cash.p.terminal.ui_compose.components.UrlOpener
import cash.p.terminal.ui_compose.components.caption_grey
import cash.p.terminal.ui_compose.components.headline2_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.PirateContracts
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.chartview.rememberAsyncImagePainterWithFallback
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.imageUrl
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal val TokenGuideWindowMaxWidth = 720.dp

/** An Android sheet is at most 640 dp wide with its padding, so only a desktop window gets two columns. */
private val TwoColumnsMinWidth = 640.dp

@Composable
internal fun TokenGuideContent(
    guide: TokenGuide,
    details: TokenGuideDetails,
    coinName: String,
    coinPainter: Painter,
) {
    InfoTextBody(guide.intro.getString())
    Column(
        modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        VariantCards(guide.variants, coinPainter, details.explorerUrls)
        GuideHint(guide)
        details.birthdayHeight?.let { BirthdayHeightCard(it.toString(), coinName) }
    }
}

@Composable
private fun VariantCards(variants: List<TokenVariant>, coinPainter: Painter, explorerUrls: Map<String, String>) {
    BoxWithConstraints {
        val columns = if (maxWidth >= TwoColumnsMinWidth) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            variants.chunked(columns).forEach { row ->
                Row(
                    modifier = Modifier.height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { VariantCard(it, coinPainter, explorerUrls, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
    }
}

@Composable
private fun VariantCard(
    variant: TokenVariant,
    coinPainter: Painter,
    explorerUrls: Map<String, String>,
    modifier: Modifier = Modifier,
) {
    val colors = ComposeAppTheme.colors
    val isRecommended = variant.recommendation != null
    GuideCard(
        modifier = modifier,
        borderColor = if (isRecommended) colors.brandDefault else colors.borderDefault,
        backgroundColor = if (isRecommended) colors.brandDefault15 else colors.transparent,
    ) {
        variant.recommendation?.let {
            Text(
                text = stringResource(it),
                style = ComposeAppTheme.typography.captionSB,
                color = colors.brandDefault,
            )
        }
        VariantHeader(variant, coinPainter, Modifier.weight(1f))
        when (val details = variant.details) {
            is AddressFormat -> AddressRow(stringResource(details.label), details.sample) {
                Text(
                    text = details.prefix,
                    style = ComposeAppTheme.typography.headline1,
                    color = if (isRecommended) colors.brandDefault else colors.textPrimary,
                )
            }

            is OwnAddress -> AddressRow(stringResource(Res.string.Balance_Address), details.sample) {
                headline2_leah(stringResource(details.text))
            }

            is Network -> NetworkRows(details, explorerUrls)
        }
    }
}

@Composable
private fun VariantHeader(variant: TokenVariant, coinPainter: Painter, modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Image(
            modifier = Modifier.size(32.dp).coinIconPlate(),
            painter = (variant.details as? Network)?.let { networkPainter(it.blockchainType) } ?: coinPainter,
            contentDescription = null,
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                headline2_leah(variant.name)
                VariantBadge(variant)
            }
            subhead2_grey(variant.description.getString())
        }
    }
}

@Composable
private fun networkPainter(blockchainType: BlockchainType): Painter = rememberAsyncImagePainterWithFallback(
    model = blockchainType.imageUrl,
    error = painterResource(Res.drawable.ic_platform_placeholder_32),
)

@Composable
private fun VariantBadge(variant: TokenVariant) {
    val colors = ComposeAppTheme.colors
    val (background, textColor) = when {
        variant.recommendation != null -> colors.brandDefault15 to colors.brandDefault
        variant.isPrivate -> colors.statusSuccess20 to colors.statusSuccess
        else -> colors.badgeBackground to colors.textSecondary
    }
    BadgeText(text = variant.badge.getString(), background = background, textColor = textColor)
}

@Composable
private fun AddressRow(label: String, sample: String?, value: @Composable () -> Unit) {
    DetailRow(verticalAlignment = Alignment.Bottom) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            caption_grey(label)
            value()
        }
        sample?.let { ValuePill(it) }
    }
}

@Composable
private fun NetworkRows(network: Network, explorerUrls: Map<String, String>) {
    val colors = ComposeAppTheme.colors
    DetailRow {
        subhead2_grey(text = stringResource(Res.string.token_guide_staking), modifier = Modifier.weight(1f))
        Text(
            text = stringResource(
                if (network.hasStaking) {
                    Res.string.token_guide_staking_available
                } else {
                    Res.string.token_guide_staking_unavailable
                }
            ),
            style = ComposeAppTheme.typography.subhead1,
            color = if (network.hasStaking) colors.statusSuccess else colors.textSecondary,
        )
    }
    network.contract?.let { ContractRow(it, explorerUrls[it.address]) }
}

@Composable
private fun ContractRow(contract: NetworkContract, explorerUrl: String?) {
    val urlOpener = LocalUrlOpener.current
    val copyWithHud = rememberCopyWithHud()
    DetailRow {
        subhead2_grey(text = stringResource(contract.label), modifier = Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ValuePill(text = contract.address.toShortAddress(), onCopy = { copyWithHud(contract.address) })
            explorerUrl?.let {
                ButtonSecondaryCircle(
                    icon = Res.drawable.ic_globe_20,
                    contentDescription = stringResource(Res.string.Button_Browser),
                    onClick = { urlOpener.open(it) },
                )
            }
        }
    }
}

private fun String.toShortAddress(): String = "${take(if (startsWith("0x")) 6 else 4)}…${takeLast(4)}"

@Composable
private fun DetailRow(
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable RowScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HsDivider(color = ComposeAppTheme.colors.borderDefault, thickness = 1.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = verticalAlignment,
            content = content,
        )
    }
}

@Composable
private fun GuideHint(guide: TokenGuide) {
    val colors = ComposeAppTheme.colors
    GuideCard(
        borderColor = colors.statusSuccess50,
        backgroundColor = colors.statusSuccess20,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                painter = painterResource(Res.drawable.ic_info_24),
                contentDescription = null,
                tint = colors.statusSuccess,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                headline2_leah(stringResource(Res.string.token_guide_hint_title))
                subhead2_grey(
                    text = guide.hint.getString()
                        .withEmphasis(guide.hintHighlight, SpanStyle(color = colors.brandDefault))
                )
            }
        }
    }
}

@Composable
private fun BirthdayHeightCard(height: String, coinName: String) {
    val copyWithHud = rememberCopyWithHud()
    GuideCard {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                modifier = Modifier.size(32.dp),
                painter = painterResource(Res.drawable.ic_blocks_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.iconSecondary,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                headline2_leah(stringResource(Res.string.Restore_BirthdayHeight))
                subhead2_grey(stringResource(Res.string.token_guide_birthday_description, coinName))
            }
            ValuePill(text = height, onCopy = { copyWithHud(height) })
        }
    }
}

@Composable
private fun GuideCard(
    modifier: Modifier = Modifier,
    borderColor: Color = ComposeAppTheme.colors.borderDefault,
    backgroundColor: Color = ComposeAppTheme.colors.transparent,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(backgroundColor)
            .border(1.dp, borderColor, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** Without [onCopy] it is a plain sample, not a disabled button. */
@Composable
private fun ValuePill(text: String, onCopy: (() -> Unit)? = null) {
    val colors = ComposeAppTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .heightIn(min = 28.dp)
            .clip(shape)
            .background(colors.buttonSecondaryFilledBackground)
            .border(1.dp, colors.buttonSecondaryFilledBorder, shape)
            .then(if (onCopy != null) Modifier.clickable(onClick = onCopy) else Modifier)
            .padding(start = 12.dp, end = if (onCopy != null) 8.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        subhead2_leah(text = text, maxLines = 1)
        if (onCopy != null) {
            Icon(
                modifier = Modifier.size(16.dp),
                painter = painterResource(Res.drawable.ic_copy_20),
                contentDescription = stringResource(Res.string.Button_Copy),
                tint = colors.iconSecondary,
            )
        }
    }
}

@Preview
@Composable
private fun LitecoinGuidePreview() = GuidePreview(
    coin = Coin("litecoin", "Litecoin", "LTC"),
    blockchainType = BlockchainType.Litecoin,
    tokenType = TokenType.Mweb,
    details = TokenGuideDetails(birthdayHeight = 2850624),
)

@Preview
@Composable
private fun TonGuidePreview() = GuidePreview(
    coin = Coin("the-open-network", "Gram (prev. Toncoin)", "TON"),
    blockchainType = BlockchainType.Ton,
    tokenType = TokenType.Native,
)

@Preview
@Composable
private fun PirateCashGuidePreview() = GuidePreview(
    coin = Coin("piratecash", "PirateCash", "PIRATE"),
    blockchainType = BlockchainType.PirateCash,
    tokenType = TokenType.Native,
    details = TokenGuideDetails(explorerUrls = mapOf(PirateContracts.PIRATE_CONTRACT to "https://bscscan.com")),
)

@Composable
private fun GuidePreview(
    coin: Coin,
    blockchainType: BlockchainType,
    tokenType: TokenType,
    details: TokenGuideDetails = TokenGuideDetails(),
) {
    val guide = Token(coin, Blockchain(blockchainType, coin.name, null), tokenType, decimals = 8).guide ?: return
    val urlOpener = object : UrlOpener {
        override fun open(url: String) = Unit
    }
    ComposeAppTheme {
        CompositionLocalProvider(LocalUrlOpener provides urlOpener) {
            Column(modifier = Modifier.background(ComposeAppTheme.colors.surfaceElevated)) {
                TokenGuideContent(guide, details, coin.name, painterResource(Res.drawable.ic_platform_placeholder_32))
            }
        }
    }
}
