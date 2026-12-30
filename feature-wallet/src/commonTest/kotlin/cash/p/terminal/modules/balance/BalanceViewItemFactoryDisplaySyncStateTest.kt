package cash.p.terminal.modules.balance

import cash.p.terminal.core.managers.OfflineKey
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.ledger.domain.LedgerNotFoundException
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.offline.OperationAvailability
import cash.p.terminal.resources.Balance_LockedAmount_Title
import cash.p.terminal.resources.Info_LockTime_Title
import cash.p.terminal.resources.Info_ProcessingBalance_Description
import cash.p.terminal.resources.beam_restore_catching_up
import cash.p.terminal.resources.beam_restore_catching_up_progress
import cash.p.terminal.resources.beam_restore_counting_shielded_outputs
import cash.p.terminal.resources.beam_restore_downloading_snapshot
import cash.p.terminal.resources.beam_restore_downloading_snapshot_downloaded
import cash.p.terminal.resources.beam_restore_downloading_snapshot_progress
import cash.p.terminal.resources.beam_restore_importing_snapshot
import cash.p.terminal.resources.beam_restore_resolving_birthday
import cash.p.terminal.resources.beam_restore_scanning_wallet_outputs
import cash.p.terminal.resources.beam_restore_validating_snapshot
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.balance_sync_error_fixed_source
import cash.p.terminal.resources.beam_locked_balance_info
import cash.p.terminal.resources.hardware_connect_device_to_sync
import cash.p.terminal.resources.hardware_unlock_device_to_sync
import cash.p.terminal.resources.ledger_monero_confirm_view_key
import cash.p.terminal.resources.trezor_usb_claimed_by_other_app
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.testCoinAmountFormatter
import cash.p.terminal.wallet.zcashMnemonicAccount
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.wallet.balance.BalanceViewType
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException.Problem
import cash.p.terminal.wallet.hardware.HardwareDeviceLockedException
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.policy.PlatformOperationSupport
import cash.p.zcash.PrivateLookupFailure
import cash.p.zcash.SyncStage
import cash.p.zcash.ZcashException
import com.piratecash.monero.signer.HardwareWalletErrorCode
import com.piratecash.monero.signer.HardwareWalletOperationException
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response
import java.math.BigDecimal
import java.net.SocketTimeoutException

class BalanceViewItemFactoryDisplaySyncStateTest {

    private val numberFormatter = mockk<IAppNumberFormatter>()
    private val offlineModeManager = mockk<OfflineModeManager>(relaxed = true)
    private val platformOperationSupport = mockk<PlatformOperationSupport> {
        every { supports(any()) } returns true
    }
    private val factory = BalanceViewItemFactory(
        offlineModeManager,
        platformOperationSupport,
        numberFormatter,
        testCoinAmountFormatter(numberFormatter),
    )
    private val currency = Currency("USD", "$", 2)
    private val wallet = WalletFactory.previewWallet()

