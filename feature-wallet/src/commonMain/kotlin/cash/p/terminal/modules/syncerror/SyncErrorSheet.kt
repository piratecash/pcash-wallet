package cash.p.terminal.modules.syncerror

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.isEvm
import cash.p.terminal.modules.btcblockchainsettings.BtcBlockchainSettingsPage
import cash.p.terminal.modules.evmnetwork.EvmNetworkPage
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.BalanceSyncError_ButtonChangeSource
import cash.p.terminal.resources.BalanceSyncError_ButtonReport
import cash.p.terminal.resources.BalanceSyncError_ButtonRetry
import cash.p.terminal.resources.BalanceSyncError_Title
import cash.p.terminal.resources.Hud_Text_EmailAddressCopied
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.balance_sync_error_changeable_source
import cash.p.terminal.resources.balance_sync_error_fixed_source
import cash.p.terminal.resources.ic_attention_red_24
import cash.p.terminal.resources.source_blocked_by_provider_error
import cash.p.terminal.resources.zcash_private_lookup_error
import cash.p.terminal.resources.zcash_private_lookup_error_behind
import cash.p.terminal.resources.zcash_private_lookup_error_busy
import cash.p.terminal.resources.zcash_private_lookup_error_retry_openly
import cash.p.terminal.resources.zcash_private_lookup_error_unreachable
import cash.p.terminal.resources.zcash_private_lookup_error_unreadable
import cash.p.terminal.resources.zcash_private_lookup_error_update_needed
import cash.p.terminal.resources.zcash_private_lookup_error_wrong_chain
import cash.p.terminal.resources.zcash_private_lookup_retry_openly
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.annotatedStringResource
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.isMonero
import cash.p.zcash.PrivateLookupFailure
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class SyncErrorSheet(val input: Input) : HSBottomSheet(
    DesktopPresentation.Window(closeOnClickOutside = true),
    requiresUnlockedWallet = true,
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        SyncErrorScreen(navigation, input)
    }

    data class Input(
        val wallet: Wallet,
        val errorMessage: String?,
        val isBlockedByProvider: Boolean,
        val isDeviceError: Boolean,
        val privateLookup: PrivateLookupFailure? = null,
    )
}

fun HSNavigation.showSyncErrorDialog(
    wallet: Wallet,
    errorMessage: String?,
    isBlockedByProvider: Boolean,
    isDeviceError: Boolean,
    privateLookup: PrivateLookupFailure?,
) {
    if (lastOrNull() is SyncErrorSheet) return

    slideFromBottom(
        SyncErrorSheet(
            SyncErrorSheet.Input(wallet, errorMessage, isBlockedByProvider, isDeviceError, privateLookup)
        )
    )
}

/** The sheet holds a copy of the error, so it closes once its wallet no longer shows one. */
internal fun HSNavigation.closeSyncErrorDialogUnlessFailing(failingWallets: Collection<Wallet>) {
    val sheet = lastOrNull() as? SyncErrorSheet ?: return
    if (sheet.input.wallet !in failingWallets) navigateUpFrom(sheet)
}

internal fun syncErrorDescriptionRes(
    isMonero: Boolean,
    isEvm: Boolean,
    isBlockedByProvider: Boolean,
    sourceChangeable: Boolean
): StringResource = when {
    isMonero || (isEvm && isBlockedByProvider) -> Res.string.source_blocked_by_provider_error
    sourceChangeable -> Res.string.balance_sync_error_changeable_source
    else -> Res.string.balance_sync_error_fixed_source
}

/** What the sheet offers besides a retry. */
internal enum class SyncErrorAction(val titleRes: StringResource) {
    RetryOpenly(Res.string.zcash_private_lookup_retry_openly),
    ChangeSource(Res.string.BalanceSyncError_ButtonChangeSource),
}

internal fun syncErrorAction(privateLookup: PrivateLookupFailure?, sourceChangeable: Boolean): SyncErrorAction? =
    when {
        privateLookup != null -> SyncErrorAction.RetryOpenly
        sourceChangeable -> SyncErrorAction.ChangeSource
        else -> null
    }

private val PrivateLookupFailure.textRes: StringResource
    get() = when (this) {
        PrivateLookupFailure.UNREACHABLE -> Res.string.zcash_private_lookup_error_unreachable
        PrivateLookupFailure.BUSY -> Res.string.zcash_private_lookup_error_busy
        PrivateLookupFailure.BEHIND -> Res.string.zcash_private_lookup_error_behind
        PrivateLookupFailure.UPDATE_NEEDED -> Res.string.zcash_private_lookup_error_update_needed
        PrivateLookupFailure.UNREADABLE -> Res.string.zcash_private_lookup_error_unreadable
        PrivateLookupFailure.WRONG_CHAIN -> Res.string.zcash_private_lookup_error_wrong_chain
    }

