package cash.p.terminal.tangem.ui.importwallet

import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.tangem.domain.model.ProductType
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.sdk.TangemSdkManager
import cash.p.terminal.tangem.domain.task.ImportPrimaryCardResult
import cash.p.terminal.tangem.domain.task.VerifyPrimaryCardResult
import cash.p.terminal.tangem.domain.usecase.AddressVerificationResult
import cash.p.terminal.tangem.domain.usecase.BackupProceedResult
import cash.p.terminal.tangem.domain.usecase.IClearPendingTangemImportUseCase
import cash.p.terminal.tangem.domain.usecase.IFinalizeTangemImportUseCase
import cash.p.terminal.tangem.domain.usecase.INfcStatusProvider
import cash.p.terminal.tangem.domain.usecase.IPendingTangemImportStore
import cash.p.terminal.tangem.domain.usecase.ITangemBackupSession
import cash.p.terminal.tangem.domain.usecase.ITangemImportAccountProvider
import cash.p.terminal.tangem.domain.usecase.ITangemImportAddressVerifier
import cash.p.terminal.tangem.domain.usecase.ITangemImportMnemonicFactory
import cash.p.terminal.tangem.domain.usecase.ITangemImportNavigationFactory
import cash.p.terminal.tangem.domain.usecase.PendingTangemImport
import cash.p.terminal.tangem.domain.usecase.PendingTangemImportLookup
import cash.p.terminal.tangem.domain.usecase.ResetToFactorySettingsUseCase
import cash.p.terminal.tangem.domain.usecase.SourceWalletData
import cash.p.terminal.tangem.domain.usecase.SourceWalletLoadResult
import cash.p.terminal.tangem.domain.usecase.Step4WalletSnapshot
import cash.p.terminal.tangem.domain.usecase.TangemImportFinalizeResult
import cash.p.terminal.tangem.domain.usecase.TangemImportHardwareServices
import cash.p.terminal.tangem.domain.usecase.TangemImportStage
import cash.p.terminal.tangem.domain.usecase.TangemImportWalletServices
import cash.p.terminal.tangem.domain.usecase.UnsupportedAssetItem
import cash.p.terminal.tangem.domain.usecase.walletPublicKeyHexSet
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import com.tangem.common.card.CardWallet
import com.tangem.common.core.TangemSdkError
import com.tangem.crypto.bip39.Mnemonic
import com.tangem.operations.backup.BackupService
import com.tangem.operations.backup.PrimaryCard
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class TangemImportViewModelTest {

    private val fixture = TangemImportTestFixture()

    @Before
    fun setUp() = fixture.setUp()

    @After
    fun tearDown() = fixture.tearDown()

    @Test
    fun init_ineligibleSource_setsInvalidatedAndEmitsClose() = runTest(fixture.testDispatcher) {
        coEvery { fixture.accountProvider.loadSourceWallet(ACCOUNT_ID) } returns SourceWalletLoadResult.Ineligible
        val events = mutableListOf<TangemImportEvent>()
        val vm = fixture.createViewModel()
        val collector = collectEvents(vm, events)

        advanceUntilIdle()

        assertTrue(vm.uiState.value.isInvalidated)
        assertTrue(events.any { it is TangemImportEvent.Close })
        collector.cancel()
    }

    @Test
    fun init_freshStartWithPendingBackupCompleted_showsStageAwareIncompleteSheet() = runTest(fixture.testDispatcher) {
        fixture.pendingStore.save(pending(stage = TangemImportStage.BACKUP_COMPLETED, linkedBackupCount = 1))
        val vm = fixture.createViewModel()

        advanceUntilIdle()

        val sheet = vm.uiState.value.activeSheet as TangemImportSheet.IncompleteTransfer
        assertEquals("Кошелёк 1", sheet.accountName)
        assertEquals(TangemImportStage.BACKUP_COMPLETED, sheet.stage)
    }

    @Test
    fun introAndRisks_requireAllSixCheckboxesBeforeAdvancingToPrimaryCard() = runTest(fixture.testDispatcher) {
        val vm = fixture.createViewModel()
        advanceUntilIdle()

        assertEquals(TangemImportStep.INTRO, vm.uiState.value.step)
        vm.onAction(TangemImportAction.IntroContinue)
        assertEquals(TangemImportStep.RISKS, vm.uiState.value.step)

        for (i in 0 until 5) {
            vm.onAction(TangemImportAction.ToggleRisk(i))
            assertFalse(vm.uiState.value.allRisksAccepted)
        }
        vm.onAction(TangemImportAction.ConfirmRisks)
        assertEquals(TangemImportStep.RISKS, vm.uiState.value.step)

        vm.onAction(TangemImportAction.ToggleRisk(5))
        assertTrue(vm.uiState.value.allRisksAccepted)
        vm.onAction(TangemImportAction.ConfirmRisks)
        assertEquals(TangemImportStep.PRIMARY_CARD, vm.uiState.value.step)
    }

    @Test
    fun offlineRetryWhileStillOffline_emitsDistinctSheetInstance() = runTest(fixture.testDispatcher) {
        val vm = fixture.createViewModel()
        advanceUntilIdle()
        moveToPrimaryStep(vm)

        every { fixture.nfcStatusProvider.isNfcEnabled() } returns false
        vm.onAction(TangemImportAction.ScanPrimaryCard)
        advanceUntilIdle()
        assertEquals(TangemImportSheet.NfcOff, vm.uiState.value.activeSheet)

        vm.onAction(TangemImportAction.DismissSheet)
        every { fixture.nfcStatusProvider.isNfcEnabled() } returns true
        fixture.connectedFlow.value = false
        vm.onAction(TangemImportAction.ScanPrimaryCard)
        advanceUntilIdle()
        val firstSheet = vm.uiState.value.activeSheet as TangemImportSheet.NoInternet
        assertTrue(firstSheet.isStep1)

        vm.onAction(TangemImportAction.RetryNoInternet(PendingRetryAction.SCAN_PRIMARY))
        advanceUntilIdle()
        val secondSheet = vm.uiState.value.activeSheet as TangemImportSheet.NoInternet
        assertNotEquals(firstSheet.instanceId, secondSheet.instanceId)
    }

    @Test
    fun onScanPrimaryCardClick_incompatibleCards_twinsOmitsCreateWallet1RoutesByEmptyState() =
        runTest(fixture.testDispatcher) {
            val events = mutableListOf<TangemImportEvent>()
            val vm = fixture.createViewModel()
            val collector = collectEvents(vm, events)
            advanceUntilIdle()
            moveToPrimaryStep(vm)

            coEvery { fixture.tangemSdkManager.importProductWallet(any(), any(), any()) } returns
                CompletionResult.Success(ImportPrimaryCardResult.UnsupportedTwinsCard)
            vm.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()
            assertEquals(TangemImportSheet.IncompatibleCard(isWallet1 = false), vm.uiState.value.activeSheet)

            vm.onAction(TangemImportAction.DismissSheet)
            val emptyCard = mockCard(PRIMARY_CARD_ID, wallets = emptyList())
            coEvery { fixture.tangemSdkManager.importProductWallet(any(), any(), any()) } returns
                CompletionResult.Success(
                    ImportPrimaryCardResult.UnsupportedWallet1Card(emptyCard, scanResponse(emptyCard)),
                )
            vm.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()
            assertEquals(TangemImportSheet.IncompatibleCard(isWallet1 = true), vm.uiState.value.activeSheet)

            vm.onAction(TangemImportAction.CreateNewWalletFromSheet)
            advanceUntilIdle()
            assertTrue(events.any { it == TangemImportEvent.NavigateToHardwareOnboarding("Hardware 1") })

            val nonEmptyCard = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(KEY_BYTES)))
            coEvery { fixture.tangemSdkManager.importProductWallet(any(), any(), any()) } returns
                CompletionResult.Success(
                    ImportPrimaryCardResult.UnsupportedWallet1Card(nonEmptyCard, scanResponse(nonEmptyCard)),
                )
            vm.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()
            vm.onAction(TangemImportAction.CreateNewWalletFromSheet)
            advanceUntilIdle()
            assertTrue(events.any { it is TangemImportEvent.NavigateToPage })
            collector.cancel()
        }

    @Test
    fun onScanPrimaryCardClick_cardNotEmpty_opensResetSheetBoundToCardId() = runTest(fixture.testDispatcher) {
        val vm = fixture.createViewModel()
        advanceUntilIdle()
        moveToPrimaryStep(vm)
        coEvery { fixture.tangemSdkManager.importProductWallet(any(), any(), any()) } returns
            CompletionResult.Success(ImportPrimaryCardResult.CardNotEmpty(PRIMARY_CARD_ID))

        vm.onAction(TangemImportAction.ScanPrimaryCard)
        advanceUntilIdle()
        assertEquals(TangemImportSheet.CardNotEmpty(PRIMARY_CARD_ID), vm.uiState.value.activeSheet)

        coEvery { fixture.resetUseCase.resetPrimaryCard(PRIMARY_CARD_ID, false) } returns
            CompletionResult.Success(null to true)
        vm.onAction(TangemImportAction.ResetPrimaryCard(PRIMARY_CARD_ID))
        advanceUntilIdle()
        coVerify(exactly = 1) { fixture.resetUseCase.resetPrimaryCard(PRIMARY_CARD_ID, false) }
        coVerify(exactly = 1) { fixture.accountProvider.retireResetHardwareAccount(PRIMARY_CARD_ID) }
        assertNull(vm.uiState.value.activeSheet)
    }

    @Test
    fun onScanPrimaryCardClick_attestationFailedAndOffline_handleSafely() = runTest(fixture.testDispatcher) {
        val events = mutableListOf<TangemImportEvent>()
        val vm = fixture.createViewModel()
        val collector = collectEvents(vm, events)
        advanceUntilIdle()
        moveToPrimaryStep(vm)

        coEvery { fixture.tangemSdkManager.importProductWallet(any(), any(), any()) } returns
            CompletionResult.Success(ImportPrimaryCardResult.AttestationOffline)
        vm.onAction(TangemImportAction.ScanPrimaryCard)
        advanceUntilIdle()
        val offlineSheet = vm.uiState.value.activeSheet as TangemImportSheet.NoInternet
        assertTrue(offlineSheet.isStep1)
        assertEquals(PendingRetryAction.SCAN_PRIMARY, offlineSheet.retryAction)

        vm.onAction(TangemImportAction.DismissSheet)
        coEvery { fixture.tangemSdkManager.importProductWallet(any(), any(), any()) } returns
            CompletionResult.Success(ImportPrimaryCardResult.AttestationFailed)
        vm.onAction(TangemImportAction.ScanPrimaryCard)
        advanceUntilIdle()
        assertTrue(events.any { it == TangemImportEvent.ShowError(TangemImportErrorReason.ATTESTATION_FAILED) })
        collector.cancel()
    }

    @Test
    fun onScanPrimaryCardClick_incompleteDerivationWithPrimary_savesPendingAndEntersResumeScan() =
        runTest(fixture.testDispatcher) {
            val events = mutableListOf<TangemImportEvent>()
            val vm = fixture.createViewModel()
            val collector = collectEvents(vm, events)
            advanceUntilIdle()
            moveToPrimaryStep(vm)
            val card = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(KEY_BYTES)))
            val partial = scanResponse(card, primaryCard = mockk(relaxed = true))
            coEvery { fixture.tangemSdkManager.importProductWallet(any(), any(), any()) } returns
                CompletionResult.Success(ImportPrimaryCardResult.IncompleteDerivation(PRIMARY_CARD_ID, partial))

            vm.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()

            assertEquals(TangemImportStep.RESUME_PRIMARY_SCAN, vm.uiState.value.step)
            assertEquals(TangemImportStage.AWAITING_BACKUP, fixture.pendingStore.getPending(ACCOUNT_ID)?.stage)
            assertTrue(events.any { it == TangemImportEvent.ShowInfo(TangemImportInfoReason.INCOMPLETE_DERIVATION) })
            collector.cancel()
        }

    @Test
    fun fullHappyPath_primaryTwoBackupsAccessCodeFinalizeAndStep4DeleteWithPassphrase() =
        runTest(fixture.testDispatcher) {
            val events = mutableListOf<TangemImportEvent>()
            coEvery { fixture.accountProvider.loadSourceWallet(ACCOUNT_ID) } returns SourceWalletLoadResult.Loaded(
                defaultSourceWallet(passphrase = "secret-pass"),
            )
            val vm = fixture.createViewModel()
            val collector = collectEvents(vm, events)
            advanceUntilIdle()
            moveToPrimaryStep(vm)

            val primaryCard = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(KEY_BYTES)))
            val primaryObj = mockk<PrimaryCard>(relaxed = true)
            performHappyPrimaryAndTwoBackups(vm, primaryCard, primaryObj)
            performHappyAccessCodeAndTwoBackupFinalize(vm, primaryCard)

            assertEquals(TangemImportStep.VERIFY_AND_CHOOSE, vm.uiState.value.step)
            assertTrue(vm.uiState.value.hasPassphrase)
            assertEquals(11, vm.uiState.value.verifiedNetworksCount)
            assertEquals(2, vm.uiState.value.verifiedBackupCardsCount)

            vm.onAction(TangemImportAction.SelectDeleteSourceWallet(true))
            assertFalse(vm.uiState.value.finishEnabled)
            vm.onAction(TangemImportAction.SetSeedBackedUpConfirmed(true))
            assertTrue(vm.uiState.value.finishEnabled)

            coEvery { fixture.finalizeUseCase.finalize(any(), any(), eq(2), any(), eq(true)) } coAnswers {
                fixture.availabilityFlow.emit(false)
                TangemImportFinalizeResult.Success
            }
            vm.onAction(TangemImportAction.Finish)
            advanceUntilIdle()

            assertTrue(events.any { it == TangemImportEvent.FinishToBalance(sourceDeletionWarning = false) })
            assertFalse(events.any { it is TangemImportEvent.Close })
            collector.cancel()
        }

    @Test
    fun onFinishClick_failureAndSnapshotChanges_rearmObserver() = runTest(fixture.testDispatcher) {
        val events = mutableListOf<TangemImportEvent>()
        val vm = fixture.createViewModel()
        val collector = collectEvents(vm, events)
        advanceUntilIdle()
        fixture.moveToStep4(this, vm)

        vm.onAction(TangemImportAction.SelectDeleteSourceWallet(true))
        vm.onAction(TangemImportAction.SetSeedBackedUpConfirmed(true))

        coEvery { fixture.finalizeUseCase.finalize(any(), any(), any(), any(), true) } returns
            TangemImportFinalizeResult.Failure("db error")
        vm.onAction(TangemImportAction.Finish)
        advanceUntilIdle()
        assertTrue(events.any { it == TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC, "db error") })

        val updatedSnapshot = Step4WalletSnapshot(
            unsupportedTokenQueryIds = setOf("monero|native", "zcash|native"),
            derivationQueries = QUERIES,
            verificationTargets = QUERIES,
            unsupportedAssets = listOf(
                UNSUPPORTED_MONERO,
                UNSUPPORTED_MONERO.copy(tokenQueryId = "zcash|native", coinName = "Zcash", coinCode = "ZEC"),
            ),
        )
        coEvery { fixture.accountProvider.loadStep4Snapshot(ACCOUNT_ID) } returns updatedSnapshot
        coEvery { fixture.finalizeUseCase.finalize(any(), any(), any(), any(), true) } returns
            TangemImportFinalizeResult.UnsupportedAssetsChanged
        vm.onAction(TangemImportAction.Finish)
        advanceUntilIdle()

        assertEquals(2, vm.uiState.value.unsupportedAssets.size)
        assertFalse(vm.uiState.value.seedBackedUpConfirmed)
        assertTrue(events.any { it == TangemImportEvent.ShowInfo(TangemImportInfoReason.UNSUPPORTED_ASSETS_CHANGED) })

        vm.onAction(TangemImportAction.SetSeedBackedUpConfirmed(true))
        coEvery { fixture.finalizeUseCase.finalize(any(), any(), any(), any(), true) } returns
            TangemImportFinalizeResult.SupportedChainsChanged
        vm.onAction(TangemImportAction.Finish)
        advanceUntilIdle()

        assertEquals(TangemImportStep.RESUME_PRIMARY_SCAN, vm.uiState.value.step)
        assertTrue(events.any { it == TangemImportEvent.ShowInfo(TangemImportInfoReason.SUPPORTED_CHAINS_CHANGED) })

        fixture.availabilityFlow.emit(false)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isInvalidated)
        assertTrue(events.any { it is TangemImportEvent.Close })
        collector.cancel()
    }

    @Test
    fun observeSourceAccountAvailability_becomesFalse_wipesStateAndMarksInvalidated() =
        runTest(fixture.testDispatcher) {
            val events = mutableListOf<TangemImportEvent>()
            val vm = fixture.createViewModel()
            val collector = collectEvents(vm, events)
            advanceUntilIdle()

            assertEquals("Кошелёк 1", vm.uiState.value.accountName)
            fixture.availabilityFlow.emit(false)
            advanceUntilIdle()

            assertEquals("", vm.uiState.value.accountName)
            assertTrue(vm.uiState.value.unsupportedAssets.isEmpty())
            assertTrue(vm.uiState.value.isInvalidated)
            assertTrue(events.any { it is TangemImportEvent.Close })
            collector.cancel()
        }

    private suspend fun TestScope.performHappyPrimaryAndTwoBackups(
        vm: TangemImportViewModel,
        primaryCard: Card,
        primaryObj: PrimaryCard,
    ) {
        coEvery { fixture.tangemSdkManager.importProductWallet(any(), any(), any()) } returns
            CompletionResult.Success(
                ImportPrimaryCardResult.Success(scanResponse(primaryCard, primaryCard = primaryObj)),
            )
        vm.onAction(TangemImportAction.ScanPrimaryCard)
        advanceUntilIdle()
        assertEquals(TangemImportStep.ADD_BACKUP, vm.uiState.value.step)

        val backupCard1 = mockCard(BACKUP_CARD_ID_1, wallets = listOf(mockWallet(KEY_BYTES)))
        val backupCard2 = mockCard(BACKUP_CARD_ID_2, wallets = listOf(mockWallet(KEY_BYTES)))
        coEvery { fixture.backupSession.addBackup(ACCOUNT_ID, primaryObj) } returns
            CompletionResult.Success(backupCard1)
        coEvery { fixture.backupSession.addBackup(ACCOUNT_ID, null) } returns
            CompletionResult.Success(backupCard2)
        every { fixture.backupSession.addedBackupCardsCount(ACCOUNT_ID) } returns 0 andThen 1
        every { fixture.backupSession.backupCardIds(ACCOUNT_ID) } returnsMany listOf(
            listOf(BACKUP_CARD_ID_1),
            listOf(BACKUP_CARD_ID_1, BACKUP_CARD_ID_2),
        )
        every { fixture.backupSession.canAddBackupCards(ACCOUNT_ID) } returnsMany listOf(true, false)

        vm.onAction(TangemImportAction.AddBackup)
        advanceUntilIdle()
        assertEquals(TangemImportStep.MORE_BACKUP, vm.uiState.value.step)

        vm.onAction(TangemImportAction.AddBackup)
        advanceUntilIdle()
        assertEquals(TangemImportStep.CREATE_ACCESS_CODE, vm.uiState.value.step)
    }

    private suspend fun TestScope.performHappyAccessCodeAndTwoBackupFinalize(
        vm: TangemImportViewModel,
        primaryCard: Card,
    ) {
        every { fixture.backupSession.setAccessCode(ACCOUNT_ID, "pass1234") } returns CompletionResult.Success(Unit)
        every { fixture.backupSession.currentState(ACCOUNT_ID) } returns BackupService.State.FinalizingPrimaryCard
        vm.onAction(TangemImportAction.ConfirmAccessCode("pass1234"))
        advanceUntilIdle()
        assertEquals(TangemImportStep.FINALIZE_CARDS, vm.uiState.value.step)

        coEvery { fixture.backupSession.proceedBackup(ACCOUNT_ID) } returnsMany listOf(
            CompletionResult.Success(
                BackupProceedResult(primaryCard, BackupService.State.FinalizingBackupCard(1)),
            ),
            CompletionResult.Success(
                BackupProceedResult(
                    mockCard(
                        BACKUP_CARD_ID_1,
                        wallets = listOf(mockWallet(KEY_BYTES)),
                        backupStatus = Card.BackupStatus.Active(2),
                    ),
                    BackupService.State.FinalizingBackupCard(2),
                ),
            ),
            CompletionResult.Success(
                BackupProceedResult(
                    mockCard(
                        BACKUP_CARD_ID_2,
                        wallets = listOf(mockWallet(KEY_BYTES)),
                        backupStatus = Card.BackupStatus.Active(2),
                    ),
                    BackupService.State.Finished,
                ),
            ),
        )

        vm.onAction(TangemImportAction.WriteFinalData)
        advanceUntilIdle()
        assertEquals(BackupService.State.FinalizingBackupCard(1), vm.uiState.value.finalizeState)

        vm.onAction(TangemImportAction.WriteFinalData)
        advanceUntilIdle()
        assertEquals(BackupService.State.FinalizingBackupCard(2), vm.uiState.value.finalizeState)

        vm.onAction(TangemImportAction.WriteFinalData)
        advanceUntilIdle()
    }

    @Test
    fun onScanPrimaryCardClick_pendingSaveFails_doesNotAdvanceToAddBackup() = runTest(fixture.testDispatcher) {
        val events = mutableListOf<TangemImportEvent>()
        val vm = fixture.createViewModel()
        val collector = collectEvents(vm, events)
        advanceUntilIdle()
        moveToPrimaryStep(vm)
        val primaryCard = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(KEY_BYTES)))
        coEvery { fixture.tangemSdkManager.importProductWallet(any(), any(), any()) } returns
            CompletionResult.Success(ImportPrimaryCardResult.Success(scanResponse(primaryCard, mockk(relaxed = true))))
        coEvery { fixture.pendingStore.save(any()) } returns false

        vm.onAction(TangemImportAction.ScanPrimaryCard)
        advanceUntilIdle()

        assertEquals(TangemImportStep.PRIMARY_CARD, vm.uiState.value.step)
        assertTrue(events.any { it == TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC) })
        collector.cancel()
    }

    @Test
    fun onAddBackup_numericSdkError_omitsRawCodeDetail() = runTest(fixture.testDispatcher) {
        val events = mutableListOf<TangemImportEvent>()
        val vm = fixture.createViewModel()
        val collector = collectEvents(vm, events)
        advanceUntilIdle()
        moveToPrimaryStep(vm)
        val primaryCard = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(KEY_BYTES)))
        val primaryObj = mockk<PrimaryCard>(relaxed = true)
        coEvery { fixture.tangemSdkManager.importProductWallet(any(), any(), any()) } returns
            CompletionResult.Success(ImportPrimaryCardResult.Success(scanResponse(primaryCard, primaryObj)))
        vm.onAction(TangemImportAction.ScanPrimaryCard)
        advanceUntilIdle()

        coEvery { fixture.backupSession.addBackup(ACCOUNT_ID, primaryObj) } returns
            CompletionResult.Failure(TangemSdkError.BackupCardAlreadyAdded())
        vm.onAction(TangemImportAction.AddBackup)
        advanceUntilIdle()

        assertTrue(events.any { it == TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC, null) })
        collector.cancel()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TangemImportViewModelRecoveryTest {

    private val fixture = TangemImportTestFixture()

    @Before
    fun setUp() = fixture.setUp()

    @After
    fun tearDown() = fixture.tearDown()

    @Test
    fun onWriteFinalDataClick_firstOfTwoBackupsHasWrongCount_clearsPendingAndShowsExternalBackupChanged() =
        runTest(fixture.testDispatcher) {
            fixture.pendingStore.save(
                pending(
                    stage = TangemImportStage.FINALIZING_BACKUP,
                    backupCardIds = listOf(BACKUP_CARD_ID_1, BACKUP_CARD_ID_2),
                ),
            )
            every { fixture.backupSession.hasIncompletedBackup(ACCOUNT_ID) } returns true
            every { fixture.backupSession.currentState(ACCOUNT_ID) } returns BackupService.State.FinalizingBackupCard(1)
            every { fixture.backupSession.backupCardIds(ACCOUNT_ID) } returns listOf(BACKUP_CARD_ID_1, BACKUP_CARD_ID_2)

            val vm = fixture.createViewModel(resumePending = true)
            advanceUntilIdle()

            val mismatchedBackup1 = mockCard(
                BACKUP_CARD_ID_1,
                wallets = listOf(mockWallet(KEY_BYTES)),
                backupStatus = Card.BackupStatus.Active(1),
            )
            coEvery { fixture.backupSession.proceedBackup(ACCOUNT_ID) } returns CompletionResult.Success(
                BackupProceedResult(mismatchedBackup1, BackupService.State.FinalizingBackupCard(2)),
            )

            vm.onAction(TangemImportAction.WriteFinalData)
            advanceUntilIdle()

            coVerify(exactly = 1) { fixture.clearPendingUseCase.clear(ACCOUNT_ID) }
            assertEquals(TangemImportSheet.ExternalBackupChanged(PRIMARY_CARD_ID), vm.uiState.value.activeSheet)
            assertEquals(BackupService.State.FinalizingBackupCard(1), vm.uiState.value.finalizeState)
        }

    @Test
    fun onWriteFinalDataClick_backupCountMismatchOnFinish_clearsPendingAndShowsExternalBackupChanged() =
        runTest(fixture.testDispatcher) {
            fixture.pendingStore.save(
                pending(stage = TangemImportStage.FINALIZING_BACKUP, backupCardIds = listOf(BACKUP_CARD_ID_1)),
            )
            every { fixture.backupSession.hasIncompletedBackup(ACCOUNT_ID) } returns true
            every { fixture.backupSession.currentState(ACCOUNT_ID) } returns BackupService.State.FinalizingBackupCard(1)
            every { fixture.backupSession.backupCardIds(ACCOUNT_ID) } returns listOf(BACKUP_CARD_ID_1)

            val vm = fixture.createViewModel(resumePending = true)
            advanceUntilIdle()

            val independentlyInitializedBackup = mockCard(
                BACKUP_CARD_ID_1,
                wallets = listOf(mockWallet(KEY_BYTES)),
                backupStatus = Card.BackupStatus.Active(2),
            )
            coEvery { fixture.backupSession.proceedBackup(ACCOUNT_ID) } returns CompletionResult.Success(
                BackupProceedResult(independentlyInitializedBackup, BackupService.State.Finished),
            )

            vm.onAction(TangemImportAction.WriteFinalData)
            advanceUntilIdle()

            coVerify(exactly = 1) { fixture.clearPendingUseCase.clear(ACCOUNT_ID) }
            assertEquals(TangemImportSheet.ExternalBackupChanged(PRIMARY_CARD_ID), vm.uiState.value.activeSheet)
        }

    @Test
    fun onWriteFinalDataClick_snapshotFailureAfterLastBackup_transitionsToResumePrimaryScanAndRecovers() =
        runTest(fixture.testDispatcher) {
            val events = mutableListOf<TangemImportEvent>()
            val vm = fixture.createViewModel()
            val collector = collectEvents(vm, events)
            advanceUntilIdle()
            moveToPrimaryStep(vm)

            val primaryCard = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(KEY_BYTES)))
            val primaryObj = mockk<PrimaryCard>(relaxed = true)
            coEvery { fixture.tangemSdkManager.importProductWallet(any(), any(), any()) } returns
                CompletionResult.Success(
                    ImportPrimaryCardResult.Success(scanResponse(primaryCard, primaryCard = primaryObj)),
                )
            vm.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()

            coEvery { fixture.backupSession.addBackup(ACCOUNT_ID, primaryObj) } returns
                CompletionResult.Success(mockCard(BACKUP_CARD_ID_1, wallets = listOf(mockWallet(KEY_BYTES))))
            every { fixture.backupSession.addedBackupCardsCount(ACCOUNT_ID) } returns 0
            every { fixture.backupSession.backupCardIds(ACCOUNT_ID) } returns listOf(BACKUP_CARD_ID_1)
            every { fixture.backupSession.canAddBackupCards(ACCOUNT_ID) } returns false
            vm.onAction(TangemImportAction.AddBackup)
            advanceUntilIdle()

            every { fixture.backupSession.setAccessCode(ACCOUNT_ID, "pass1234") } returns CompletionResult.Success(Unit)
            every { fixture.backupSession.currentState(ACCOUNT_ID) } returns BackupService.State.FinalizingBackupCard(1)
            vm.onAction(TangemImportAction.ConfirmAccessCode("pass1234"))
            advanceUntilIdle()

            val finalBackupCard = mockCard(
                BACKUP_CARD_ID_1,
                wallets = listOf(mockWallet(KEY_BYTES)),
                backupStatus = Card.BackupStatus.Active(1),
            )
            coEvery { fixture.backupSession.proceedBackup(ACCOUNT_ID) } returns CompletionResult.Success(
                BackupProceedResult(finalBackupCard, BackupService.State.Finished),
            )
            coEvery { fixture.accountProvider.loadStep4Snapshot(ACCOUNT_ID) } throws IOException("transient room error")

            vm.onAction(TangemImportAction.WriteFinalData)
            advanceUntilIdle()

            assertEquals(TangemImportStage.BACKUP_COMPLETED, fixture.pendingStore.getPending(ACCOUNT_ID)?.stage)
            assertEquals(TangemImportStep.RESUME_PRIMARY_SCAN, vm.uiState.value.step)
            assertTrue(events.any { it is TangemImportEvent.ShowError })

            coEvery { fixture.accountProvider.loadStep4Snapshot(ACCOUNT_ID) } returns defaultStep4Snapshot()
            val activePrimary = mockCard(
                PRIMARY_CARD_ID,
                wallets = listOf(mockWallet(KEY_BYTES)),
                backupStatus = Card.BackupStatus.Active(1),
            )
            coEvery { fixture.tangemSdkManager.scanProduct(PRIMARY_CARD_ID, QUERIES, maskCardId = true) } returns
                CompletionResult.Success(scanResponse(activePrimary))

            vm.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()

            assertEquals(TangemImportStep.VERIFY_AND_CHOOSE, vm.uiState.value.step)
            coVerify(exactly = 1) { fixture.backupSession.proceedBackup(ACCOUNT_ID) }
            collector.cancel()
        }

    @Test
    fun onWriteFinalDataClick_backupPublicKeyMismatch_clearsPendingAndShowsMismatchSheet() =
        runTest(fixture.testDispatcher) {
            fixture.pendingStore.save(pending(stage = TangemImportStage.FINALIZING_BACKUP))
            every { fixture.backupSession.hasIncompletedBackup(ACCOUNT_ID) } returns true
            every { fixture.backupSession.currentState(ACCOUNT_ID) } returns BackupService.State.FinalizingBackupCard(1)

            val vm = fixture.createViewModel(resumePending = true)
            advanceUntilIdle()
            assertEquals(TangemImportStep.FINALIZE_CARDS, vm.uiState.value.step)

            val wrongBackupCard = mockCard(BACKUP_CARD_ID_1, wallets = listOf(mockWallet(OTHER_KEY_BYTES)))
            coEvery { fixture.backupSession.proceedBackup(ACCOUNT_ID) } returns CompletionResult.Success(
                BackupProceedResult(wrongBackupCard, BackupService.State.Finished),
            )

            vm.onAction(TangemImportAction.WriteFinalData)
            advanceUntilIdle()

            coVerify(exactly = 1) { fixture.clearPendingUseCase.clear(ACCOUNT_ID) }
            assertEquals(TangemImportSheet.BackupCardPublicKeyMismatch, vm.uiState.value.activeSheet)
        }

    @Test
    fun onWriteFinalDataClick_finishedWithoutCachedResponse_persistsCompletedAndResumesToStep4() =
        runTest(fixture.testDispatcher) {
            fixture.pendingStore.save(
                pending(stage = TangemImportStage.FINALIZING_BACKUP, backupCardIds = listOf(BACKUP_CARD_ID_1)),
            )
            every { fixture.backupSession.hasIncompletedBackup(ACCOUNT_ID) } returns true
            every { fixture.backupSession.currentState(ACCOUNT_ID) } returns BackupService.State.FinalizingBackupCard(1)

            val vm = fixture.createViewModel(resumePending = true)
            advanceUntilIdle()

            val backupCard = mockCard(
                BACKUP_CARD_ID_1,
                wallets = listOf(mockWallet(KEY_BYTES)),
                backupStatus = Card.BackupStatus.Active(1),
            )
            coEvery { fixture.backupSession.proceedBackup(ACCOUNT_ID) } returns CompletionResult.Success(
                BackupProceedResult(backupCard, BackupService.State.Finished),
            )

            vm.onAction(TangemImportAction.WriteFinalData)
            advanceUntilIdle()

            assertEquals(TangemImportStage.BACKUP_COMPLETED, fixture.pendingStore.getPending(ACCOUNT_ID)?.stage)
            assertEquals(TangemImportStep.RESUME_PRIMARY_SCAN, vm.uiState.value.step)

            val primaryAfterRestart = mockCard(
                PRIMARY_CARD_ID,
                wallets = listOf(mockWallet(KEY_BYTES)),
                backupStatus = Card.BackupStatus.Active(1),
            )
            coEvery { fixture.tangemSdkManager.scanProduct(PRIMARY_CARD_ID, QUERIES, maskCardId = true) } returns
                CompletionResult.Success(scanResponse(primaryAfterRestart))

            vm.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()

            assertEquals(TangemImportStep.VERIFY_AND_CHOOSE, vm.uiState.value.step)
            assertEquals(1, vm.uiState.value.verifiedBackupCardsCount)
        }

    @Test
    fun resumePending_caseA_backupCompletedNullAndWrongCount_showsExternalBackupChanged() =
        runTest(fixture.testDispatcher) {
            fixture.pendingStore.save(pending(stage = TangemImportStage.BACKUP_COMPLETED, linkedBackupCount = 2))
            val vmNull = fixture.createViewModel(resumePending = true)
            advanceUntilIdle()

            val nullStatusCard = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(KEY_BYTES)), backupStatus = null)
            coEvery { fixture.tangemSdkManager.scanProduct(PRIMARY_CARD_ID, QUERIES, maskCardId = true) } returns
                CompletionResult.Success(scanResponse(nullStatusCard))

            vmNull.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()
            assertEquals(TangemImportSheet.ExternalBackupChanged(PRIMARY_CARD_ID), vmNull.uiState.value.activeSheet)
            coVerify(exactly = 1) { fixture.clearPendingUseCase.clear(ACCOUNT_ID) }

            fixture.pendingStore.save(pending(stage = TangemImportStage.BACKUP_COMPLETED, linkedBackupCount = 2))
            val vmWrongCount = fixture.createViewModel(resumePending = true)
            advanceUntilIdle()

            val wrongCountCard = mockCard(
                PRIMARY_CARD_ID,
                wallets = listOf(mockWallet(KEY_BYTES)),
                backupStatus = Card.BackupStatus.Active(1),
            )
            coEvery { fixture.tangemSdkManager.scanProduct(PRIMARY_CARD_ID, QUERIES, maskCardId = true) } returns
                CompletionResult.Success(scanResponse(wrongCountCard))

            vmWrongCount.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()
            assertEquals(
                TangemImportSheet.ExternalBackupChanged(PRIMARY_CARD_ID),
                vmWrongCount.uiState.value.activeSheet,
            )
            coVerify(exactly = 2) { fixture.clearPendingUseCase.clear(ACCOUNT_ID) }
        }

    @Test
    fun resumePending_caseC_finalizingPrimaryCard_verifiesWithRequireNoBackupFalse() =
        runTest(fixture.testDispatcher) {
            fixture.pendingStore.save(pending(stage = TangemImportStage.FINALIZING_BACKUP))
            every { fixture.backupSession.hasIncompletedBackup(ACCOUNT_ID) } returns true
            every { fixture.backupSession.currentState(ACCOUNT_ID) } returns BackupService.State.FinalizingPrimaryCard

            val vm = fixture.createViewModel(resumePending = true)
            advanceUntilIdle()
            assertEquals(TangemImportStep.RESUME_PRIMARY_SCAN, vm.uiState.value.step)

            val primaryCard = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(KEY_BYTES)))
            val expectedKeys = primaryCard.walletPublicKeyHexSet()
            coEvery {
                fixture.tangemSdkManager.verifyPrimaryAndDerive(
                    cardId = PRIMARY_CARD_ID,
                    expectedWalletPublicKeys = expectedKeys,
                    requireNoBackup = false,
                    blockchainsToDerive = QUERIES,
                )
            } returns CompletionResult.Success(VerifyPrimaryCardResult.Success(scanResponse(primaryCard)))

            vm.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()
            assertEquals(TangemImportStep.FINALIZE_CARDS, vm.uiState.value.step)
        }

    @Test
    fun resumePending_caseD_sameProcessWithOneBackup_restoresMoreBackupAndAddsSecondWithNullPrimary() =
        runTest(fixture.testDispatcher) {
            fixture.pendingStore.save(pending(stage = TangemImportStage.AWAITING_BACKUP))
            every { fixture.backupSession.hasIncompletedBackup(ACCOUNT_ID) } returns false
            every { fixture.backupSession.primaryCardId(ACCOUNT_ID) } returns PRIMARY_CARD_ID
            every { fixture.backupSession.addedBackupCardsCount(ACCOUNT_ID) } returns 1
            every { fixture.backupSession.isAccessCodeStepEntered(ACCOUNT_ID) } returns false
            every { fixture.backupSession.canAddBackupCards(ACCOUNT_ID) } returns true
            every { fixture.backupSession.backupCardIds(ACCOUNT_ID) } returns listOf(BACKUP_CARD_ID_1)

            val vm = fixture.createViewModel(resumePending = true)
            advanceUntilIdle()

            val primaryCard = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(KEY_BYTES)))
            val expectedKeys = primaryCard.walletPublicKeyHexSet()
            coEvery {
                fixture.tangemSdkManager.verifyPrimaryAndDerive(PRIMARY_CARD_ID, expectedKeys, true, QUERIES)
            } returns CompletionResult.Success(VerifyPrimaryCardResult.Success(scanResponse(primaryCard)))

            vm.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()
            assertEquals(TangemImportStep.MORE_BACKUP, vm.uiState.value.step)

            val backupCard2 = mockCard(BACKUP_CARD_ID_2, wallets = listOf(mockWallet(KEY_BYTES)))
            coEvery { fixture.backupSession.addBackup(ACCOUNT_ID, null) } returns CompletionResult.Success(backupCard2)
            every { fixture.backupSession.backupCardIds(ACCOUNT_ID) } returns listOf(BACKUP_CARD_ID_1, BACKUP_CARD_ID_2)
            every { fixture.backupSession.canAddBackupCards(ACCOUNT_ID) } returns false

            vm.onAction(TangemImportAction.AddBackup)
            advanceUntilIdle()
            coVerify(exactly = 1) { fixture.backupSession.addBackup(ACCOUNT_ID, null) }
            assertEquals(TangemImportStep.CREATE_ACCESS_CODE, vm.uiState.value.step)
        }

    @Test
    fun onAddBackupClick_failures_handleAlreadyCreatedNotEmptyIssuerOfflineAndRefusePrimaryReset() =
        runTest(fixture.testDispatcher) {
            val vm = fixture.createViewModel()
            advanceUntilIdle()
            moveToPrimaryStep(vm)
            val primaryCard = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(KEY_BYTES)))
            coEvery { fixture.tangemSdkManager.importProductWallet(any(), any(), any()) } returns
                CompletionResult.Success(
                    ImportPrimaryCardResult.Success(scanResponse(primaryCard, primaryCard = mockk(relaxed = true))),
                )
            vm.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()

            coEvery { fixture.backupSession.addBackup(ACCOUNT_ID, any()) } returns
                CompletionResult.Failure(TangemSdkError.BackupFailedAlreadyCreated())
            vm.onAction(TangemImportAction.AddBackup)
            advanceUntilIdle()
            assertEquals(TangemImportSheet.BackupCardAlreadyHasBackup, vm.uiState.value.activeSheet)

            vm.onAction(TangemImportAction.DismissSheet)
            coEvery { fixture.backupSession.addBackup(ACCOUNT_ID, any()) } returns
                CompletionResult.Failure(TangemSdkError.IssuerSignatureLoadingFailed())
            vm.onAction(TangemImportAction.AddBackup)
            advanceUntilIdle()
            val noInternetSheet = vm.uiState.value.activeSheet as TangemImportSheet.NoInternet
            assertFalse(noInternetSheet.isStep1)
            assertEquals(PendingRetryAction.ADD_BACKUP, noInternetSheet.retryAction)

            vm.onAction(TangemImportAction.DismissSheet)
            coEvery { fixture.backupSession.addBackup(ACCOUNT_ID, any()) } returns
                CompletionResult.Failure(TangemSdkError.BackupFailedNotEmptyWallets(BACKUP_CARD_ID_1))
            vm.onAction(TangemImportAction.AddBackup)
            advanceUntilIdle()
            assertEquals(TangemImportSheet.BackupCardNotEmpty(BACKUP_CARD_ID_1), vm.uiState.value.activeSheet)

            vm.onAction(TangemImportAction.ResetBackupCard(PRIMARY_CARD_ID))
            advanceUntilIdle()
            coVerify(exactly = 0) { fixture.resetUseCase.resetPrimaryCard(PRIMARY_CARD_ID, any()) }
        }

    @Test
    fun resumePending_caseD_accessCodeStepEnteredAndCaseEKeyMismatch_routeProperly() =
        runTest(fixture.testDispatcher) {
            fixture.pendingStore.save(pending(stage = TangemImportStage.AWAITING_BACKUP))
            every { fixture.backupSession.hasIncompletedBackup(ACCOUNT_ID) } returns false
            every { fixture.backupSession.primaryCardId(ACCOUNT_ID) } returns PRIMARY_CARD_ID
            every { fixture.backupSession.addedBackupCardsCount(ACCOUNT_ID) } returns 1
            every { fixture.backupSession.isAccessCodeStepEntered(ACCOUNT_ID) } returns true
            every { fixture.backupSession.canAddBackupCards(ACCOUNT_ID) } returns true

            val vm = fixture.createViewModel(resumePending = true)
            advanceUntilIdle()
            val primaryCard = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(KEY_BYTES)))
            coEvery { fixture.tangemSdkManager.verifyPrimaryAndDerive(PRIMARY_CARD_ID, any(), true, QUERIES) } returns
                CompletionResult.Success(VerifyPrimaryCardResult.Success(scanResponse(primaryCard)))
            vm.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()
            assertEquals(TangemImportStep.CREATE_ACCESS_CODE, vm.uiState.value.step)

            every { fixture.backupSession.addedBackupCardsCount(ACCOUNT_ID) } returns 0
            val vmE = fixture.createViewModel(resumePending = true)
            advanceUntilIdle()
            verify { fixture.backupSession.discardSavedBackup(ACCOUNT_ID) }
            val wrongCard = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(OTHER_KEY_BYTES)))
            coEvery { fixture.tangemSdkManager.scanProduct(PRIMARY_CARD_ID, QUERIES, maskCardId = true) } returns
                CompletionResult.Success(scanResponse(wrongCard))
            vmE.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()
            assertEquals(TangemImportSheet.AddressMismatch, vmE.uiState.value.activeSheet)
        }

    @Test
    fun resumePending_finalizingBackupAfterSdkReset_failsClosedWithExternalBackupChanged() =
        runTest(fixture.testDispatcher) {
            fixture.pendingStore.save(
                pending(
                    stage = TangemImportStage.FINALIZING_BACKUP,
                    backupCardIds = listOf(BACKUP_CARD_ID_1),
                ),
            )
            every { fixture.backupSession.hasIncompletedBackup(ACCOUNT_ID) } returns false
            every { fixture.backupSession.addedBackupCardsCount(ACCOUNT_ID) } returns 0

            val vm = fixture.createViewModel(resumePending = true)
            advanceUntilIdle()
            assertEquals(TangemImportStep.RESUME_PRIMARY_SCAN, vm.uiState.value.step)

            val activePrimary = mockCard(
                PRIMARY_CARD_ID,
                wallets = listOf(mockWallet(KEY_BYTES)),
                backupStatus = Card.BackupStatus.Active(1),
            )
            coEvery { fixture.tangemSdkManager.scanProduct(PRIMARY_CARD_ID, QUERIES, maskCardId = true) } returns
                CompletionResult.Success(scanResponse(activePrimary))

            vm.onAction(TangemImportAction.ScanPrimaryCard)
            advanceUntilIdle()

            assertEquals(TangemImportSheet.ExternalBackupChanged(PRIMARY_CARD_ID), vm.uiState.value.activeSheet)
            coVerify(exactly = 1) { fixture.clearPendingUseCase.clear(ACCOUNT_ID) }
        }

    @Test
    fun resumeWithStalePendingBackupCount_reconcilesWithLiveSdkSession() = runTest(fixture.testDispatcher) {
        fixture.pendingStore.save(
            pending(
                stage = TangemImportStage.FINALIZING_BACKUP,
                backupCardIds = listOf(BACKUP_CARD_ID_1),
            ),
        )
        every { fixture.backupSession.hasIncompletedBackup(ACCOUNT_ID) } returns true
        every { fixture.backupSession.currentState(ACCOUNT_ID) } returns BackupService.State.FinalizingBackupCard(1)
        every { fixture.backupSession.backupCardIds(ACCOUNT_ID) } returns listOf(BACKUP_CARD_ID_1, BACKUP_CARD_ID_2)

        val vm = fixture.createViewModel(resumePending = true)
        advanceUntilIdle()

        val activeTwoBackupCard = mockCard(
            BACKUP_CARD_ID_1,
            wallets = listOf(mockWallet(KEY_BYTES)),
            backupStatus = Card.BackupStatus.Active(2),
        )
        coEvery { fixture.backupSession.proceedBackup(ACCOUNT_ID) } returns CompletionResult.Success(
            BackupProceedResult(activeTwoBackupCard, BackupService.State.FinalizingBackupCard(2)),
        )

        vm.onAction(TangemImportAction.WriteFinalData)
        advanceUntilIdle()

        assertNull(vm.uiState.value.activeSheet)
        assertEquals(BackupService.State.FinalizingBackupCard(2), vm.uiState.value.finalizeState)
    }

    @Test
    fun onFinishClick_unsupportedAssetsChanged_keepsBusyDuringSnapshotRefresh() = runTest(fixture.testDispatcher) {
        val vm = fixture.createViewModel()
        advanceUntilIdle()
        fixture.moveToStep4(this, vm)
        var busyDuringRefresh = false
        coEvery { fixture.finalizeUseCase.finalize(any(), any(), any(), any(), any()) } returns
            TangemImportFinalizeResult.UnsupportedAssetsChanged
        coEvery { fixture.accountProvider.loadStep4Snapshot(ACCOUNT_ID) } answers {
            busyDuringRefresh = vm.uiState.value.isBusy
            defaultStep4Snapshot()
        }

        vm.onAction(TangemImportAction.Finish)
        advanceUntilIdle()

        assertTrue(busyDuringRefresh)
        assertFalse(vm.uiState.value.isBusy)
    }

    @Test
    fun init_unreadablePendingTransfer_closesInsteadOfStartingFreshImport() = runTest(fixture.testDispatcher) {
        coEvery { fixture.pendingStore.lookupPending(ACCOUNT_ID) } returns PendingTangemImportLookup.Unreadable
        val events = mutableListOf<TangemImportEvent>()
        val vm = fixture.createViewModel()
        val collector = collectEvents(vm, events)

        advanceUntilIdle()

        assertTrue(vm.uiState.value.isInvalidated)
        assertTrue(events.any { it == TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC) })
        assertTrue(events.any { it is TangemImportEvent.Close })
        collector.cancel()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private class TangemImportTestFixture {
    val testDispatcher = StandardTestDispatcher()

    lateinit var accountProvider: ITangemImportAccountProvider
    lateinit var addressVerifier: ITangemImportAddressVerifier
    lateinit var finalizeUseCase: IFinalizeTangemImportUseCase
    lateinit var backupSession: ITangemBackupSession
    lateinit var pendingStore: IPendingTangemImportStore
    lateinit var clearPendingUseCase: IClearPendingTangemImportUseCase
    lateinit var tangemSdkManager: TangemSdkManager
    lateinit var resetUseCase: ResetToFactorySettingsUseCase
    lateinit var nfcStatusProvider: INfcStatusProvider
    lateinit var connectivityManager: IConnectivityManager
    lateinit var mnemonicFactory: ITangemImportMnemonicFactory
    lateinit var navigationFactory: ITangemImportNavigationFactory

    lateinit var availabilityFlow: MutableSharedFlow<Boolean>
    lateinit var connectedFlow: MutableStateFlow<Boolean>
    lateinit var pendingMapFlow: MutableStateFlow<Map<String, PendingTangemImport>>

    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        availabilityFlow = MutableSharedFlow(replay = 1)
        availabilityFlow.tryEmit(true)
        connectedFlow = MutableStateFlow(true)
        pendingMapFlow = MutableStateFlow(emptyMap())

        accountProvider = mockk(relaxed = true) {
            coEvery { loadSourceWallet(ACCOUNT_ID) } returns SourceWalletLoadResult.Loaded(defaultSourceWallet())
            coEvery { loadStep4Snapshot(ACCOUNT_ID) } returns defaultStep4Snapshot()
            every { observeSourceAccountAvailability(ACCOUNT_ID) } returns availabilityFlow
        }
        addressVerifier = mockk(relaxed = true) {
            coEvery { verify(any(), any(), any()) } returns AddressVerificationResult.Matched(11)
        }
        finalizeUseCase = mockk(relaxed = true) {
            coEvery { finalize(any(), any(), any(), any(), any()) } returns TangemImportFinalizeResult.Success
        }
        backupSession = mockk(relaxed = true)
        pendingStore = mockk(relaxed = true) {
            every { this@mockk.pendingMapFlow } returns this@TangemImportTestFixture.pendingMapFlow
            coEvery { getPending(ACCOUNT_ID) } answers { pendingMapFlow.value[ACCOUNT_ID] }
            coEvery { lookupPending(ACCOUNT_ID) } answers {
                pendingMapFlow.value[ACCOUNT_ID]?.let(PendingTangemImportLookup::Found)
                    ?: PendingTangemImportLookup.Missing
            }
            coEvery { save(any()) } answers {
                val p = firstArg<PendingTangemImport>()
                this@TangemImportTestFixture.pendingMapFlow.value =
                    this@TangemImportTestFixture.pendingMapFlow.value + (p.sourceAccountId to p)
                true
            }
            coEvery { clear(ACCOUNT_ID) } answers {
                this@TangemImportTestFixture.pendingMapFlow.value =
                    this@TangemImportTestFixture.pendingMapFlow.value - ACCOUNT_ID
            }
        }
        clearPendingUseCase = mockk(relaxed = true) {
            coEvery { clear(ACCOUNT_ID) } coAnswers {
                backupSession.discardSavedBackup(ACCOUNT_ID)
                pendingStore.clear(ACCOUNT_ID)
            }
        }
        tangemSdkManager = mockk(relaxed = true)
        resetUseCase = mockk(relaxed = true)
        nfcStatusProvider = mockk(relaxed = true) {
            every { hasNfcHardware() } returns true
            every { isNfcEnabled() } returns true
        }
        connectivityManager = mockk(relaxed = true) {
            every { isConnected } returns connectedFlow
        }
        mnemonicFactory = mockk(relaxed = true) {
            coEvery { create(any()) } returns CompletionResult.Success(mockk<Mnemonic>(relaxed = true))
        }
        navigationFactory = mockk(relaxed = true) {
            every { hardwareWalletPage() } returns mockk<HSPage>(relaxed = true)
            every { nextHardwareAccountName() } returns "Hardware 1"
        }
    }

    fun tearDown() {
        Dispatchers.resetMain()
    }

    fun createViewModel(resumePending: Boolean = false) = TangemImportViewModel(
        accountId = ACCOUNT_ID,
        resumePending = resumePending,
        walletServices = TangemImportWalletServices(
            accountProvider = accountProvider,
            addressVerifier = addressVerifier,
            finalizeTangemImportUseCase = finalizeUseCase,
            pendingStore = pendingStore,
            clearPendingTangemImportUseCase = clearPendingUseCase,
        ),
        hardwareServices = TangemImportHardwareServices(
            backupSession = backupSession,
            tangemSdkManager = tangemSdkManager,
            resetToFactorySettingsUseCase = resetUseCase,
            nfcStatusProvider = nfcStatusProvider,
            connectivityManager = connectivityManager,
            mnemonicFactory = mnemonicFactory,
            navigationFactory = navigationFactory,
        ),
    )

    suspend fun moveToStep4(scope: TestScope, vm: TangemImportViewModel) {
        pendingStore.save(pending(stage = TangemImportStage.BACKUP_COMPLETED, linkedBackupCount = 1))
        vm.onAction(TangemImportAction.ContinueIncompleteTransfer)
        scope.advanceUntilIdle()
        val primaryCard = mockCard(
            PRIMARY_CARD_ID,
            wallets = listOf(mockWallet(KEY_BYTES)),
            backupStatus = Card.BackupStatus.Active(1),
        )
        coEvery { tangemSdkManager.scanProduct(PRIMARY_CARD_ID, QUERIES, maskCardId = true) } returns
            CompletionResult.Success(scanResponse(primaryCard))
        vm.onAction(TangemImportAction.ScanPrimaryCard)
        scope.advanceUntilIdle()
    }
}

