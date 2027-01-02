package cash.p.terminal.modules.send

import cash.p.terminal.resources.ic_arrow_up_right_12
import cash.p.terminal.resources.Res
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import cash.p.terminal.entities.Address
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import io.horizontalsystems.core.entities.CurrencyValue
import cash.p.terminal.modules.contacts.model.Contact
import cash.p.terminal.modules.fee.FeeInfoSection
import cash.p.terminal.modules.send.fee.NetworkFeeWarningData
import cash.p.terminal.modules.hodler.HSHodler
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.AppDialog
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui.compose.components.CoinImage
import cash.p.terminal.ui.compose.components.MemoRow
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui.compose.components.SectionTitleCell
import cash.p.terminal.ui.compose.components.TransactionInfoAddressCell
import cash.p.terminal.ui.compose.components.TransactionInfoContactCell
import cash.p.terminal.ui.compose.components.TransactionInfoRbfCell
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.TitleAndValueCell
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead1Italic_leah
import cash.p.terminal.ui_compose.components.subhead1_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.components.title3_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.hodler.LockTimeInterval
import io.horizontalsystems.core.entities.BlockchainType
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.ui_compose.components.VSpacer
import kotlinx.coroutines.delay
import java.math.BigDecimal
import kotlin.reflect.KClass
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Send_Confirmation_HintMemo
import cash.p.terminal.resources.Send_Confirmation_Send_Button
import cash.p.terminal.resources.Send_Confirmation_Title
import cash.p.terminal.resources.Send_Confirmation_To
import cash.p.terminal.resources.Send_Confirmation_YouSend
import cash.p.terminal.resources.Send_Sending
import cash.p.terminal.resources.Send_Success
import cash.p.terminal.resources.send_queued_button
import cash.p.terminal.resources.offline_transaction_sign_offline
import cash.p.terminal.resources.send_confirmation_domain
import cash.p.terminal.resources.send_confirmation_sync_error_warning
import cash.p.terminal.resources.send_confirmation_syncing_warning
import cash.p.terminal.resources.send_failed_offline_prompt_message
import cash.p.terminal.resources.send_failed_offline_prompt_title
import cash.p.terminal.core.CautionBlock
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.getKoinInstance

