package cash.p.terminal.modules.displayoptions

import org.jetbrains.compose.resources.painterResource
import cash.p.terminal.resources.ic_arrow_right
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.modules.nft.gram.rememberNftGramInfoOpener
import cash.p.terminal.resources.display_options_bitcoin_unit
import cash.p.terminal.resources.display_options_nft_hint
import cash.p.terminal.resources.display_options_nft_no_gram_off_hint
import cash.p.terminal.resources.display_options_nft_no_gram_on_hint
import cash.p.terminal.resources.display_options_nft_section
import cash.p.terminal.resources.display_options_show_nft_collections
import cash.p.terminal.resources.ic_info_20
import cash.p.terminal.resources.nft_gram_info_title
import org.jetbrains.compose.resources.StringResource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.managewallets.ManageWalletsPage
import cash.p.terminal.ui_compose.components.HsSettingCell
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.ManageCoins_title
import cash.p.terminal.resources.Market_FilterSection_PriceParameters
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.display_options
import cash.p.terminal.resources.display_options_percent_change
import cash.p.terminal.resources.display_options_price_change
import cash.p.terminal.resources.display_options_price_period
import cash.p.terminal.resources.sum_rounding
import cash.p.terminal.ui_compose.Select
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsDropdownSettingCell
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.PageScaffold
import cash.p.terminal.ui_compose.components.SwitchWithText
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.amount.BitcoinUnit
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DisplayOptionsScreen(
    navigation: HSNavigation,
    uiState: DisplayOptionsUiState,
    onBitcoinUnitChange: (BitcoinUnit) -> Unit,
    onPricePeriodChanged: (DisplayPricePeriod) -> Unit,
    onDiffOptionTypeChange: (DisplayDiffOptionType) -> Unit,
    onRoundingAmountMainPageToggled: (Boolean) -> Unit,
    onShowNftCollectionsToggle: (Boolean) -> Unit,
) {
    val body: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier = modifier.verticalScroll(rememberScrollState())) {
            Spacer(modifier = Modifier.height(12.dp))
            if (uiState.isCoinManagerEnabled) {
                ManageCoinsSection(navigation)
            }
            BitcoinUnitSection(uiState.bitcoinUnit, onBitcoinUnitChange)

            PriceParametersSection(
                pricePeriod = uiState.pricePeriod,
                displayDiffOptionType = uiState.displayDiffOptionType,
                isRoundingAmount = uiState.isRoundingAmountMainPage,
                onPricePeriodChange = onPricePeriodChanged,
                onDiffOptionTypeChange = onDiffOptionTypeChange,
                onRoundingAmountToggled = onRoundingAmountMainPageToggled,
            )

            uiState.nftSection?.let {
                NftSection(it, onShowNftCollectionsToggle, navigation.rememberNftGramInfoOpener())
            }
        }
    }
    PageScaffold(
        title = stringResource(Res.string.display_options),
        onClose = navigation::navigateUpSafely,
        screen = {
            Surface(color = ComposeAppTheme.colors.backgroundBase) {
                Column {
                    AppBar(
                        title = stringResource(Res.string.display_options),
                        navigationIcon = {
                            HsBackButton(onClick = navigation::navigateUpSafely)
                        }
                    )
                    body(Modifier.fillMaxHeight())
                }
            }
        },
    ) {
        body(Modifier)
    }
}

