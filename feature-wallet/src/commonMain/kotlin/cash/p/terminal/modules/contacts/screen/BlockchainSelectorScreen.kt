package cash.p.terminal.modules.contacts.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Market_Filter_Blockchains
import cash.p.terminal.resources.Res
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.PageScaffold
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.chartview.cell.CellBlockchainChecked
import io.horizontalsystems.core.entities.Blockchain
import org.jetbrains.compose.resources.stringResource

@Composable
fun BlockchainSelectorScreen(
    blockchains: List<Blockchain>,
    selectedBlockchain: Blockchain,
    onSelectBlockchain: (Blockchain) -> Unit,
    onNavigateToBack: () -> Unit
) {
    var selectedItem by remember { mutableStateOf(selectedBlockchain) }
    val onSelect: (Blockchain) -> Unit = {
        selectedItem = it
        onSelectBlockchain(it)
    }
    BlockchainSelectorContent(blockchains, selectedItem, onSelect, onNavigateToBack)
}

@Composable
internal fun BlockchainSelectorContent(
    blockchains: List<Blockchain>,
    selectedItem: Blockchain,
    onSelect: (Blockchain) -> Unit,
    onNavigateToBack: () -> Unit,
) {
    PageScaffold(
        title = stringResource(Res.string.Market_Filter_Blockchains),
        onClose = onNavigateToBack,
        screen = {
            Scaffold(
                topBar = {
                    AppBar(
                        title = stringResource(Res.string.Market_Filter_Blockchains),
                        navigationIcon = {
                            HsBackButton(onNavigateToBack)
                        },
                    )
                },
                containerColor = ComposeAppTheme.colors.backgroundBase
            ) {
                BlockchainList(blockchains, selectedItem, onSelect, Modifier.padding(it))
            }
        },
    ) {
        BlockchainList(blockchains, selectedItem, onSelect)
    }
}

@Composable
private fun BlockchainList(
    blockchains: List<Blockchain>,
    selectedItem: Blockchain,
    onSelect: (Blockchain) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(12.dp))
        SectionUniversalLawrence {
            blockchains.forEachIndexed { index, item ->
                CellBlockchainChecked(
                    borderTop = index != 0,
                    blockchain = item,
                    checked = selectedItem == item
                ) {
                    onSelect(item)
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}