private const val ACCOUNT_ID = "acc-1"
private const val PRIMARY_CARD_ID = "AF99000000004821"
private const val BACKUP_CARD_ID_1 = "AF99000000004822"
private const val BACKUP_CARD_ID_2 = "AF99000000004823"
private val KEY_BYTES = ByteArray(33) { 7 }
private val OTHER_KEY_BYTES = ByteArray(33) { 9 }
private val QUERIES = listOf(TokenQuery(BlockchainType.Ethereum, TokenType.Native))
private val UNSUPPORTED_MONERO = UnsupportedAssetItem(
    tokenQueryId = "monero|native",
    blockchainName = "Monero",
    coinName = "Monero",
    coinCode = "XMR",
    coinUid = "monero",
    badge = null,
    balanceTotal = BigDecimal("1.2"),
)

@OptIn(ExperimentalCoroutinesApi::class)
private fun TestScope.collectEvents(
    vm: TangemImportViewModel,
    events: MutableList<TangemImportEvent>,
) = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
    vm.events.collect { events.add(it) }
}

private fun moveToPrimaryStep(vm: TangemImportViewModel) {
    vm.onAction(TangemImportAction.IntroContinue)
    for (i in 0 until 6) vm.onAction(TangemImportAction.ToggleRisk(i))
    vm.onAction(TangemImportAction.ConfirmRisks)
}