@Composable
fun SendConfirmationScreen(
    navigation: HSNavigation,
    coinMaxAllowedDecimals: Int,
    feeCoinMaxAllowedDecimals: Int,
    rate: CurrencyValue?,
    feeCoinRate: CurrencyValue?,
    sendResult: SendResult?,
    blockchainType: BlockchainType,
    coin: Coin,
    feeCoin: Coin,
    amount: BigDecimal,
    address: Address,
    contact: Contact?,
    fee: BigDecimal?,
    lockTimeInterval: LockTimeInterval?,
    memo: String?,
    rbfEnabled: Boolean?,
    onClickSend: () -> Unit,
    sendEntryPoint: KClass<out HSPage>?,
    isSynced: Boolean,
    hasAdapterError: Boolean,
    onRetrySync: () -> Unit,
    sendEnabled: Boolean = isSynced,
    onSignOfflineOnFailure: (() -> Unit)? = null,
    sendToken: Token? = null,
    feeToken: Token? = null,
    feeCoinBalance: BigDecimal? = null,
    displayBalance: BigDecimal? = null,
    insufficientFeeBalance: Boolean = false,
    balanceHidden: Boolean = false,
    onBalanceClicked: () -> Unit = {},
    feeWarningData: NetworkFeeWarningData? = null,
    sendCaution: HSCaution? = null,
    windowInsets: WindowInsets = NavigationBarDefaults.windowInsets,
    insufficientFeeText: String? = null,
    feeWarningText: String? = null,
    assetContent: (@Composable () -> Unit)? = null,
    recipientDomain: String? = null,
    memoEncrypted: Boolean = false,
) {
    val closeUntil = sendEntryPoint ?: SendPage::class
    val formatter = getKoinInstance<CoinAmountFormatter>()
    SendResultHud(
        sendResult = sendResult,
        sendingTextRes = Res.string.Send_Sending,
        successTextRes = Res.string.Send_Success,
    )

    LaunchedEffect(sendResult) {
        if (sendResult is SendResult.Sent || sendResult is SendResult.SentButQueued) {
            delay(1200)
            navigation.removeLastUntil(closeUntil, true)
        }
    }

    LifecycleEventEffect(event = Lifecycle.Event.ON_RESUME) {
        if (sendResult is SendResult.Sent || sendResult is SendResult.SentButQueued) {
            navigation.removeLastUntil(closeUntil, true)
        }
    }

    Column(Modifier.windowInsetsPadding(windowInsets).background(color = ComposeAppTheme.colors.backgroundBase)) {
        AppBar(
            title = stringResource(Res.string.Send_Confirmation_Title),
            navigationIcon = {
                HsBackButton(onClick = navigation::navigateUpSafely)
            },
            menuItems = listOf()
        )
        var bottomBlockHeight by remember { mutableStateOf(0.dp) }
        val density = LocalDensity.current
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = maxOf(106.dp, bottomBlockHeight + 12.dp))
            ) {
                Spacer(modifier = Modifier.height(12.dp))
                val topSectionItems = buildList<@Composable () -> Unit> {
                    if (assetContent != null) {
                        add(assetContent)
                    } else {
                        add {
                            SectionTitleCell(
                                stringResource(Res.string.Send_Confirmation_YouSend),
                                coin.name,
                                Res.drawable.ic_arrow_up_right_12
                            )
                        }
                        add {
                            val coinAmount = formatter.exact(
                                amount,
                                formatter.unit(blockchainType, coin.code, coinMaxAllowedDecimals),
                            )

                            val currencyAmount = rate?.let { rate ->
                                rate.copy(value = amount.times(rate.value))
                                    .getFormattedFull()
                            }

                            ConfirmAmountCell(currencyAmount, coinAmount, coin)
                        }
                    }
                    recipientDomain?.let { domain ->
                        add {
                            TitleAndValueCell(
                                title = stringResource(Res.string.send_confirmation_domain),
                                value = domain,
                                minHeight = 48.dp,
                            )
                        }
                    }
                    add {
                        TransactionInfoAddressCell(
                            title = stringResource(Res.string.Send_Confirmation_To),
                            value = address.hex,
                            showAdd = contact == null,
                            blockchainType = blockchainType,
                            navigation = navigation,
                            // BEAM offline addresses run to ~500 chars; cap the preview, tap to see it all.
                            collapseAddress = true,
                            collapsedMaxLines = 5,
                            onCopy = {
                            },
                            onAddToExisting = {
                            },
                            onAddToNew = {
                            }
                        )
                    }
                    contact?.let {
                        add {
                            TransactionInfoContactCell(name = contact.name)
                        }
                    }
                    if (lockTimeInterval != null) {
                        add {
                            HSHodler(lockTimeInterval = lockTimeInterval)
                        }
                    }

                    if (rbfEnabled == false) {
                        add {
                            TransactionInfoRbfCell(rbfEnabled)
                        }
                    }
                }

                CellUniversalLawrenceSection(topSectionItems)

                VSpacer(height = 16.dp)

                val feePrimary = if (fee != null) {
                    formatter.full(fee, formatter.unit(blockchainType, feeCoin.code, feeCoinMaxAllowedDecimals))
                } else {
                    "---"
                }
                val feeSecondary = if (fee != null && feeCoinRate != null) {
                    feeCoinRate.copy(value = fee.times(feeCoinRate.value)).getFormattedFull()
                } else {
                    ""
                }

                FeeInfoSection(
                    tokenIn = sendToken,
                    displayBalance = displayBalance,
                    balanceHidden = balanceHidden,
                    feeToken = feeToken,
                    feeCoinBalance = feeCoinBalance,
                    feePrimary = feePrimary,
                    feeSecondary = feeSecondary,
                    insufficientFeeBalance = insufficientFeeBalance,
                    onBalanceClicked = onBalanceClicked,
                    feeWarningData = feeWarningData,
                    insufficientFeeText = insufficientFeeText,
                    warningText = feeWarningText,
                )

                if (!memo.isNullOrBlank()) {
                    VSpacer(height = 12.dp)
                    CellUniversalLawrenceSection(listOf { MemoCell(memo, memoEncrypted) })
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { bottomBlockHeight = with(density) { it.height.toDp() } }
                    .padding(start = 16.dp, end = 16.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
                when {
                    hasAdapterError -> {
                        TextImportantWarning(
                            modifier = Modifier.padding(bottom = 12.dp),
                            text = stringResource(Res.string.send_confirmation_sync_error_warning)
                        )
                        ButtonPrimaryDefault(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            title = stringResource(Res.string.Button_Retry),
                            onClick = onRetrySync
                        )
                    }
                    !isSynced -> {
                        TextImportantWarning(
                            modifier = Modifier.padding(bottom = 12.dp),
                            text = stringResource(Res.string.send_confirmation_syncing_warning)
                        )
                    }
                }
                sendCaution?.let {
                    Surface(
                        modifier = Modifier.padding(bottom = 12.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = ComposeAppTheme.colors.backgroundBase,
                    ) { CautionBlock(it) }
                }
                SendButton(
                    modifier = Modifier.fillMaxWidth(),
                    sendResult = sendResult,
                    onClickSend = onClickSend,
                    enabled = sendEnabled
                )
            }
        }
    }

    SendFailedOfflineSignPrompt(sendResult = sendResult, onSignOffline = onSignOfflineOnFailure)
}

