package cash.p.terminal.modules.transactionInfo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.offline.OperationAvailability
import cash.p.terminal.modules.offline.rememberOfflineGatedAction
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_attention_24
import cash.p.terminal.resources.zcash_private_lookup_details_confirm_load
import cash.p.terminal.resources.zcash_private_lookup_details_confirm_text
import cash.p.terminal.resources.zcash_private_lookup_details_confirm_title
import cash.p.terminal.resources.zcash_private_lookup_details_failed
import cash.p.terminal.resources.zcash_private_lookup_details_later
import cash.p.terminal.resources.zcash_private_lookup_details_load_openly
import cash.p.terminal.resources.zcash_private_lookup_details_public_only
import cash.p.terminal.resources.zcash_private_lookup_details_recipient_public_only
import cash.p.terminal.resources.zcash_private_lookup_details_title
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonSecondary
import cash.p.terminal.ui_compose.components.SecondaryButtonDefaults
import cash.p.terminal.ui_compose.components.SheetButtons
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.plateBackground
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.components.subhead1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.zcash.MissingDetails
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.common.CommonParcelable
import io.horizontalsystems.core.common.CommonParcelize
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val MissingDetails.textRes: StringResource
    get() = when (this) {
        MissingDetails.PUBLIC_ONLY -> Res.string.zcash_private_lookup_details_public_only
        MissingDetails.RECIPIENT_PUBLIC_ONLY -> Res.string.zcash_private_lookup_details_recipient_public_only
        MissingDetails.NOT_FETCHED_YET,
        MissingDetails.FAILED -> Res.string.zcash_private_lookup_details_later
    }

@Composable
internal fun PrivateDetailsMissingCard(
    item: TransactionInfoViewItem.PrivateDetailsMissing,
    loading: Boolean,
    onLoad: () -> Unit,
) {
    val offlineGatedAction = rememberOfflineGatedAction(item.wallet)
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .background(plateBackground(), shape)
            .border(1.dp, ComposeAppTheme.colors.borderDefault, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                modifier = Modifier.size(24.dp),
                painter = painterResource(Res.drawable.ic_attention_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.iconSecondary,
            )
            subhead1_leah(stringResource(Res.string.zcash_private_lookup_details_title))
        }
        subhead2_grey(stringResource(item.missing.textRes))
        ButtonSecondary(
            modifier = Modifier.fillMaxWidth().height(32.dp),
            onClick = { offlineGatedAction.onClick(item.availability, onLoad) },
            enabled = !loading,
            shape = RoundedCornerShape(16.dp),
            buttonColors = SecondaryButtonDefaults.buttonColors(
                backgroundColor = ComposeAppTheme.colors.transparent,
                disabledBackgroundColor = ComposeAppTheme.colors.transparent,
            ),
        ) {
            Text(
                text = stringResource(Res.string.zcash_private_lookup_details_load_openly),
                style = ComposeAppTheme.typography.subhead1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    offlineGatedAction.Sheet()
}

@Composable
internal fun LoadDetailsFailedEffect(failed: Boolean, onShow: () -> Unit) {
    val hud = rememberHudMessenger()
    val currentOnShow by rememberUpdatedState(onShow)
    LaunchedEffect(failed) {
        if (failed) {
            hud.showError(Translator.getString(Res.string.zcash_private_lookup_details_failed))
            currentOnShow()
        }
    }
}

class LoadDetailsPubliclySheet(private val server: String) : HSBottomSheet(
    DesktopPresentation.Window(closeOnClickOutside = true)
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        LoadDetailsPubliclyContent(
            server = server,
            onConfirm = {
                navigation.setResult(this, Confirmed(server))
                navigation.navigateUpSafely()
            },
            onClose = navigation::navigateUpSafely,
        )
    }

    @CommonParcelize
    data class Confirmed(val server: String) : CommonParcelable
}

@Composable
internal fun LoadDetailsPubliclyContent(server: String, onConfirm: () -> Unit, onClose: () -> Unit) {
    BottomSheetHeader(
        title = stringResource(Res.string.zcash_private_lookup_details_confirm_title),
        onCloseClick = onClose,
    ) {
        subhead2_grey(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            text = stringResource(Res.string.zcash_private_lookup_details_confirm_text, server),
        )
        VSpacer(20.dp)
        SheetButtons(
            primary = {
                ButtonPrimaryYellow(
                    modifier = it,
                    title = stringResource(Res.string.zcash_private_lookup_details_confirm_load),
                    onClick = onConfirm,
                )
            },
            secondary = { ButtonPrimaryTransparent(stringResource(Res.string.Button_Cancel), onClose, it) },
            primaryModifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            secondaryModifier = Modifier.fillMaxWidth().padding(start = 24.dp, top = 12.dp, end = 24.dp),
        )
        VSpacer(32.dp)
    }
}

@Preview
@Composable
private fun PrivateDetailsMissingCardPreview() {
    ComposeAppTheme {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MissingDetails.entries.forEach { missing ->
                PrivateDetailsMissingCard(
                    item = TransactionInfoViewItem.PrivateDetailsMissing(
                        missing,
                        OperationAvailability.Available,
                        wallet = null,
                    ),
                    loading = missing == MissingDetails.FAILED,
                    onLoad = {},
                )
            }
        }
    }
}

@Preview
@Composable
private fun LoadDetailsPubliclyContentPreview() {
    ComposeAppTheme {
        LoadDetailsPubliclyContent(server = "zec.rocks", onConfirm = {}, onClose = {})
    }
}