    @Before
    fun setUp() {
        stopKoin()
        every { numberFormatter.formatCoinFull(any(), any(), any()) } returns "1"
        every { numberFormatter.format(any(), any(), any(), any(), any()) } answers {
            firstArg<Number>().toInt().toString()
        }

        startKoin {
            modules(
                module {
                    single { numberFormatter }
                    single { testCoinAmountFormatter(numberFormatter) }
                }
            )
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkAll()
    }

    @Test
    fun viewItem_balanceSyncedTxNotSynced_displaysTxErrorWithoutBlockingActions() {
        val viewItem = factory.viewItem(
            item = balanceItem(transactionsSyncState = AdapterState.NotSynced(historyError)),
            currency = currency,
            hideBalance = false,
            watchAccount = false,
            balanceViewType = BalanceViewType.CoinThenFiat,
            isSwappable = true,
            displayDiffOptionType = DisplayDiffOptionType.BOTH,
        )

        assertTrue(viewItem.failedIconVisible)
        assertEquals(historyError.message, viewItem.errorMessage)
        assertEquals(OperationAvailability.Available, viewItem.sendAvailability)
        assertEquals(OperationAvailability.Available, viewItem.swapAvailability)
        assertFalse(viewItem.primaryValue.dimmed)
    }

    @Test
    fun viewItem2_balanceSyncedTxNotSynced_displaysTxErrorWithoutBlockingActions() {
        val viewItem = viewItem2WithTxError(historyError)

        assertTrue(viewItem.failedIconVisible)
        assertEquals(historyError.message, viewItem.errorMessage)
        assertEquals(OperationAvailability.Available, viewItem.sendAvailability)
        assertEquals(OperationAvailability.Available, viewItem.swapAvailability)
        assertFalse(viewItem.primaryValue.dimmed)
    }

    @Test
    fun viewItem_networkPaused_returnsOfflineStateWithoutSyncIndicators() {
        every { offlineModeManager.isNetworkPaused(any<OfflineKey>()) } returns true

        val viewItem = factory.viewItem(
            item = balanceItem(transactionsSyncState = AdapterState.NotSynced(historyError)),
            currency = currency,
            hideBalance = false,
            watchAccount = false,
            balanceViewType = BalanceViewType.CoinThenFiat,
            isSwappable = true,
            displayDiffOptionType = DisplayDiffOptionType.BOTH,
        )

        assertTrue(viewItem.offline)
        assertEquals(null, viewItem.syncingTextValue)
        assertFalse(viewItem.failedIconVisible)
    }

    @Test
    fun viewItem_networkNotPaused_keepsPreviousSyncBehavior() {
        every { offlineModeManager.isNetworkPaused(any<OfflineKey>()) } returns false

        val viewItem = factory.viewItem(
            item = balanceItem(transactionsSyncState = AdapterState.NotSynced(historyError)),
            currency = currency,
            hideBalance = false,
            watchAccount = false,
            balanceViewType = BalanceViewType.CoinThenFiat,
            isSwappable = true,
            displayDiffOptionType = DisplayDiffOptionType.BOTH,
        )

        assertFalse(viewItem.offline)
        assertTrue(viewItem.failedIconVisible)
        assertEquals(historyError.message, viewItem.errorMessage)
    }

    @Test
    fun viewItem_pausedOnline_noFailedIconNoSpinnerNoSyncError() {
        every { offlineModeManager.isNetworkPaused(any<OfflineKey>()) } returns false

        val viewItem = factory.viewItem(
            item = balanceItem(state = AdapterState.Paused),
            currency = currency,
            hideBalance = false,
            watchAccount = false,
            balanceViewType = BalanceViewType.CoinThenFiat,
            isSwappable = true,
            displayDiffOptionType = DisplayDiffOptionType.BOTH,
        )

        assertFalse(viewItem.failedIconVisible)
        assertEquals(null, viewItem.syncingProgress.type)
        assertEquals(null, viewItem.syncingTextValue)
        assertEquals(null, viewItem.errorMessage)
    }

    @Test
    fun viewItem_notSynced403_marksBlockedByProvider() {
        assertTrue(viewItemWithTxError(httpException403()).syncErrorBlockedByProvider)
    }

    @Test
    fun viewItem_notSyncedTimeout_doesNotMarkBlockedByProvider() {
        assertFalse(viewItemWithTxError(SocketTimeoutException()).syncErrorBlockedByProvider)
    }

    @Test
    fun viewItem_notSyncedHardwareWalletDeviceError_displaysConnectDeviceMessage() {
        listOf(
            HardwareWalletOperationException(HardwareWalletErrorCode.DeviceNotFound, "usb device not found"),
            HardwareWalletOperationException(HardwareWalletErrorCode.PermissionDenied, "usb permission denied"),
            HardwareWalletOperationException(HardwareWalletErrorCode.Disconnected, "device disconnected"),
            HardwareWalletOperationException(HardwareWalletErrorCode.PendingDeviceVerification, "confirm on device"),
        ).forEach { error ->
            assertEquals(
                error.toString(),
                Translator.getString(Res.string.hardware_connect_device_to_sync),
                viewItemWithTxError(error).errorMessage
            )
        }
    }

    @Test
    fun viewItem_notSyncedTrezorClaimedByOtherApp_displaysBusyText() {
        val error = HardwareWalletOperationException(HardwareWalletErrorCode.UsbInterfaceUnavailable, "busy").apply {
            initCause(DesktopUsbSetupException(Problem.ClaimedByOtherApp, IllegalStateException()))
        }

        val viewItem = viewItemWithTxError(error)

        assertEquals(Translator.getString(Res.string.trezor_usb_claimed_by_other_app), viewItem.errorMessage)
        assertTrue(viewItem.syncErrorFromDevice)
    }

    @Test
    fun viewItem_notSyncedTrezorLocked_displaysUnlockText() {
        val error = HardwareWalletOperationException(HardwareWalletErrorCode.PendingDeviceVerification, "locked")
            .apply { initCause(HardwareDeviceLockedException()) }

        assertEquals(
            Translator.getString(Res.string.hardware_unlock_device_to_sync),
            viewItemWithTxError(error).errorMessage
        )
    }

    @Test
    fun viewItem_notSyncedLedgerNotConnected_displaysConnectDeviceHint() {
        assertEquals(
            Translator.getString(Res.string.hardware_connect_device_to_sync),
            viewItemWithTxError(LedgerNotFoundException()).errorMessage
        )
    }

    @Test
    fun viewItem_notSyncedViewKeyExportDenied_displaysExportInstruction() {
        val error = HardwareWalletOperationException(HardwareWalletErrorCode.ViewKeyExportDenied, "denied")

        assertEquals(
            Translator.getString(Res.string.ledger_monero_confirm_view_key),
            viewItemWithTxError(error).errorMessage
        )
    }

    @Test
    fun viewItem_notSyncedHardwareWalletNodeUnreachable_displaysFixedSourceMessage() {
        val error = HardwareWalletOperationException(HardwareWalletErrorCode.Network, "daemon unreachable")

        assertEquals(
            Translator.getString(Res.string.balance_sync_error_fixed_source),
            viewItemWithTxError(error).errorMessage
        )
    }

    @Test
    fun viewItem_notSyncedDeviceErrors_marksFromDevice() {
        listOf(
            LedgerNotFoundException(),
            HardwareWalletOperationException(HardwareWalletErrorCode.DeviceNotFound, "usb device not found"),
            HardwareWalletOperationException(HardwareWalletErrorCode.PendingDeviceVerification, "confirm on device"),
            HardwareWalletOperationException(HardwareWalletErrorCode.ViewKeyExportDenied, "denied"),
        ).forEach { assertTrue(it.toString(), viewItemWithTxError(it).syncErrorFromDevice) }
    }

    @Test
    fun viewItem_notSyncedNonDeviceErrors_doesNotMarkFromDevice() {
        listOf(
            HardwareWalletOperationException(HardwareWalletErrorCode.Network, "node"),
            SocketTimeoutException(),
        ).forEach { assertFalse(it.toString(), viewItemWithTxError(it).syncErrorFromDevice) }
    }

    @Test
    fun viewItem_notSyncedNonHardwareError_keepsOriginalMessage() {
        val error = SocketTimeoutException("timeout")

        assertEquals(error.message, viewItemWithTxError(error).errorMessage)
    }

    @Test
    fun viewItem_privateLookupFailure_carriesItToTheSheet() {
        val error = ZcashException("[private-lookup:busy] 503", stage = SyncStage.SCAN)
        val failure = PrivateLookupFailure.BUSY

        assertEquals(failure, viewItemWithTxError(error).syncErrorPrivateLookup)
        assertEquals(failure, viewItem2WithTxError(error).syncErrorPrivateLookup)
        assertNull(viewItemWithTxError(SocketTimeoutException()).syncErrorPrivateLookup)
    }

    private fun httpException403() =
        HttpException(Response.error<Any>(403, "".toResponseBody()))

    private fun viewItemWithTxError(error: Throwable) = factory.viewItem(
        item = balanceItem(transactionsSyncState = AdapterState.NotSynced(error)),
        currency = currency,
        hideBalance = false,
        watchAccount = false,
        balanceViewType = BalanceViewType.CoinThenFiat,
        isSwappable = true,
        displayDiffOptionType = DisplayDiffOptionType.BOTH,
    )

    private fun viewItem2WithTxError(error: Throwable) = factory.viewItem2(
        item = balanceItem(transactionsSyncState = AdapterState.NotSynced(error)),
        currency = currency,
        roundingAmount = false,
        hideBalance = false,
        watchAccount = false,
        isSwipeToDeleteEnabled = true,
        balanceViewType = BalanceViewType.CoinThenFiat,
        networkAvailable = true,
        showStackingUnpaid = false,
        displayDiffOptionType = DisplayDiffOptionType.BOTH,
    )

    @Test
    fun viewItem_snapshotRestoreStages_displayLocalizedStage() {
        val cases = mapOf(
            AdapterState.SnapshotRestoreStage.ResolvingBirthday to Res.string.beam_restore_resolving_birthday,
            AdapterState.SnapshotRestoreStage.DownloadingSnapshot to Res.string.beam_restore_downloading_snapshot,
            AdapterState.SnapshotRestoreStage.ValidatingSnapshot to Res.string.beam_restore_validating_snapshot,
            AdapterState.SnapshotRestoreStage.CountingShieldedOutputs to
                Res.string.beam_restore_counting_shielded_outputs,
            AdapterState.SnapshotRestoreStage.ScanningWalletOutputs to Res.string.beam_restore_scanning_wallet_outputs,
            AdapterState.SnapshotRestoreStage.ImportingSnapshot to Res.string.beam_restore_importing_snapshot,
            AdapterState.SnapshotRestoreStage.CatchingUp to Res.string.beam_restore_catching_up,
        )

        cases.forEach { (stage, textResource) ->
            val viewItem = viewItem(
                AdapterState.Syncing(substatus = AdapterState.Substatus.SnapshotRestore(stage))
            )

            assertEquals(Translator.getString(textResource), viewItem.syncingTextValue)
            assertEquals(SyncingProgressType.Spinner, viewItem.syncingProgress.type)
        }
    }

    @Test
    fun viewItem_snapshotDownloadKnownTotal_displaysMiBAndProgressRing() {
        val viewItem = viewItem(
            AdapterState.Syncing(
                progress = 50.0,
                substatus = AdapterState.Substatus.SnapshotRestore(
                    stage = AdapterState.SnapshotRestoreStage.DownloadingSnapshot,
                    downloadedBytes = MEBIBYTE,
                    totalBytes = 2 * MEBIBYTE,
                ),
            )
        )

        assertEquals(SyncingProgress(SyncingProgressType.ProgressWithRing, 50.0), viewItem.syncingProgress)
        assertEquals(
            Translator.getString(Res.string.beam_restore_downloading_snapshot_progress, "1", "2"),
            viewItem.syncingTextValue,
        )
    }

    @Test
    fun viewItem_snapshotDownloadUnknownTotal_displaysDownloadedMiBAndSpinner() {
        val viewItem = viewItem(
            AdapterState.Syncing(
                substatus = AdapterState.Substatus.SnapshotRestore(
                    stage = AdapterState.SnapshotRestoreStage.DownloadingSnapshot,
                    downloadedBytes = MEBIBYTE,
                ),
            )
        )

        assertEquals(SyncingProgressType.Spinner, viewItem.syncingProgress.type)
        assertEquals(
            Translator.getString(Res.string.beam_restore_downloading_snapshot_downloaded, "1"),
            viewItem.syncingTextValue,
        )
    }

    @Test
    fun viewItem_catchingUpKnownProgress_displaysStagePercentAndProgressRing() {
        val viewItem = viewItem(
            AdapterState.Syncing(
                progress = 100.0,
                substatus = AdapterState.Substatus.SnapshotRestore(
                    AdapterState.SnapshotRestoreStage.CatchingUp,
                ),
            )
        )

        assertEquals(SyncingProgress(SyncingProgressType.ProgressWithRing, 100.0), viewItem.syncingProgress)
        assertEquals(
            Translator.getString(Res.string.beam_restore_catching_up_progress, "100"),
            viewItem.syncingTextValue,
        )
        assertTrue(viewItem.primaryValue.dimmed)
    }

    @Test
    fun viewItem_scanningKnownProgress_keepsStageSpinner() {
        val viewItem = viewItem(
            AdapterState.Syncing(
                progress = 25.0,
                substatus = AdapterState.Substatus.SnapshotRestore(
                    AdapterState.SnapshotRestoreStage.ScanningWalletOutputs,
                ),
            )
        )

        assertEquals(SyncingProgressType.Spinner, viewItem.syncingProgress.type)
        assertEquals(
            Translator.getString(Res.string.beam_restore_scanning_wallet_outputs),
            viewItem.syncingTextValue,
        )
    }

    // R13: one added entry in each of two shared allow-lists. BEAM must gain the progress ring
    // and the 10% starting value; every other chain's classification must be exactly as before.
    @Test
    fun syncingProgress_beamGainsTheProgressRingWhileOtherChainsAreUnchanged() {
        val beamRing = viewItem(AdapterState.Syncing(progress = 42.0), walletFor(BlockchainType.Beam))
        assertEquals(SyncingProgress(SyncingProgressType.ProgressWithRing, 42.0), beamRing.syncingProgress)

        // Before any real progress arrives BEAM starts where Bitcoin and Zcash start, not at an
        // empty ring: the default and the allow-list entry only make sense together.
        val beamDefault = viewItem(AdapterState.Syncing(progress = null), walletFor(BlockchainType.Beam))
        assertEquals(SyncingProgress(SyncingProgressType.Spinner, 10.0), beamDefault.syncingProgress)

        val bitcoin = viewItem(AdapterState.Syncing(progress = 42.0), walletFor(BlockchainType.Bitcoin))
        assertEquals(SyncingProgress(SyncingProgressType.ProgressWithRing, 42.0), bitcoin.syncingProgress)

        // Ethereum is not in the allow-list and must stay a spinner at its own 50% default.
        val ethereum = viewItem(AdapterState.Syncing(progress = 42.0), walletFor(BlockchainType.Ethereum))
        assertEquals(SyncingProgress(SyncingProgressType.Spinner, 42.0), ethereum.syncingProgress)
        val ethereumDefault = viewItem(AdapterState.Syncing(progress = null), walletFor(BlockchainType.Ethereum))
        assertEquals(SyncingProgress(SyncingProgressType.Spinner, 50.0), ethereumDefault.syncingProgress)
    }

    @Test
    fun lockedBalance_beamExplainsTheMaxPrivacyLockWhileOtherChainsKeepTheTimeLockText() {
        val locked = BalanceData(available = BigDecimal.ONE, timeLocked = BigDecimal.TEN)

        val beam = lockedValue(walletFor(BlockchainType.Beam), locked)
        assertEquals(Res.string.Balance_LockedAmount_Title, (beam.infoTitle as TranslatableString.ResString).id)
        assertEquals(Res.string.beam_locked_balance_info, (beam.info as TranslatableString.ResString).id)

        val bitcoin = lockedValue(walletFor(BlockchainType.Bitcoin), locked)
        assertEquals(Res.string.Info_LockTime_Title, (bitcoin.infoTitle as TranslatableString.ResString).id)
        assertEquals(Res.string.Info_ProcessingBalance_Description, (bitcoin.info as TranslatableString.ResString).id)
    }

    private fun lockedValue(wallet: Wallet, balanceData: BalanceData) = factory.viewItem(
        item = balanceItem(wallet = wallet, balanceData = balanceData),
        currency = currency,
        hideBalance = false,
        watchAccount = false,
        balanceViewType = BalanceViewType.CoinThenFiat,
        isSwappable = true,
        displayDiffOptionType = DisplayDiffOptionType.BOTH,
    ).lockedValues.single()

    private fun walletFor(blockchainType: BlockchainType): Wallet {
        val token = Token(
            coin = Coin(uid = "coin", name = "Coin", code = "COIN"),
            blockchain = Blockchain(type = blockchainType, name = blockchainType.uid, eip3091url = null),
            type = TokenType.Native,
            decimals = 8,
        )
        return checkNotNull(WalletFactory(mockk(relaxed = true)).create(token, zcashMnemonicAccount(), null))
    }

    private fun viewItem(state: AdapterState, wallet: Wallet) = factory.viewItem(
        item = balanceItem(state = state, wallet = wallet),
        currency = currency,
        hideBalance = false,
        watchAccount = false,
        balanceViewType = BalanceViewType.CoinThenFiat,
        isSwappable = true,
        displayDiffOptionType = DisplayDiffOptionType.BOTH,
    )

    private fun viewItem(state: AdapterState) = factory.viewItem(
        item = balanceItem(state = state),
        currency = currency,
        hideBalance = false,
        watchAccount = false,
        balanceViewType = BalanceViewType.CoinThenFiat,
        isSwappable = true,
        displayDiffOptionType = DisplayDiffOptionType.BOTH,
    )

    private fun balanceItem(
        state: AdapterState = AdapterState.Synced,
        transactionsSyncState: AdapterState = state,
        wallet: Wallet = this.wallet,
        balanceData: BalanceData = BalanceData(available = BigDecimal.ONE),
    ) = BalanceItem(
        wallet = wallet,
        balanceData = balanceData,
        state = state,
        sendAllowed = true,
        coinPrice = null,
        transactionsSyncState = transactionsSyncState,
    )

    private companion object {
        const val MEBIBYTE = 1024L * 1024
        val historyError = Exception("history endpoint down")
    }
}