@Composable
fun PriceParametersSection(
    pricePeriod: DisplayPricePeriod,
    displayDiffOptionType: DisplayDiffOptionType,
    isRoundingAmount: Boolean,
    onPricePeriodChange: (DisplayPricePeriod) -> Unit,
    onDiffOptionTypeChange: (DisplayDiffOptionType) -> Unit,
    onRoundingAmountToggled: (Boolean) -> Unit,
) {
    InfoText(
        text = stringResource(Res.string.Market_FilterSection_PriceParameters).uppercase(),
        paddingBottom = 8.dp
    )

    CellUniversalLawrenceSection(
        listOf(
            {
                HsDropdownSettingCell(
                    title = stringResource(Res.string.display_options_price_period),
                    select = Select(pricePeriod, DisplayPricePeriod.entries),
                    onSelect = onPricePeriodChange,
                    value = pricePeriod.shortForm.getString(),
                )
            },
            {
                SwitchWithText(
                    text = stringResource(Res.string.display_options_percent_change),
                    checked = displayDiffOptionType.hasPercentChange,
                    onCheckedChange = {
                        onDiffOptionTypeChange(
                            DisplayDiffOptionType.fromFlags(displayDiffOptionType.hasPriceChange, it)
                        )
                    }
                )
            },
            {
                SwitchWithText(
                    text = stringResource(Res.string.display_options_price_change),
                    checked = displayDiffOptionType.hasPriceChange,
                    onCheckedChange = {
                        onDiffOptionTypeChange(
                            DisplayDiffOptionType.fromFlags(it, displayDiffOptionType.hasPercentChange)
                        )
                    }
                )
            }
        )
    )

    CellUniversalLawrenceSection(
        listOf {
            SwitchWithText(
                text = stringResource(Res.string.sum_rounding),
                checked = isRoundingAmount,
                onCheckedChange = onRoundingAmountToggled
            )
        },
        Modifier.padding(top = 32.dp)
    )
}

@Composable
private fun ColumnScope.ManageCoinsSection(navigation: HSNavigation) {
    CellUniversalLawrenceSection(
        listOf {
            HsSettingCell(
                title = stringResource(Res.string.ManageCoins_title),
                arrowPainter = painterResource(Res.drawable.ic_arrow_right),
                onClick = {
                    navigation.slideFromRight(ManageWalletsPage())
                }
            )
        }
    )
    Spacer(modifier = Modifier.height(16.dp))
}

@Composable
private fun BitcoinUnitSection(unit: BitcoinUnit, onUnitChange: (BitcoinUnit) -> Unit) {
    CellUniversalLawrenceSection(
        listOf {
            HsDropdownSettingCell(
                title = stringResource(Res.string.display_options_bitcoin_unit),
                select = Select(unit, BitcoinUnit.entries),
                onSelect = onUnitChange,
                menuWidth = 160.dp,
            )
        }
    )
    Spacer(modifier = Modifier.height(16.dp))
}

@Composable
private fun NftSection(section: NftDisplaySection, onToggle: (Boolean) -> Unit, onInfo: () -> Unit) {
    Spacer(modifier = Modifier.height(32.dp))
    InfoText(text = stringResource(Res.string.display_options_nft_section), paddingBottom = 8.dp)
    CellUniversalLawrenceSection(
        listOf {
            SwitchWithText(
                text = stringResource(Res.string.display_options_show_nft_collections),
                checked = section.show,
                onCheckedChange = onToggle,
                extraIcon = if (section.hasGram) null else { { NftInfoIcon(onInfo) } },
            )
        }
    )
    InfoText(text = stringResource(section.hint))
}

private val NftDisplaySection.hint: StringResource
    get() = when {
        hasGram -> Res.string.display_options_nft_hint
        show -> Res.string.display_options_nft_no_gram_on_hint
        else -> Res.string.display_options_nft_no_gram_off_hint
    }

@Composable
private fun NftInfoIcon(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(end = 4.dp)
            .size(28.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_info_20),
            contentDescription = stringResource(Res.string.nft_gram_info_title),
            tint = ComposeAppTheme.colors.iconSecondary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun BitcoinUnitSectionPreview(unit: BitcoinUnit) {
    ComposeAppTheme {
        Column(modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            BitcoinUnitSection(unit = unit, onUnitChange = {})
        }
    }
}

@Preview
@Composable
private fun BitcoinUnitSectionBtcPreview() = BitcoinUnitSectionPreview(BitcoinUnit.Btc)

@Preview
@Composable
private fun BitcoinUnitSectionSatsPreview() = BitcoinUnitSectionPreview(BitcoinUnit.Sats)

@Composable
private fun NftSectionPreview(section: NftDisplaySection) {
    ComposeAppTheme {
        Column(modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            NftSection(section = section, onToggle = {}, onInfo = {})
        }
    }
}

@Preview
@Composable
private fun NftSectionWithGramPreview() = NftSectionPreview(NftDisplaySection(show = true, hasGram = true))

@Preview
@Composable
private fun NftSectionNoGramOnPreview() = NftSectionPreview(NftDisplaySection(show = true, hasGram = false))

@Preview
@Composable
private fun NftSectionNoGramOffPreview() = NftSectionPreview(NftDisplaySection(show = false, hasGram = false))
