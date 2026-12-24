package cash.p.terminal.modules.walletconnect.list.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.walletconnect.list.WalletConnectListModule
import cash.p.terminal.modules.walletconnect.list.WalletConnectListUiState
import cash.p.terminal.modules.walletconnect.session.WCSessionModule
import cash.p.terminal.modules.walletconnect.session.WCSessionPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_circle_minus_24
import cash.p.terminal.ui_compose.components.DraggableCardSimple
import cash.p.terminal.ui_compose.components.HsIconButton
import cash.p.terminal.ui_compose.components.getShape
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.components.showDivider
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun WCSessionList(
    uiState: WalletConnectListUiState,
    navigation: HSNavigation,
    onDelete: (String) -> Unit,
    onShowError: () -> Unit,
) {
    var revealedCardId by remember { mutableStateOf<String?>(null) }

    uiState.showError?.let { message ->
        val hud = rememberHudMessenger()
        SideEffect {
            hud.showError(message)
            onShowError()
        }
    }

    LazyColumn(contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp)) {
        WCSection(
            uiState.sessionViewItems,
            navigation,
            revealedCardId,
            onReveal = { id ->
                if (revealedCardId != id) {
                    revealedCardId = id
                }
            },
            onConceal = {
                revealedCardId = null
            },
            onDelete = onDelete
        )
        item {
            if (uiState.sessionViewItems.isNotEmpty()) {
                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }
}

private fun LazyListScope.WCSection(
    viewItems: List<WalletConnectListModule.SessionViewItem>,
    navigation: HSNavigation,
    revealedCardId: String?,
    onReveal: (String) -> Unit,
    onConceal: () -> Unit,
    onDelete: (String) -> Unit
) {
    itemsIndexed(viewItems, key = { _, item -> item.sessionTopic }) { index, item ->
        val showDivider = showDivider(viewItems.size, index)
        val shape = getShape(viewItems.size, index)
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            ActionsRow(
                content = {
                    HsIconButton(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(88.dp),
                        onClick = { onDelete(item.sessionTopic) },
                        content = {
                            Icon(
                                painter = painterResource(Res.drawable.ic_circle_minus_24),
                                tint = Color.Gray,
                                contentDescription = "delete",
                            )
                        }
                    )
                },
            )
            DraggableCardSimple(
                key = item.sessionTopic,
                isRevealed = revealedCardId == item.sessionTopic,
                cardOffset = 72f,
                onReveal = { onReveal(item.sessionTopic) },
                onConceal = onConceal,
                content = {
                    WCSessionCell(
                        shape = shape,
                        session = item,
                        showDivider = showDivider,
                        onClick = {
                            navigation.slideFromBottom(WCSessionPage(WCSessionModule.Input(item.sessionTopic)))
                        }
                    )
                }
            )
        }
    }
}