@Composable
internal fun SendFailedOfflineSignPrompt(
    sendResult: SendResult?,
    onSignOffline: (() -> Unit)?,
) {
    // Offline signing is offered only for a failure that happened while offline. Decide that ONCE, at
    // the moment the failure appears (offline-at-failure == onSignOffline non-null then). Keying the
    // decision and the dismissal to THIS failure via rememberSaveable(sendResult) makes them survive
    // configuration recreation (the ViewModel keeps the same Failed instance, so neither a later
    // connectivity drop nor a dark-mode/font/locale recreation resurrects the prompt for an online
    // failure) yet reset for a distinct new failure — including a direct Failed -> Failed retry
    // (Monero/Solana) with no intervening state. The == null guard keeps the effect from re-deciding
    // on recreation, where it re-runs but the restored value is non-null. null = not yet decided.
    var failedOffline by rememberSaveable(sendResult) { mutableStateOf<Boolean?>(null) }
    var dismissed by rememberSaveable(sendResult) { mutableStateOf(false) }
    LaunchedEffect(sendResult) {
        if (sendResult is SendResult.Failed && failedOffline == null) {
            failedOffline = onSignOffline != null
        }
    }
    if (failedOffline != true || dismissed) return
    val action = onSignOffline ?: return

    AppDialog(onDismissRequest = { dismissed = true }) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            title3_leah(text = stringResource(Res.string.send_failed_offline_prompt_title))
            VSpacer(12.dp)
            body_leah(text = stringResource(Res.string.send_failed_offline_prompt_message))
            VSpacer(24.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { dismissed = true }) {
                    Text(stringResource(Res.string.Button_Cancel))
                }
                TextButton(onClick = {
                    dismissed = true
                    action()
                }) {
                    Text(stringResource(Res.string.offline_transaction_sign_offline))
                }
            }
        }
    }
}

@Composable
fun SendButton(
    modifier: Modifier,
    sendResult: SendResult?,
    onClickSend: () -> Unit,
    enabled: Boolean = true,
    title: String = stringResource(Res.string.Send_Confirmation_Send_Button),
) {
    when (sendResult) {
        SendResult.Sending -> {
            ButtonPrimaryYellow(
                modifier = modifier,
                title = stringResource(Res.string.Send_Sending),
                onClick = { },
                enabled = false
            )
        }

        is SendResult.Sent,
        is SendResult.SentButQueued -> {
            ButtonPrimaryYellow(
                modifier = modifier,
                title = stringResource(sendResult.sentButtonTitle()),
                onClick = { },
                enabled = false
            )
        }

        is SendResult.MaybeSent -> {
            ButtonPrimaryYellow(
                modifier = modifier,
                title = title,
                onClick = { },
                enabled = false
            )
        }

        else -> {
            ButtonPrimaryYellow(
                modifier = modifier,
                title = title,
                onClick = onClickSend,
                enabled = enabled
            )
        }
    }
}

@Composable
fun ConfirmAmountCell(fiatAmount: String?, coinAmount: String, coin: Coin) {
    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        CoinImage(
            coin = coin,
            modifier = Modifier.size(32.dp)
        )
        subhead2_leah(
            modifier = Modifier.padding(start = 16.dp),
            text = coinAmount,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.weight(1f))
        subhead1_grey(text = fiatAmount ?: "")
    }
}

@Composable
fun MemoCell(value: String, encrypted: Boolean = false) {
    MemoRow(title = stringResource(Res.string.Send_Confirmation_HintMemo), encrypted = encrypted) { valueModifier ->
        subhead1Italic_leah(text = value, modifier = valueModifier, textAlign = TextAlign.End)
    }
}

@Preview
@Composable
private fun MemoCellPreview() {
    ComposeAppTheme {
        Column {
            MemoCell("Invoice 1842")
            MemoCell("Invoice 1842", encrypted = true)
            MemoCell("Payment for invoice 1842 for November, thanks! I will send the rest on Friday, December 12.")
            MemoCell(
                "Payment for invoice 1842 for November, thanks! I will send the rest on Friday, December 12.",
                encrypted = true,
            )
        }
    }
}

/** No peer has taken the transaction yet: the button says it is queued, not sent. */
internal fun SendResult?.sentButtonTitle(sent: StringResource = Res.string.Send_Success): StringResource =
    if (this is SendResult.SentButQueued) Res.string.send_queued_button else sent