@Composable
private fun privateLookupDescription(failure: PrivateLookupFailure): List<AnnotatedString> = listOf(
    AnnotatedString(stringResource(Res.string.zcash_private_lookup_error, stringResource(failure.textRes))),
    AnnotatedString(stringResource(Res.string.zcash_private_lookup_error_retry_openly)),
)

@Composable
private fun syncErrorDescription(input: SyncErrorSheet.Input, sourceChangeable: Boolean): List<AnnotatedString> {
    if (input.privateLookup != null) return privateLookupDescription(input.privateLookup)
    if (input.isDeviceError) return listOf(AnnotatedString(input.errorMessage.orEmpty()))
    val descriptionRes = syncErrorDescriptionRes(
        isMonero = input.wallet.token.isMonero(),
        isEvm = input.wallet.token.blockchainType.isEvm,
        isBlockedByProvider = input.isBlockedByProvider,
        sourceChangeable = sourceChangeable
    )
    return listOf(annotatedStringResource(descriptionRes))
}

@Composable
private fun SyncErrorScreen(navigation: HSNavigation, input: SyncErrorSheet.Input) {
    val viewModel = koinViewModel<SyncErrorViewModel> { parametersOf(input.wallet) }
    val sendSupportMail = rememberSupportMailAction()

    SyncErrorContent(
        coinCode = input.wallet.coin.code,
        description = syncErrorDescription(input, viewModel.sourceChangeable),
        action = syncErrorAction(input.privateLookup, viewModel.sourceChangeable),
        onClose = navigation::navigateUpSafely,
        onRetry = {
            viewModel.retry()
            navigation.navigateUpSafely()
        },
        onAction = { action ->
            navigation.navigateUpSafely()

            when (action) {
                SyncErrorAction.RetryOpenly -> viewModel.lookUpInPublicOnce()
                SyncErrorAction.ChangeSource -> navigation.openSourceSettings(viewModel.blockchainWrapper)
            }
        },
        onReport = {
            navigation.navigateUpSafely()

            sendSupportMail(viewModel.reportEmail, viewModel.buildReportBody(input.errorMessage.orEmpty()))
        }.takeIf { input.privateLookup == null }
    )
}

private fun HSNavigation.openSourceSettings(blockchainWrapper: SyncErrorModule.BlockchainWrapper?) {
    when (blockchainWrapper?.type) {
        SyncErrorModule.BlockchainWrapper.Type.Bitcoin ->
            slideFromBottom(BtcBlockchainSettingsPage(blockchainWrapper.blockchain))

        SyncErrorModule.BlockchainWrapper.Type.Evm ->
            slideFromBottom(EvmNetworkPage(blockchainWrapper.blockchain))

        else -> {}
    }
}

@Composable
internal fun SyncErrorContent(
    coinCode: String,
    description: List<AnnotatedString>,
    action: SyncErrorAction?,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onAction: (SyncErrorAction) -> Unit,
    onReport: (() -> Unit)?,
) {
    ComposeAppTheme {
        BottomSheetHeader(
            iconPainter = painterResource(Res.drawable.ic_attention_red_24),
            iconTint = ColorFilter.tint(ComposeAppTheme.colors.statusError),
            title = stringResource(Res.string.BalanceSyncError_Title) + " - $coinCode",
            onCloseClick = onClose
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                description.forEach { subhead2_grey(text = it) }
            }

            Spacer(Modifier.height(20.dp))
            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                title = stringResource(Res.string.BalanceSyncError_ButtonRetry),
                onClick = onRetry
            )
            if (action != null) {
                Spacer(Modifier.height(12.dp))
                ButtonPrimaryDefault(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    title = stringResource(action.titleRes),
                    onClick = { onAction(action) }
                )
            }
            if (onReport != null) {
                Spacer(Modifier.height(12.dp))
                ButtonPrimaryTransparent(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    title = stringResource(Res.string.BalanceSyncError_ButtonReport),
                    onClick = onReport
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Preview
@Composable
private fun SyncErrorPrivateLookupPreview() {
    val failure = PrivateLookupFailure.UNREACHABLE
    SyncErrorContent(
        coinCode = "ZEC",
        description = privateLookupDescription(failure),
        action = syncErrorAction(failure, sourceChangeable = false),
        onClose = {},
        onRetry = {},
        onAction = {},
        onReport = null,
    )
}

/** Opens a mail draft of the report; `false` when there is no mail app to open it. */
@Composable
internal expect fun rememberMailComposer(): (email: String, body: String) -> Boolean

/** Opens a mail draft; without a mail app copies the address and confirms it with a HUD. */
@Composable
internal fun rememberSupportMailAction(): (email: String, body: String) -> Unit {
    val sendMail = rememberMailComposer()
    val hudMessenger = rememberHudMessenger()
    val clipboardManager = LocalClipboardManager.current
    val emailCopiedText = stringResource(Res.string.Hud_Text_EmailAddressCopied)
    return { email, body ->
        if (!sendMail(email, body)) {
            clipboardManager.setText(AnnotatedString(email))
            hudMessenger.showSuccess(emailCopiedText)
        }
    }
}
