package cash.p.terminal.modules.receive.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.PageScaffold
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.SectionUniversalItem
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Balance_Receive_AddressFormat
import cash.p.terminal.resources.Balance_Receive_AddressFormatDescription
import cash.p.terminal.resources.ic_arrow_right

@Composable
fun AddressFormatSelectScreen(
    addressFormatItems: List<AddressFormatItem>,
    description: String,
    onSelect: (cash.p.terminal.wallet.Wallet) -> Unit,
    onBackPress: () -> Unit
) {
    PageScaffold(
        title = stringResource(Res.string.Balance_Receive_AddressFormat),
        onClose = onBackPress,
        screen = {
            Scaffold(
                containerColor = ComposeAppTheme.colors.backgroundBase,
                topBar = {
                    AppBar(
                        title = stringResource(Res.string.Balance_Receive_AddressFormat),
                        navigationIcon = {
                            HsBackButton(onClick = onBackPress)
                        },
                        menuItems = listOf()
                    )
                }
            ) {
                AddressFormatBody(addressFormatItems, description, onSelect, Modifier.padding(it))
            }
        },
    ) {
        AddressFormatBody(addressFormatItems, description, onSelect)
    }
}

@Composable
private fun AddressFormatBody(
    addressFormatItems: List<AddressFormatItem>,
    description: String,
    onSelect: (Wallet) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        InfoText(
            text = stringResource(Res.string.Balance_Receive_AddressFormatDescription)
        )
        VSpacer(20.dp)
        CellUniversalLawrenceSection(addressFormatItems) { item ->
            SectionUniversalItem {
                AddressFormatCell(
                    title = item.title,
                    subtitle = item.subtitle,
                    onClick = {
                        onSelect.invoke(item.wallet)
                    }
                )
            }
        }
        VSpacer(32.dp)
        TextImportantWarning(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = description
        )
    }
}

@Composable
fun AddressFormatCell(
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null
) {
    RowUniversal(
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 16.dp)
        ) {
            body_leah(text = title)
            subhead2_grey(text = subtitle)
        }
        Icon(
            modifier = Modifier.padding(horizontal = 16.dp),
            painter = painterResource(Res.drawable.ic_arrow_right),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary
        )
    }
}

data class AddressFormatItem(val title: String, val subtitle: String, val wallet: cash.p.terminal.wallet.Wallet)
