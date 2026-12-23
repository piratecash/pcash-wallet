package cash.p.terminal.modules.transactions

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.icon_20_check_1
import cash.p.terminal.resources.icon_24_circle_coin
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.iconPlaceholder
import cash.p.terminal.feature.wallet.WalletPlatformPages
import org.koin.compose.koinInject
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.wallet.imageUrl
import cash.p.terminal.ui.compose.components.Badge
import cash.p.terminal.ui_compose.components.CellMultilineClear
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.B2
import cash.p.terminal.ui.compose.components.coinIconPlate
import cash.p.terminal.ui_compose.components.D1
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.PageScaffold
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.badge
import io.horizontalsystems.chartview.rememberAsyncImagePainterWithFallback
import org.koin.compose.viewmodel.koinViewModel
import cash.p.terminal.resources.Transactions_Filter_AllCoins
import cash.p.terminal.resources.Transactions_Filter_ChooseCoin

class FilterCoinPage : HSPage(
    desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = true),
    requiresUnlockedWallet = true,
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: TransactionsViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(koinInject<WalletPlatformPages>().mainPage)
        )

        FilterCoinScreen(navigation, viewModel)
    }

}


@Composable
fun FilterCoinScreen(navigation: HSNavigation, viewModel: TransactionsViewModel) {
    val filterCoins by viewModel.filterTokensFlow.collectAsStateWithLifecycle()

    val title = stringResource(Res.string.Transactions_Filter_ChooseCoin)
    val list: @Composable (Modifier) -> Unit = { modifier ->
        filterCoins?.let { filterCoins ->
            LazyColumn(
                modifier = modifier,
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
                items(filterCoins) {
                    CellMultilineClear(borderTop = true) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable {
                                    viewModel.setFilterToken(it.item)
                                    navigation.navigateUpSafely()
                                }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val token = it.item?.token
                            if (token != null) {
                                Image(
                                    painter = rememberAsyncImagePainterWithFallback(
                                        model = token.coin.imageUrl,
                                        error = painterResource(token.iconPlaceholder)
                                    ),
                                    modifier = Modifier
                                        .padding(end = 16.dp)
                                        .size(24.dp)
                                        .coinIconPlate(),
                                    contentDescription = null
                                )
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        B2(text = token.coin.code)
                                        it.item.token.badge?.let { badge ->
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Badge(text = badge)
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(1.dp))
                                    D1(text = token.coin.name)
                                }
                            } else {
                                Image(
                                    painter = painterResource(Res.drawable.icon_24_circle_coin),
                                    modifier = Modifier
                                        .padding(end = 16.dp)
                                        .size(24.dp),
                                    contentDescription = null
                                )
                                B2(text = stringResource(Res.string.Transactions_Filter_AllCoins))
                            }
                            if (it.selected) {
                                Spacer(modifier = Modifier.weight(1f))
                                Icon(
                                    painter = painterResource(Res.drawable.icon_20_check_1),
                                    contentDescription = null,
                                    tint = ComposeAppTheme.colors.brandDefault
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    PageScaffold(
        title = title,
        onClose = navigation::navigateUpSafely,
        screen = {
            Surface(color = ComposeAppTheme.colors.backgroundBase) {
                Column {
                    AppBar(
                        title = title,
                        navigationIcon = {
                            HsBackButton(onClick = navigation::navigateUpSafely)
                        }
                    )
                    list(Modifier.navigationBarsPadding())
                }
            }
        },
    ) {
        list(Modifier)
    }
}
