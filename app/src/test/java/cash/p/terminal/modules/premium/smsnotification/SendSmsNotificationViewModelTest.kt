package cash.p.terminal.modules.premium.smsnotification

import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.adapters.zcash.ZcashAddressDeriver
import cash.p.terminal.feature.logging.domain.usecase.GetZecWalletsUseCase
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.offline.OperationAvailability
import cash.p.terminal.modules.pin.SendZecOnDuressUseCase
import cash.p.terminal.modules.pin.SendZecResult
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.managers.UserManager
import cash.p.zcash.AddressReceivers
import cash.p.zcash.Addresses
import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashException
import cash.p.zcash.ZcashSdk
import cash.p.zcash.addressKind
import cash.p.zcash.addressReceivers
import cash.p.zcash.orchardOnlyAddress
import cash.p.zcash.saplingOnlyAddress
import io.horizontalsystems.core.ISmsNotificationSettings
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import io.reactivex.processors.PublishProcessor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SendSmsNotificationViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher))
    private val adaptersReady = PublishProcessor.create<Map<Wallet, IAdapter>>()

    private val smsNotificationSettings = mockk<ISmsNotificationSettings>(relaxed = true)
    private val getZecWalletsUseCase = mockk<GetZecWalletsUseCase>()
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val userManager = mockk<UserManager>()
    private val sendZecOnDuressUseCase = mockk<SendZecOnDuressUseCase>()
    private val offlineOperationGate = mockk<OfflineOperationGate>()
    private val zcashAddressDeriver = mockk<ZcashAddressDeriver>()

    private val account = createAccount(id = ACCOUNT_ID, name = "Wallet 1")
    private val shieldedWallet = createZecWallet(account, TokenType.AddressSpecType.Shielded)
    private val unifiedWallet = createZecWallet(account, TokenType.AddressSpecType.Unified)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { userManager.getUserLevel() } returns LEVEL
        coEvery { getZecWalletsUseCase.getZecWallets() } returns listOf(shieldedWallet, unifiedWallet)
        every { adapterManager.getAdapterForWallet<ISendZcashAdapter>(any()) } returns null
        every { adapterManager.adaptersReadyObservable } returns adaptersReady
        every { offlineOperationGate.availability(any(), any(), any()) } answers {
            OfflineOperationGate.availability(enabled = secondArg(), offline = false, supported = thirdArg())
        }
        coEvery { zcashAddressDeriver.addresses(any()) } returns OWN_ADDRESSES

        mockkObject(Translator)
        every { Translator.getString(any<StringResource>(), *anyVararg()) } answers {
            firstArg<StringResource>().key
        }

        mockkStatic(ZCASH_SDK_EXTENSIONS)
        every { ZcashSdk.addressKind(any(), any()) } answers {
            val addr = secondArg<String>()
            when {
                addr.startsWith("zs1", ignoreCase = true) -> ZcashAddressKind.SAPLING
                addr.startsWith("u1", ignoreCase = true) -> ZcashAddressKind.UNIFIED
                addr.startsWith("tex1", ignoreCase = true) -> ZcashAddressKind.TEX
                addr.startsWith("t1", ignoreCase = true) || addr.startsWith("t3", ignoreCase = true) ->
                    ZcashAddressKind.TRANSPARENT

                else -> null
            }
        }
        every { ZcashSdk.addressReceivers(any(), any()) } answers {
            val addr = secondArg<String>()
            when {
                addr.equals(SAPLING_ONLY_UA, ignoreCase = true) ->
                    AddressReceivers(hasTransparent = false, hasSapling = true, hasOrchard = false)

                addr.startsWith("u1", ignoreCase = true) ->
                    AddressReceivers(hasTransparent = true, hasSapling = true, hasOrchard = true)

                else -> throw ZcashException("not a UA")
            }
        }
        every { ZcashSdk.orchardOnlyAddress(any(), any()) } returns null
        every { ZcashSdk.saplingOnlyAddress(any(), any()) } returns null
    }

    @After
    fun tearDown() {
        unmockkStatic(ZCASH_SDK_EXTENSIONS)
        unmockkObject(Translator)
        Dispatchers.resetMain()
    }

    @Test
    fun init_flagOn_isEnabledTrue() {
        stubSavedSettings(enabled = true)

        assertTrue(createViewModel().uiState.isEnabled)
    }

    @Test
    fun init_flagOff_isEnabledFalse() {
        stubSavedSettings(enabled = false)

        assertFalse(createViewModel().uiState.isEnabled)
    }

    @Test
    fun onEnabledChange_off_persistsFlagAndKeepsSavedSettings() {
        stubSavedSettings(enabled = true)
        val viewModel = createViewModel()

        viewModel.onEnabledChange(false)

        assertFalse(viewModel.uiState.isEnabled)
        verify { smsNotificationSettings.setSmsNotificationEnabled(LEVEL, false) }
        verify(exactly = 0) {
            smsNotificationSettings.saveSmsNotificationConfig(any(), any(), any(), any(), any())
        }
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationAccountId(any(), any()) }
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationAddress(any(), any()) }
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationMemo(any(), any()) }
    }

    @Test
    fun onEnabledChange_offWhileTestSyncing_cancelsTestBeforeSend() = runTest(dispatcher) {
        stubSavedSettings(enabled = true)
        val sendStarted = CompletableDeferred<Unit>()
        val sendCancelled = CompletableDeferred<Unit>()
        coEvery { sendZecOnDuressUseCase.sendTestTransaction(any(), any(), any()) } coAnswers {
            sendStarted.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                sendCancelled.complete(Unit)
            }
        }
        val viewModel = createViewModel()
        viewModel.onTestSmsClick()
        withTimeout(TIMEOUT_MS) { sendStarted.await() }
        assertEquals(TestResult.Syncing, viewModel.uiState.testResult)

        viewModel.onEnabledChange(false)

        withTimeout(TIMEOUT_MS) { sendCancelled.await() }
        assertNull(viewModel.uiState.testResult)
    }

    @Test
    fun onEnabledChange_off_disablesSaveAndTest() {
        stubSavedSettings(enabled = true)
        val viewModel = createViewModel()
        viewModel.onAddressChanged(ADDRESS)
        assertTrue(viewModel.uiState.isSaveEnabled)

        viewModel.onEnabledChange(false)

        assertFalse(viewModel.uiState.isSaveEnabled)
        assertEquals(OperationAvailability.Unavailable, viewModel.uiState.testAvailability)
    }

    @Test
    fun onSaveClick_afterSwitchedOff_doesNotSave() {
        stubSavedSettings(enabled = true)
        val viewModel = createViewModel()
        viewModel.onEnabledChange(false)
        viewModel.onAddressChanged("zs1otherrecipient")

        viewModel.onSaveClick()

        verify(exactly = 0) {
            smsNotificationSettings.saveSmsNotificationConfig(any(), any(), any(), any(), any())
        }
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationAddress(any(), any()) }
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationEnabled(LEVEL, true) }
    }

    @Test
    fun onTestSmsClick_afterSwitchedOff_doesNotSend() {
        stubSavedSettings(enabled = true)
        val viewModel = createViewModel()
        viewModel.onEnabledChange(false)

        viewModel.onTestSmsClick()

        coVerify(exactly = 0) { sendZecOnDuressUseCase.sendTestTransaction(any(), any(), any()) }
    }

    @Test
    fun onAddressChanged_texAddress_showsErrorAndDisablesSaveAndTest() {
        stubSavedSettings(enabled = true)
        val viewModel = createViewModel()

        viewModel.onAddressChanged(TEX_ADDRESS)

        assertEquals("send_sms_transparent_address_not_allowed", viewModel.uiState.addressError?.message)
        assertFalse(viewModel.uiState.isSaveEnabled)
        assertEquals(OperationAvailability.Unavailable, viewModel.uiState.testAvailability)
    }

    @Test
    fun onAddressChanged_postQuantumAddress_showsErrorAndDisablesSaveAndTest() {
        every { ZcashSdk.addressKind(PQ_ADDRESS, any()) } returns ZcashAddressKind.POST_QUANTUM
        stubSavedSettings(enabled = true)
        val viewModel = createViewModel()

        viewModel.onAddressChanged(PQ_ADDRESS)

        assertEquals("zcash_duress_post_quantum_recipient", viewModel.uiState.addressError?.message)
        assertFalse(viewModel.uiState.isSaveEnabled)
        assertEquals(OperationAvailability.Unavailable, viewModel.uiState.testAvailability)
    }

    @Test
    fun validateAddress_activeSyncedZeroSapling_blocksLegacySaplingAndSaplingOnlyUa() {
        stubActiveShieldedAdapter(available = BigDecimal.ZERO, synced = true)
        stubSavedSettings(enabled = true, address = ADDRESS)
        val viewModel = createViewModel()

        assertEquals("send_zcash_sapling_pool_closed", viewModel.uiState.addressError?.message)
        assertFalse(viewModel.uiState.showSaplingPoolWarning)
        assertFalse(viewModel.uiState.isSaveEnabled)
        assertEquals(OperationAvailability.Unavailable, viewModel.uiState.testAvailability)

        viewModel.onAddressChanged(SAPLING_ONLY_UA)

        assertEquals("send_zcash_sapling_pool_closed", viewModel.uiState.addressError?.message)
        assertFalse(viewModel.uiState.isSaveEnabled)
        assertEquals(OperationAvailability.Unavailable, viewModel.uiState.testAvailability)
    }

    @Test
    fun validateAddress_activeSyncedFundedSapling_allowsAndRoutesThroughShieldedWallet() {
        stubActiveShieldedAdapter(available = BigDecimal("0.01"), synced = true)
        stubSavedSettings(enabled = true, address = ADDRESS)
        val viewModel = createViewModel()

        assertNull(viewModel.uiState.addressError)
        assertFalse(viewModel.uiState.showSaplingPoolWarning)
        assertTrue(viewModel.uiState.isSaveEnabled)
        assertEquals(OperationAvailability.Available, viewModel.uiState.testAvailability)
        assertEquals(shieldedWallet, viewModel.uiState.selectedWallet?.wallet)
    }

    @Test
    fun validateAddress_inactiveAccountWithShieldedWallet_allowsWithSaplingWarning() {
        stubSavedSettings(enabled = true, address = ADDRESS)
        val viewModel = createViewModel()

        assertNull(viewModel.uiState.addressError)
        assertTrue(viewModel.uiState.showSaplingPoolWarning)
        assertTrue(viewModel.uiState.isSaveEnabled)
    }

    @Test
    fun validateAddress_unifiedOnlyAccount_blocksSaplingRecipientWithoutWarning() {
        coEvery { getZecWalletsUseCase.getZecWallets() } returns listOf(unifiedWallet)
        stubSavedSettings(enabled = true, address = ADDRESS)
        val viewModel = createViewModel()

        assertEquals("send_zcash_sapling_pool_closed", viewModel.uiState.addressError?.message)
        assertFalse(viewModel.uiState.showSaplingPoolWarning)
        assertFalse(viewModel.uiState.isSaveEnabled)
    }

    @Test
    fun validateSaveAndTest_untrimmedAddress_trimsCleanlyEverywhere() = runTest(dispatcher) {
        stubSavedSettings(enabled = true, address = "$UNIFIED_ADDRESS\n")
        coEvery { sendZecOnDuressUseCase.sendTestTransaction(any(), any(), any()) } returns SendZecResult.Success
        val viewModel = createViewModel()

        assertNull(viewModel.uiState.addressError)
        assertTrue(viewModel.uiState.isSaveEnabled)

        viewModel.onAddressChanged("  $UNIFIED_ADDRESS\n")
        assertNull(viewModel.uiState.addressError)

        viewModel.onSaveClick()
        assertEquals(UNIFIED_ADDRESS, viewModel.uiState.address)
        verify {
            smsNotificationSettings.saveSmsNotificationConfig(
                level = LEVEL,
                accountId = ACCOUNT_ID,
                address = UNIFIED_ADDRESS,
                memo = "memo",
                enabled = true,
            )
        }

        viewModel.onTestSmsClick()
        coVerify { sendZecOnDuressUseCase.sendTestTransaction(unifiedWallet, UNIFIED_ADDRESS, "memo") }
    }

    @Test
    fun validateAddress_inactiveSelfRecipientsViaDeriver_blocksUppercaseOrchardAndSaplingKeyUa() {
        stubSavedSettings(enabled = true, address = "")
        val viewModel = createViewModel()

        viewModel.onAddressChanged(OWN_ADDRESSES.sapling.orEmpty().uppercase())
        assertEquals("send_sms_same_wallet_error", viewModel.uiState.addressError?.message)
        assertFalse(viewModel.uiState.isSaveEnabled)

        val orchardUa = "u1combinedownorchard"
        every { ZcashSdk.orchardOnlyAddress(orchardUa, any()) } returns OWN_ADDRESSES.orchard
        viewModel.onAddressChanged(orchardUa)
        assertEquals("send_sms_same_wallet_error", viewModel.uiState.addressError?.message)
        assertFalse(viewModel.uiState.isSaveEnabled)

        val saplingAccount = createAccount(
            id = "sapling-account",
            name = "Sapling Key",
            type = AccountType.ZCashSaplingKey("secret-extended-key-main1abc"),
        )
        val importedWallet = createZecWallet(saplingAccount, TokenType.AddressSpecType.Shielded)
        coEvery { getZecWalletsUseCase.getZecWallets() } returns listOf(importedWallet)
        coEvery { zcashAddressDeriver.addresses(any()) } returns Addresses(
            unified = null,
            sapling = "zs1importedsapling",
            orchard = null,
            transparent = null,
            diversifierIndex = 0,
        )
        every { ZcashSdk.saplingOnlyAddress(SAPLING_ONLY_UA, any()) } returns "zs1importedsapling"

        val importedViewModel = createViewModel()
        importedViewModel.onAccountSelected(saplingAccount)
        importedViewModel.onAddressChanged(SAPLING_ONLY_UA)

        assertEquals("send_sms_same_wallet_error", importedViewModel.uiState.addressError?.message)
        assertFalse(importedViewModel.uiState.isSaveEnabled)
    }

    @Test
    fun onAccountSelected_delayedAAfterSwitchToB_doesNotOverwriteBsOwnAddresses() = runTest(dispatcher) {
        val accountB = createAccount(id = "account-b", name = "Wallet B")
        val shieldedB = createZecWallet(accountB, TokenType.AddressSpecType.Shielded)
        val unifiedB = createZecWallet(accountB, TokenType.AddressSpecType.Unified)
        coEvery { getZecWalletsUseCase.getZecWallets() } returns
            listOf(shieldedWallet, unifiedWallet, shieldedB, unifiedB)

        val addressesA = Addresses(
            unified = "u1a",
            sapling = "zs1ownaccounta",
            orchard = "u1orcharda",
            transparent = "t1a",
            diversifierIndex = 0,
        )
        val addressesB = Addresses(
            unified = "u1b",
            sapling = "zs1ownaccountb",
            orchard = "u1orchardb",
            transparent = "t1b",
            diversifierIndex = 0,
        )
        val startedA = CompletableDeferred<Unit>()
        val finishA = CompletableDeferred<Addresses>()
        coEvery { zcashAddressDeriver.addresses(any()) } coAnswers {
            startedA.complete(Unit)
            finishA.await()
        }
        stubSavedSettings(enabled = true, address = "")
        val viewModel = createViewModel()
        withTimeout(TIMEOUT_MS) { startedA.await() }

        coEvery { zcashAddressDeriver.addresses(any()) } returns addressesB
        viewModel.onAccountSelected(accountB)
        finishA.complete(addressesA)
        advanceUntilIdle()

        viewModel.onAddressChanged("zs1ownaccounta")
        assertNull(viewModel.uiState.addressError)

        viewModel.onAddressChanged("zs1ownaccountb")
        assertEquals("send_sms_same_wallet_error", viewModel.uiState.addressError?.message)
    }

    @Test
    fun deriveOwnAddresses_pendingOrFailed_disablesSaveTestAndReEnable() = runTest(dispatcher) {
        val neverFinishes = CompletableDeferred<Addresses>()
        coEvery { zcashAddressDeriver.addresses(any()) } coAnswers { neverFinishes.await() }
        stubSavedSettings(enabled = false, address = UNIFIED_ADDRESS)

        val pendingViewModel = createViewModel()
        pendingViewModel.onEnabledChange(true)

        assertFalse(pendingViewModel.uiState.isSaveEnabled)
        assertEquals(OperationAvailability.Unavailable, pendingViewModel.uiState.testAvailability)
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationEnabled(LEVEL, true) }
        neverFinishes.cancel()

        coEvery { zcashAddressDeriver.addresses(any()) } throws IllegalStateException("derive failed")
        val failedViewModel = createViewModel()
        failedViewModel.onEnabledChange(true)

        assertFalse(failedViewModel.uiState.isSaveEnabled)
        assertEquals(OperationAvailability.Unavailable, failedViewModel.uiState.testAvailability)
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationEnabled(LEVEL, true) }
    }

    @Test
    fun onAccountSelected_sameAccountAfterFailedDerivation_retriesAndRecovers() = runTest(dispatcher) {
        coEvery { zcashAddressDeriver.addresses(any()) } throws IllegalStateException("transient error")
        stubSavedSettings(enabled = true, address = UNIFIED_ADDRESS)
        val viewModel = createViewModel()
        assertFalse(viewModel.uiState.isSaveEnabled)

        coEvery { zcashAddressDeriver.addresses(any()) } returns OWN_ADDRESSES
        viewModel.onAccountSelected(account)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.isSaveEnabled)
        assertEquals(OperationAvailability.Available, viewModel.uiState.testAvailability)
    }

    @Test
    fun onEnabledChange_unsavedEditToggledOffAndOn_doesNotPersistEnabledTrue() {
        stubSavedSettings(enabled = true, address = UNIFIED_ADDRESS)
        val viewModel = createViewModel()
        viewModel.onAddressChanged("u1modifiedrecipient")

        viewModel.onEnabledChange(false)
        viewModel.onEnabledChange(true)

        assertTrue(viewModel.uiState.isEnabled)
        assertTrue(viewModel.uiState.isSaveEnabled)
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationEnabled(LEVEL, true) }
    }

    @Test
    fun onTestSmsClick_validationFailedVsTechnicalFailed_mapsDistinctTestResults() {
        stubSavedSettings(enabled = true, address = UNIFIED_ADDRESS)
        coEvery { sendZecOnDuressUseCase.sendTestTransaction(any(), any(), any()) } returns
            SendZecResult.ValidationFailed("Pool closed")
        val viewModel = createViewModel()

        viewModel.onTestSmsClick()
        assertEquals(TestResult.ValidationFailed("Pool closed"), viewModel.uiState.testResult)

        coEvery { sendZecOnDuressUseCase.sendTestTransaction(any(), any(), any()) } returns
            SendZecResult.TransactionFailed("rpc timeout")
        viewModel.onTestSmsClick()
        assertEquals(TestResult.Failed("rpc timeout"), viewModel.uiState.testResult)
    }

    @Test
    fun onEnabledChange_onWhilePending_autoEnablesPersistedConfigWhenLoaded() = runTest(dispatcher) {
        val finish = CompletableDeferred<Addresses>()
        coEvery { zcashAddressDeriver.addresses(any()) } coAnswers { finish.await() }
        stubSavedSettings(enabled = false, address = UNIFIED_ADDRESS)
        val viewModel = createViewModel()

        viewModel.onEnabledChange(true)
        assertFalse(viewModel.uiState.isSaveEnabled)
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationEnabled(LEVEL, true) }

        finish.complete(OWN_ADDRESSES)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.isSaveEnabled)
        verify(exactly = 1) { smsNotificationSettings.setSmsNotificationEnabled(LEVEL, true) }
    }

    @Test
    fun onEnabledChange_onWhilePendingThenAddressEdited_doesNotAutoEnable() = runTest(dispatcher) {
        val finish = CompletableDeferred<Addresses>()
        coEvery { zcashAddressDeriver.addresses(any()) } coAnswers { finish.await() }
        stubSavedSettings(enabled = false, address = UNIFIED_ADDRESS)
        val viewModel = createViewModel()

        viewModel.onEnabledChange(true)
        viewModel.onAddressChanged("u1edited")
        finish.complete(OWN_ADDRESSES)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.isSaveEnabled)
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationEnabled(LEVEL, true) }
    }

    @Test
    fun adaptersReadyObservable_lateOrReplacedAdapterAndFeeChange_refreshesEligibilityAndRequiredCoins() {
        stubSavedSettings(enabled = true, address = ADDRESS)
        val viewModel = createViewModel()
        assertTrue(viewModel.uiState.showSaplingPoolWarning)
        assertTrue(viewModel.uiState.isSaveEnabled)

        val zeroFeeFlow = MutableStateFlow(BigDecimal("0.0001"))
        val zeroAdapter = mockk<ISendZcashAdapter>(relaxed = true) {
            every { balanceState } returns AdapterState.Synced
            every { balanceData } returns BalanceData(available = BigDecimal.ZERO)
            every { balanceStateUpdatedFlow } returns MutableSharedFlow(extraBufferCapacity = 1)
            every { balanceUpdatedFlow } returns MutableSharedFlow(extraBufferCapacity = 1)
            every { fee } returns zeroFeeFlow
        }
        every { adapterManager.getAdapterForWallet<ISendZcashAdapter>(shieldedWallet) } returns zeroAdapter
        adaptersReady.onNext(emptyMap())

        assertEquals("send_zcash_sapling_pool_closed", viewModel.uiState.addressError?.message)
        assertFalse(viewModel.uiState.isSaveEnabled)

        val fundedFeeFlow = MutableStateFlow(BigDecimal("0.0002"))
        val fundedAdapter = mockk<ISendZcashAdapter>(relaxed = true) {
            every { balanceState } returns AdapterState.Synced
            every { balanceData } returns BalanceData(available = BigDecimal("0.5"))
            every { balanceStateUpdatedFlow } returns MutableSharedFlow(extraBufferCapacity = 1)
            every { balanceUpdatedFlow } returns MutableSharedFlow(extraBufferCapacity = 1)
            every { fee } returns fundedFeeFlow
        }
        every { adapterManager.getAdapterForWallet<ISendZcashAdapter>(shieldedWallet) } returns fundedAdapter
        adaptersReady.onNext(emptyMap())

        assertNull(viewModel.uiState.addressError)
        assertTrue(viewModel.uiState.isSaveEnabled)
        assertEquals(
            ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC.add(BigDecimal("0.0002")),
            viewModel.uiState.requiredCoins,
        )

        fundedFeeFlow.value = BigDecimal("0.0005")
        assertEquals(
            ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC.add(BigDecimal("0.0005")),
            viewModel.uiState.requiredCoins,
        )
    }

    @Test
    fun onEnabledChange_onWhilePendingThenDerivationFails_revertsIsEnabledToFalse() = runTest(dispatcher) {
        val finish = CompletableDeferred<Addresses>()
        coEvery { zcashAddressDeriver.addresses(any()) } coAnswers { finish.await() }
        stubSavedSettings(enabled = false, address = UNIFIED_ADDRESS)
        val viewModel = createViewModel()

        viewModel.onEnabledChange(true)
        assertTrue(viewModel.uiState.isEnabled)

        finish.completeExceptionally(IllegalStateException("derive failed"))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.isEnabled)
        assertFalse(viewModel.uiState.isSaveEnabled)
        assertEquals(OperationAvailability.Unavailable, viewModel.uiState.testAvailability)
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationEnabled(LEVEL, true) }
    }

    @Test
    fun onEnabledChange_onWhenDerivationAlreadyFailed_revertsIsEnabledToFalse() = runTest(dispatcher) {
        coEvery { zcashAddressDeriver.addresses(any()) } throws IllegalStateException("derive failed")
        stubSavedSettings(enabled = false, address = UNIFIED_ADDRESS)
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onEnabledChange(true)

        assertFalse(viewModel.uiState.isEnabled)
        assertFalse(viewModel.uiState.isSaveEnabled)
        assertEquals(OperationAvailability.Unavailable, viewModel.uiState.testAvailability)
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationEnabled(LEVEL, true) }
    }

    @Test
    fun saplingRecipient_exactAmountWithoutFeeVsAmountPlusFee_checksFeeInclusiveBalance() {
        val adapter = stubActiveShieldedAdapter(
            available = ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC,
            synced = true,
        )
        stubSavedSettings(enabled = true, address = ADDRESS)
        val viewModel = createViewModel()

        assertEquals("send_zcash_sapling_pool_closed", viewModel.uiState.addressError?.message)
        assertFalse(viewModel.uiState.isSaveEnabled)

        val feeInclusive = ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC.add(adapter.fee.value)
        every { adapter.balanceData } returns BalanceData(available = feeInclusive)
        (adapter.balanceUpdatedFlow as MutableSharedFlow<Unit>).tryEmit(Unit)

        assertNull(viewModel.uiState.addressError)
        assertTrue(viewModel.uiState.isSaveEnabled)
    }

    @Test
    fun adaptersReadyObservable_nonReplayingStreamAndImmediateFeeUpdate_refreshesEligibility() {
        val feeFlow = MutableStateFlow(BigDecimal("0.0001"))
        val adapter = mockk<ISendZcashAdapter>(relaxed = true) {
            every { balanceState } returns AdapterState.Synced
            every { balanceData } returns BalanceData(
                available = ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC.add(BigDecimal("0.0001")),
            )
            every { balanceStateUpdatedFlow } returns MutableSharedFlow(extraBufferCapacity = 1)
            every { balanceUpdatedFlow } returns MutableSharedFlow(extraBufferCapacity = 1)
            every { fee } returns feeFlow
        }
        stubSavedSettings(enabled = true, address = ADDRESS)
        val viewModel = createViewModel()
        assertTrue(adaptersReady.hasSubscribers())

        every { adapterManager.getAdapterForWallet<ISendZcashAdapter>(shieldedWallet) } returns adapter
        adaptersReady.onNext(emptyMap())
        assertNull(viewModel.uiState.addressError)
        assertTrue(viewModel.uiState.isSaveEnabled)

        feeFlow.value = BigDecimal("0.0005")
        assertEquals("send_zcash_sapling_pool_closed", viewModel.uiState.addressError?.message)
        assertFalse(viewModel.uiState.isSaveEnabled)
    }

    private fun stubActiveShieldedAdapter(available: BigDecimal, synced: Boolean): ISendZcashAdapter {
        val stateFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val balanceFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val adapter = mockk<ISendZcashAdapter>(relaxed = true) {
            every { balanceState } returns if (synced) AdapterState.Synced else AdapterState.Syncing()
            every { balanceData } returns BalanceData(available = available)
            every { balanceStateUpdatedFlow } returns stateFlow
            every { balanceUpdatedFlow } returns balanceFlow
            every { fee } returns MutableStateFlow(BigDecimal("0.0001"))
        }
        every { adapterManager.getAdapterForWallet<ISendZcashAdapter>(shieldedWallet) } returns adapter
        return adapter
    }

    private fun stubSavedSettings(
        enabled: Boolean,
        address: String = ADDRESS,
    ) {
        every { smsNotificationSettings.getSmsNotificationEnabled(LEVEL) } returns enabled
        every { smsNotificationSettings.getSmsNotificationAccountId(LEVEL) } returns ACCOUNT_ID
        every { smsNotificationSettings.getSmsNotificationAddress(LEVEL) } returns address
        every { smsNotificationSettings.getSmsNotificationMemo(LEVEL) } returns "memo"
    }

    private fun createViewModel() = SendSmsNotificationViewModel(
        smsNotificationSettings = smsNotificationSettings,
        getZecWalletsUseCase = getZecWalletsUseCase,
        adapterManager = adapterManager,
        userManager = userManager,
        sendZecOnDuressUseCase = sendZecOnDuressUseCase,
        offlineOperationGate = offlineOperationGate,
        zcashAddressDeriver = zcashAddressDeriver,
        dispatcherProvider = dispatcherProvider,
    )

    private fun createAccount(
        id: String,
        name: String,
        type: AccountType = AccountType.Mnemonic(
            words = List(12) { "word$it" },
            passphrase = "",
            scheme = MnemonicScheme.Standard,
        ),
    ) = Account(
        id = id,
        name = name,
        type = type,
        origin = AccountOrigin.Created,
        level = LEVEL,
        isBackedUp = true,
        isFileBackedUp = true,
    )

    private fun createZecWallet(
        account: Account,
        specType: TokenType.AddressSpecType,
    ): Wallet {
        val coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC")
        val blockchain = Blockchain(type = BlockchainType.Zcash, name = "Zcash", eip3091url = null)
        val token = Token(
            coin = coin,
            blockchain = blockchain,
            type = TokenType.AddressSpecTyped(specType),
            decimals = 8,
        )
        return mockk(relaxed = true) {
            every { this@mockk.token } returns token
            every { this@mockk.coin } returns coin
            every { this@mockk.account } returns account
        }
    }

    private companion object {
        const val LEVEL = 0
        const val ACCOUNT_ID = "account-1"
        const val ADDRESS = "zs1recipient"
        const val UNIFIED_ADDRESS = "u1recipient"
        const val SAPLING_ONLY_UA = "u1saplingonly"
        const val TEX_ADDRESS = "tex1recipient"
        const val PQ_ADDRESS = "u1pqonly"
        const val TIMEOUT_MS = 5_000L
        const val ZCASH_SDK_EXTENSIONS = "cash.p.zcash.ZcashSdkKt"
        val OWN_ADDRESSES = Addresses(
            unified = "u1own",
            sapling = "zs1own",
            orchard = "u1ownorchard",
            transparent = "t1own",
            diversifierIndex = 0,
        )
    }
}
