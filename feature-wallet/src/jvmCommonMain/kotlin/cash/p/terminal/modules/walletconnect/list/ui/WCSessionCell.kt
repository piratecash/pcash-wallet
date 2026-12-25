package cash.p.terminal.modules.walletconnect.list.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.walletconnect.list.WalletConnectListModule
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_Unnamed
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.ic_platform_placeholder_24
import cash.p.terminal.ui.compose.components.BadgeText
import cash.p.terminal.ui_compose.components.HsDivider
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun WCSessionCell(
    shape: Shape,
    session: WalletConnectListModule.SessionViewItem,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(ComposeAppTheme.colors.surfacePrimary)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (showDivider) {
            HsDivider(
                modifier = Modifier.align(Alignment.TopCenter),
                thickness = 1.dp
            )
        }
        WCSessionCellContent(session)
    }
}

/** Kept off the disk: a cached icon would tell which dApps the wallet is connected to. */
@Composable
internal fun dAppIconRequest(url: String?): ImageRequest =
    ImageRequest.Builder(LocalPlatformContext.current).data(url).diskCachePolicy(CachePolicy.DISABLED).build()

@Composable
private fun WCSessionCellContent(session: WalletConnectListModule.SessionViewItem) {
    Row(
        modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp)),
            painter = rememberAsyncImagePainter(
                model = dAppIconRequest(session.imageUrl),
                error = painterResource(Res.drawable.ic_platform_placeholder_24)
            ),
            contentDescription = null,
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            val title = when {
                session.title.isNotBlank() -> session.title
                else -> stringResource(Res.string.WalletConnect_Unnamed)
            }

            body_leah(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            subhead2_grey(text = session.subtitle)
        }
        if (session.pendingRequestsCount > 0) {
            BadgeText(
                modifier = Modifier.padding(horizontal = 8.dp),
                text = session.pendingRequestsCount.toString()
            )
        }
        Image(
            painter = painterResource(Res.drawable.ic_arrow_right),
            contentDescription = null
        )
    }
}