private fun defaultSourceWallet(passphrase: String = "") = SourceWalletData(
    accountId = ACCOUNT_ID,
    accountName = "Кошелёк 1",
    words = List(12) { "word" },
    passphrase = passphrase,
    derivationQueries = QUERIES,
    verificationTargets = QUERIES,
    unsupportedAssets = listOf(UNSUPPORTED_MONERO),
)

private fun defaultStep4Snapshot() = Step4WalletSnapshot(
    unsupportedTokenQueryIds = setOf("monero|native"),
    derivationQueries = QUERIES,
    verificationTargets = QUERIES,
    unsupportedAssets = listOf(UNSUPPORTED_MONERO),
)

private fun pending(
    stage: TangemImportStage,
    linkedBackupCount: Int = 0,
    backupCardIds: List<String> = listOf(BACKUP_CARD_ID_1),
) = PendingTangemImport(
    sourceAccountId = ACCOUNT_ID,
    primaryCardId = PRIMARY_CARD_ID,
    primaryWalletPublicKeys = mockCard(PRIMARY_CARD_ID, wallets = listOf(mockWallet(KEY_BYTES)))
        .walletPublicKeyHexSet(),
    backupCardIds = backupCardIds,
    linkedBackupCount = linkedBackupCount,
    stage = stage,
)

private fun scanResponse(
    card: Card,
    primaryCard: PrimaryCard? = null,
) = ScanResponse(
    card = card,
    productType = ProductType.Wallet2,
    walletData = null,
    primaryCard = primaryCard,
)

private fun mockCard(
    cardId: String,
    wallets: List<CardWallet>,
    backupStatus: Card.BackupStatus? = Card.BackupStatus.NoBackup,
): Card = mockk(relaxed = true) {
    every { this@mockk.cardId } returns cardId
    every { this@mockk.wallets } returns wallets
    every { this@mockk.backupStatus } returns backupStatus
}

private fun mockWallet(key: ByteArray): CardWallet = mockk(relaxed = true) {
    every { publicKey } returns key
}
