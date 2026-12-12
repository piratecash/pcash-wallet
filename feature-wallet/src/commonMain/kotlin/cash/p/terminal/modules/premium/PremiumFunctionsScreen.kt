package cash.p.terminal.modules.premium

import cash.p.terminal.premium.domain.rule.PremiumCoin
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.premium_all_conditions
import cash.p.terminal.resources.premium_function_10_desc
import cash.p.terminal.resources.premium_function_10_title
import cash.p.terminal.resources.premium_function_1_desc
import cash.p.terminal.resources.premium_function_1_title
import cash.p.terminal.resources.premium_function_2_desc
import cash.p.terminal.resources.premium_function_2_title
import cash.p.terminal.resources.premium_function_3_desc
import cash.p.terminal.resources.premium_function_3_title
import cash.p.terminal.resources.premium_function_4_desc
import cash.p.terminal.resources.premium_function_4_title
import cash.p.terminal.resources.premium_function_5_desc
import cash.p.terminal.resources.premium_function_5_title
import cash.p.terminal.resources.premium_function_6_desc
import cash.p.terminal.resources.premium_function_6_title
import cash.p.terminal.resources.premium_function_7_desc
import cash.p.terminal.resources.premium_function_7_title
import cash.p.terminal.resources.premium_function_8_desc
import cash.p.terminal.resources.premium_function_8_title
import cash.p.terminal.resources.premium_function_9_desc
import cash.p.terminal.resources.premium_function_9_title
import cash.p.terminal.resources.premium_functions_active
import cash.p.terminal.resources.premium_functions_available
import cash.p.terminal.resources.premium_functions_page_title
import cash.p.terminal.resources.premium_functions_section
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.RowWithArrow
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val FUNCTIONS: List<Pair<StringResource, StringResource>> = listOf(
    Res.string.premium_function_1_title to Res.string.premium_function_1_desc,
    Res.string.premium_function_2_title to Res.string.premium_function_2_desc,
    Res.string.premium_function_3_title to Res.string.premium_function_3_desc,
    Res.string.premium_function_4_title to Res.string.premium_function_4_desc,
    Res.string.premium_function_5_title to Res.string.premium_function_5_desc,
    Res.string.premium_function_6_title to Res.string.premium_function_6_desc,
    Res.string.premium_function_7_title to Res.string.premium_function_7_desc,
    Res.string.premium_function_8_title to Res.string.premium_function_8_desc,
    Res.string.premium_function_9_title to Res.string.premium_function_9_desc,
    Res.string.premium_function_10_title to Res.string.premium_function_10_desc,
)

@Composable
fun PremiumFunctionsScreen(
    state: PremiumFunctionsState,
    onBack: () -> Unit,
    onBuy: (PremiumCoin) -> Unit,
    onOpenConditions: () -> Unit,
    modifier: Modifier = Modifier,
    formatter: PremiumFormatter = rememberPremiumFormatter(),
) {
    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.premium_functions_page_title),
                navigationIcon = { HsBackButton(onClick = onBack) },
            )
        },
        bottomBar = {
            if (state.buyOffers.isNotEmpty()) {
                BuyButtons(state.buyOffers, formatter, onBuy, Modifier.padding(bottom = 20.dp))
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            val (status, tone) = if (state.hasPremium) {
                stringResource(Res.string.premium_functions_active) to StatusTone.SUCCESS
            } else {
                stringResource(Res.string.premium_functions_available) to StatusTone.WARNING
            }
            PremiumHeaderRow(status, tone)
            HeaderText(stringResource(Res.string.premium_functions_section))
            CellUniversalLawrenceSection(
                FUNCTIONS.map { (title, description) ->
                    {
                        PremiumRow(
                            title = stringResource(title),
                            subtitle = stringResource(description),
                        )
                    }
                }
            )
            VSpacer(12.dp)
            CellUniversalLawrenceSection(
                listOf {
                    RowWithArrow(
                        text = stringResource(Res.string.premium_all_conditions),
                        onClick = onOpenConditions,
                    )
                }
            )
            VSpacer(24.dp)
        }
    }
}

@Composable
fun PremiumFunctionsPreviewContent(state: PremiumFunctionsState, darkTheme: Boolean = true) {
    ComposeAppTheme(darkTheme = darkTheme) {
        PremiumFunctionsScreen(
            state = state,
            onBack = {},
            onBuy = {},
            onOpenConditions = {},
            formatter = previewPremiumFormatter(),
        )
    }
}

@Preview
@Composable
private fun PremiumFunctionsScreenPreview() {
    PremiumFunctionsPreviewContent(PremiumPreviewStates.functionsWithoutPremium)
}

@Preview
@Composable
private fun PremiumFunctionsScreenActivePreview() {
    PremiumFunctionsPreviewContent(PremiumPreviewStates.functionsActive, darkTheme = false)
}
