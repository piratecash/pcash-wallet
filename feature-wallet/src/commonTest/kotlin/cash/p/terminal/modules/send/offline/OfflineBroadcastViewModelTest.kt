package cash.p.terminal.modules.send.offline

import androidx.lifecycle.ViewModelStore
import cash.p.terminal.modules.send.register
import cash.p.beam.BeamNetwork
import cash.p.beam.BeamRelayOutcome
import cash.p.beam.BeamRelayResult
import cash.p.terminal.core.BroadcastRawTransactionResult
import cash.p.terminal.core.BroadcastRawTransactionStatus
import cash.p.terminal.core.EvmError
import cash.p.terminal.core.OfflineBroadcastMetadata
import cash.p.terminal.core.OfflineTransactionAdapter
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.adapters.zcash.toBroadcastResult
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.entities.DecodedOfflineTransaction
import cash.p.terminal.entities.OfflineBeamMetadata
import cash.p.terminal.entities.OfflineStellarRetryMetadata
import cash.p.terminal.entities.OfflineSolanaRetryMetadata
import cash.p.terminal.entities.OfflineTonRetryMetadata
import cash.p.terminal.entities.OfflineTokenMetadata
import cash.p.terminal.entities.OfflineTronRetryMetadata
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.useCases.WalletUseCase
import cash.p.zcash.BroadcastResult
import cash.p.zcash.ZcashException
import cash.p.zcash.ZcashSdk
import cash.p.zcash.transactionId
import io.horizontalsystems.core.DispatcherProvider
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.offline_broadcast_error_already_sent
import cash.p.terminal.resources.offline_broadcast_error_low_fee
import cash.p.terminal.resources.offline_broadcast_error_nonce_used
import cash.p.terminal.resources.offline_broadcast_error_rejected
import cash.p.terminal.resources.offline_broadcast_error_send_failed
import cash.p.terminal.resources.offline_broadcast_error_timeout
import cash.p.terminal.resources.zcash_sapling_paused_raw
import cash.p.terminal.resources.offline_broadcast_error_seqno_consumed
import cash.p.terminal.resources.offline_broadcast_error_outcome_unknown
import org.jetbrains.compose.resources.StringResource
import io.horizontalsystems.core.Translator as CommonTranslator
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertNotNull
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException
import cash.p.terminal.wallet.MnemonicScheme

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineBroadcastViewModelTest {

    private interface TestOfflineTransactionAdapter : IAdapter, OfflineTransactionAdapter<Any>

    private val dispatcher = UnconfinedTestDispatcher()

    private val payloadEncoder = mockk<OfflineTransactionPayloadEncoder>(relaxed = true)
    private val repository = mockk<OfflineSignedTransactionRepository>(relaxed = true)
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val walletUseCase = mockk<WalletUseCase>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    private val tokenResolver = mockk<OfflineBroadcastTokenResolver>(relaxed = true)
    private val dispatcherProvider = mockk<DispatcherProvider>(relaxed = true)
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true)
    private val beamRelay = mockk<BeamOfflineTransactionRelay>()

    private val bitcoin = Blockchain(BlockchainType.Bitcoin, "Bitcoin", null)
    private val bitcoinToken = token(bitcoin)
    private val account = mnemonicAccount()
    private val bitcoinWallet = wallet(bitcoinToken, account)
    private val binanceSmartChain = Blockchain(BlockchainType.BinanceSmartChain, "BNB Smart Chain", null)
    private val bnbToken = token(
        blockchain = binanceSmartChain,
        coin = Coin(uid = "binance-coin", name = "BNB", code = "BNB"),
        tokenType = TokenType.Native,
        decimals = 18,
    )
    private val bnbWallet = wallet(bnbToken, account)
    private val solana = Blockchain(BlockchainType.Solana, "Solana", null)
    private val solanaToken = token(
        blockchain = solana,
        coin = Coin(uid = "solana", name = "Solana", code = "SOL"),
        decimals = 9,
    )
    private val solanaWallet = wallet(solanaToken, account)
    private val ton = Blockchain(BlockchainType.Ton, "TON", null)
    private val tonToken = token(
        blockchain = ton,
        coin = Coin(uid = "toncoin", name = "Toncoin", code = "TON"),
        decimals = 9,
    )
    private val tonWallet = wallet(tonToken, account)
    private val tron = Blockchain(BlockchainType.Tron, "TRON", null)
    private val tronToken = token(
        blockchain = tron,
        coin = Coin(uid = "tron", name = "TRON", code = "TRX"),
        decimals = 6,
    )
    private val tronWallet = wallet(tronToken, account)
    private val stellar = Blockchain(BlockchainType.Stellar, "Stellar", null)
    private val stellarToken = token(
        blockchain = stellar,
        coin = Coin(uid = "stellar", name = "Stellar", code = "XLM"),
        decimals = 7,
    )
    private val stellarWallet = wallet(stellarToken, account)
    private val monero = Blockchain(BlockchainType.Monero, "Monero", null)
    private val moneroToken = token(
        blockchain = monero,
        coin = Coin(uid = "monero", name = "Monero", code = "XMR"),
        decimals = 12,
    )
    private val moneroWallet = wallet(moneroToken, account)
    private val zcash = Blockchain(BlockchainType.Zcash, "Zcash", null)
    private val zcashToken = token(
        blockchain = zcash,
        coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
        tokenType = TokenType.AddressSpecTyped(TokenType.AddressSpecType.Shielded),
        decimals = 8,
    )
    private val zcashWallet = wallet(zcashToken, account)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkObject(CommonTranslator)
        every { CommonTranslator.getString(any(), *anyVararg()) } answers { firstArg<StringResource>().key }
        every { dispatcherProvider.io } returns dispatcher
        every { dispatcherProvider.default } returns dispatcher
        every { dispatcherProvider.main } returns dispatcher
        setActiveWallets(emptyList())
        every { accountManager.activeAccount } returns account
        every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(bitcoinToken)
        every { marketKit.blockchain(BlockchainType.Beam.uid) } returns null
        every { payloadEncoder.decodeResult(any()) } answers {
            payloadEncoder.decode(firstArg())?.let { OfflineTransactionPayloadEncoder.DecodeResult.Decoded(it) }
                ?: OfflineTransactionPayloadEncoder.DecodeResult.NotEnvelope
        }
        mockkStatic("cash.p.zcash.ZcashSdkKt")
        coEvery { ZcashSdk.transactionId(any()) } returns ZCASH_TX_HASH
        // The real limit loads the native library, which the Android host does not have.
        mockkObject(ZcashSdk)
        every { ZcashSdk.MAX_RELAY_TX_SIZE } returns 320_000
    }

    private fun setActiveWallets(wallets: List<Wallet>) {
        every { walletUseCase.getWalletForBlockchain(any()) } answers {
            val type = firstArg<BlockchainType>()
            wallets.firstOrNull { it.token.blockchainType == type }
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun prefillAndAdvance_pcashPayloadWithExistingWallet_showsReadyToSend() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()

        val confirm = viewModel.uiState.confirm
        assertEquals(OfflineBroadcastStep.Confirm, viewModel.uiState.step)
        assertTrue(confirm?.action is OfflineBroadcastConfirmAction.Send)
        assertNull(confirm?.enableNetworkName)
        coVerify { repository.saveImported(bitcoinWallet, any(), any()) }
    }

    @Test
    fun prefillAndAdvance_pcashPayloadForAnotherChain_savesThatChainsWallet() =
        runTest(dispatcher) {
            setActiveWallets(listOf(bitcoinWallet, bnbWallet))
            every { payloadEncoder.decode(any()) } returns decoded(blockchainUid = "binance-smart-chain")
            every { marketKit.blockchain("binance-smart-chain") } returns binanceSmartChain

            val viewModel = createViewModel()
            viewModel.prefillAndAdvance("pcash:tx:v1:payload")
            advanceUntilIdle()

            coVerify { repository.saveImported(bnbWallet, any(), any()) }
            coVerify(exactly = 0) { repository.saveImported(bitcoinWallet, any(), any()) }
        }

    @Test
    fun prefillAndAdvance_pcashPayloadMissingWallet_offersEnableNetwork() = runTest(dispatcher) {
        setActiveWallets(emptyList())
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        every { tokenResolver.resolveTokenToEnable(any(), any()) } returns bitcoinToken

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()

        val confirm = viewModel.uiState.confirm
        assertEquals(OfflineBroadcastStep.Confirm, viewModel.uiState.step)
        assertEquals("Bitcoin", confirm?.enableNetworkName)
        assertTrue(confirm?.action is OfflineBroadcastConfirmAction.EnableNetwork)
        // Nothing is persisted until the wallet actually exists.
        coVerify(exactly = 0) { repository.saveImported(any(), any(), any()) }
    }

    @Test
    fun onEnableNetwork_walletAndAdapterReady_armsSendAndPersists() = runTest(dispatcher) {
        setActiveWallets(emptyList())
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        every { tokenResolver.resolveTokenToEnable(any(), any()) } returns bitcoinToken
        coEvery { walletUseCase.createWallets(any()) } answers {
            setActiveWallets(listOf(bitcoinWallet))
            true
        }
        coEvery {
            adapterManager.awaitAdapterForWallet<IAdapter>(any(), any())
        } returns mockk<TestOfflineTransactionAdapter>()

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        val confirm = viewModel.uiState.confirm
        assertTrue(confirm?.action is OfflineBroadcastConfirmAction.Send)
        assertNull(viewModel.uiState.errorMessage)
        coVerify { walletUseCase.createWallets(setOf(bitcoinToken)) }
        coVerify { repository.saveImported(bitcoinWallet, any(), any()) }
    }

    @Test
    fun onEnableNetwork_createWalletsFails_keepsEnableActionAndShowsError() = runTest(dispatcher) {
        setActiveWallets(emptyList())
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        every { tokenResolver.resolveTokenToEnable(any(), any()) } returns bitcoinToken
        coEvery { walletUseCase.createWallets(any()) } returns false

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        val confirm = viewModel.uiState.confirm
        assertTrue(confirm?.action is OfflineBroadcastConfirmAction.EnableNetwork)
        assertNotNull(viewModel.uiState.errorMessage)
        coVerify(exactly = 0) { repository.saveImported(any(), any(), any()) }
        // Non-hardware wallets persist synchronously, so a failed enable must fail fast and never block
        // on the bounded wait that only makes sense for asynchronous hardware enables.
        coVerify(exactly = 0) { walletUseCase.awaitWallets(any()) }
    }

    @Test
    fun onEnableNetwork_adapterNeverReady_keepsEnableActionAndShowsError() = runTest(dispatcher) {
        setActiveWallets(emptyList())
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        every { tokenResolver.resolveTokenToEnable(any(), any()) } returns bitcoinToken
        coEvery { walletUseCase.createWallets(any()) } answers {
            setActiveWallets(listOf(bitcoinWallet))
            true
        }
        coEvery {
            adapterManager.awaitAdapterForWallet<IAdapter>(any(), any())
        } returns null

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.confirm?.action is OfflineBroadcastConfirmAction.EnableNetwork)
        assertNotNull(viewModel.uiState.errorMessage)
    }

    @Test
    fun onEnableNetwork_hardwareWalletNeverAppears_keepsEnableActionAndShowsError() = runTest(dispatcher) {
        every { accountManager.activeAccount } returns hardwareAccount()
        setActiveWallets(emptyList())
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        every { tokenResolver.resolveTokenToEnable(any(), any()) } returns bitcoinToken
        // Hardware creation reports success but the wallet never propagates, so the bounded wait must
        // time out instead of stranding the UI in "Preparing".
        coEvery { walletUseCase.createWallets(any()) } returns true
        coEvery { walletUseCase.awaitWallets(any()) } coAnswers { awaitCancellation() }

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.confirm?.action is OfflineBroadcastConfirmAction.EnableNetwork)
        assertNotNull(viewModel.uiState.errorMessage)
        // The hardware path must actually wait for the asynchronous wallet before giving up.
        coVerify { walletUseCase.awaitWallets(any()) }
    }

    @Test
    fun prefillAndAdvance_unsupportedAccountType_dismissesWithError() = runTest(dispatcher) {
        setActiveWallets(emptyList())
        every { accountManager.activeAccount } returns mnemonicAccount()
        every { payloadEncoder.decode(any()) } returns decoded(blockchainUid = "ethereum")
        every { marketKit.blockchain("ethereum") } returns Blockchain(BlockchainType.Ethereum, "Ethereum", null)
        every { tokenResolver.resolveTokenToEnable(any(), any()) } returns null

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.dismissError)
        coVerify(exactly = 0) { walletUseCase.createWallets(any()) }
    }

    @Test
    fun prefillAndAdvance_watchOnlyAccount_rejectsWithoutEnabling() = runTest(dispatcher) {
        every { accountManager.activeAccount } returns watchAccount()
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        every {
            tokenResolver.resolveTokenToEnable(BlockchainType.Bitcoin, match { it.isWatchAccount })
        } returns null

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.dismissError)
        coVerify(exactly = 0) { walletUseCase.createWallets(any()) }
    }

    @Test
    fun onBroadcast_watchOnlyAccount_neverBroadcasts() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        val adapter = mockk<TestOfflineTransactionAdapter>(relaxed = true)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()

        // Account turns watch-only before the user taps send.
        every { accountManager.activeAccount } returns watchAccount()
        every {
            tokenResolver.resolveTokenToEnable(BlockchainType.Bitcoin, match { it.isWatchAccount })
        } returns null
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.dismissError)
        coVerify(exactly = 0) { adapter.broadcastRawTransaction(any(), any()) }
    }

    @Test
    fun onBroadcast_adapterReady_submitsAndShowsSuccess() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } returns
                BroadcastRawTransactionResult("hash", BroadcastRawTransactionStatus.Submitted)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertEquals(OfflineBroadcastStep.Result, viewModel.uiState.step)
        assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Success)
        coVerify { adapter.broadcastRawTransaction("deadbeefdeadbeefdead", null) }
    }

    @Test
    fun onBroadcast_solanaPcashPayload_passesRetryMetadata() = runTest(dispatcher) {
        val retryMetadata = OfflineSolanaRetryMetadata(
            blockHash = "block-hash",
            lastValidBlockHeight = 123L,
        )
        setActiveWallets(listOf(solanaWallet))
        every {
            payloadEncoder.decode(any())
        } returns decoded(
            blockchainUid = "solana",
            txHash = SOLANA_SIGNATURE,
            solanaRetryMetadata = retryMetadata,
        )
        every { marketKit.blockchain("solana") } returns solana
        val adapter = mockk<TestOfflineTransactionAdapter>()
        val broadcastMetadata = OfflineBroadcastMetadata.Solana(
            blockHash = "block-hash",
            lastValidBlockHeight = 123L,
        )
        coEvery {
            adapter.broadcastRawTransaction(any(), broadcastMetadata)
        } returns BroadcastRawTransactionResult(SOLANA_SIGNATURE, BroadcastRawTransactionStatus.Submitted)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertEquals(OfflineBroadcastStep.Result, viewModel.uiState.step)
        assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Success)
        coVerify { adapter.broadcastRawTransaction("deadbeefdeadbeefdead", broadcastMetadata) }
        coVerify { repository.markBroadcasted("account-id", SOLANA_SIGNATURE, SOLANA_SIGNATURE) }
    }

    @Test
    fun onBroadcast_tonPcashPayload_passesRetryMetadata() = runTest(dispatcher) {
        val retryMetadata = OfflineTonRetryMetadata(
            validUntil = 1_700_000_300L,
            senderAddress = "EQSender",
            seqno = 7,
        )
        setActiveWallets(listOf(tonWallet))
        every {
            payloadEncoder.decode(any())
        } returns decoded(
            blockchainUid = "the-open-network",
            txHash = TON_MESSAGE_HASH,
            tonRetryMetadata = retryMetadata,
        )
        every { marketKit.blockchain("the-open-network") } returns ton
        val adapter = mockk<TestOfflineTransactionAdapter>()
        val broadcastMetadata = OfflineBroadcastMetadata.Ton(
            validUntil = 1_700_000_300L,
            senderAddress = "EQSender",
            seqno = 7,
        )
        coEvery {
            adapter.broadcastRawTransaction(any(), broadcastMetadata)
        } returns BroadcastRawTransactionResult(TON_MESSAGE_HASH, BroadcastRawTransactionStatus.Submitted)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertEquals(OfflineBroadcastStep.Result, viewModel.uiState.step)
        assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Success)
        coVerify { adapter.broadcastRawTransaction("deadbeefdeadbeefdead", broadcastMetadata) }
        coVerify { repository.markBroadcasted("account-id", TON_MESSAGE_HASH, TON_MESSAGE_HASH) }
    }

    @Test
    fun onBroadcast_tronPcashPayload_passesRetryMetadata() = runTest(dispatcher) {
        val retryMetadata = OfflineTronRetryMetadata(expiration = 1_700_000_060_000L)
        setActiveWallets(listOf(tronWallet))
        every {
            payloadEncoder.decode(any())
        } returns decoded(
            blockchainUid = "tron",
            txHash = TRON_TX_HASH,
            tronRetryMetadata = retryMetadata,
        )
        every { marketKit.blockchain("tron") } returns tron
        val adapter = mockk<TestOfflineTransactionAdapter>()
        val broadcastMetadata = OfflineBroadcastMetadata.Tron(expiration = 1_700_000_060_000L)
        coEvery {
            adapter.broadcastRawTransaction(any(), broadcastMetadata)
        } returns BroadcastRawTransactionResult(TRON_TX_HASH, BroadcastRawTransactionStatus.Submitted)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertEquals(OfflineBroadcastStep.Result, viewModel.uiState.step)
        assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Success)
        coVerify { adapter.broadcastRawTransaction("deadbeefdeadbeefdead", broadcastMetadata) }
        coVerify { repository.markBroadcasted("account-id", TRON_TX_HASH, TRON_TX_HASH) }
    }

    @Test
    fun onBroadcast_stellarPcashPayload_passesRetryMetadata() = runTest(dispatcher) {
        val retryMetadata = OfflineStellarRetryMetadata(
            sourceAccountId = "GSource",
            sequenceNumber = 123_456_789L,
            validUntil = 1_700_000_180L,
        )
        setActiveWallets(listOf(stellarWallet))
        every {
            payloadEncoder.decode(any())
        } returns decoded(
            blockchainUid = "stellar",
            txHash = STELLAR_TX_HASH,
            stellarRetryMetadata = retryMetadata,
        )
        every { marketKit.blockchain("stellar") } returns stellar
        val adapter = mockk<TestOfflineTransactionAdapter>()
        val broadcastMetadata = OfflineBroadcastMetadata.Stellar(
            sourceAccountId = "GSource",
            sequenceNumber = 123_456_789L,
            validUntil = 1_700_000_180L,
        )
        coEvery {
            adapter.broadcastRawTransaction(any(), broadcastMetadata)
        } returns BroadcastRawTransactionResult(STELLAR_TX_HASH, BroadcastRawTransactionStatus.Submitted)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertEquals(OfflineBroadcastStep.Result, viewModel.uiState.step)
        assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Success)
        coVerify { adapter.broadcastRawTransaction("deadbeefdeadbeefdead", broadcastMetadata) }
        coVerify { repository.markBroadcasted("account-id", STELLAR_TX_HASH, STELLAR_TX_HASH) }
    }

    @Test
    fun onBroadcast_moneroPcashPayload_passesNullMetadata() = runTest(dispatcher) {
        setActiveWallets(listOf(moneroWallet))
        every {
            payloadEncoder.decode(any())
        } returns decoded(
            blockchainUid = "monero",
            txHash = MONERO_TX_HASH,
        )
        every { marketKit.blockchain("monero") } returns monero
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery {
            adapter.broadcastRawTransaction(any(), null)
        } returns BroadcastRawTransactionResult(MONERO_TX_HASH, BroadcastRawTransactionStatus.Submitted)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertEquals(OfflineBroadcastStep.Result, viewModel.uiState.step)
        assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Success)
        coVerify { adapter.broadcastRawTransaction("deadbeefdeadbeefdead", null) }
        coVerify { repository.markBroadcasted("account-id", MONERO_TX_HASH, MONERO_TX_HASH) }
    }

    @Test
    fun onBroadcast_zcashPcashPayload_passesTxHashMetadata() = runTest(dispatcher) {
        setActiveWallets(listOf(zcashWallet))
        every {
            payloadEncoder.decode(any())
        } returns decoded(
            blockchainUid = "zcash",
            txHash = ZCASH_TX_HASH,
        )
        every { marketKit.blockchain("zcash") } returns zcash
        val adapter = mockk<TestOfflineTransactionAdapter>()
        val broadcastMetadata = OfflineBroadcastMetadata.Zcash(txHash = ZCASH_TX_HASH)
        coEvery {
            adapter.broadcastRawTransaction(any(), broadcastMetadata)
        } returns BroadcastRawTransactionResult(ZCASH_TX_HASH, BroadcastRawTransactionStatus.Submitted)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertEquals(OfflineBroadcastStep.Result, viewModel.uiState.step)
        assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Success)
        coVerify { adapter.broadcastRawTransaction("deadbeefdeadbeefdead", broadcastMetadata) }
        coVerify { repository.markBroadcasted("account-id", ZCASH_TX_HASH, ZCASH_TX_HASH) }
    }

    @Test
    fun onBroadcast_zcashNodeReleasedTheInputs_dropsThePendingRow() = runTest(dispatcher) {
        broadcastZcashRejection(BroadcastResult(errorCode = -25, message = "refused", inputsReleased = true))

        coVerify(exactly = 1) { pendingRegistrar.deleteFailed("draft") }
    }

    @Test
    fun onBroadcast_zcashNodeKeptTheInputs_keepsThePendingRow() = runTest(dispatcher) {
        broadcastZcashRejection(BroadcastResult(errorCode = -25, message = "refused", inputsReleased = false))

        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
    }

    @Test
    fun onBroadcast_nodePausesSapling_showsAndRecordsTheReason() = runTest(dispatcher) {
        val message = CommonTranslator.getString(Res.string.zcash_sapling_paused_raw)

        val viewModel = broadcastZcashRejection(
            BroadcastResult(errorCode = -25, message = "sapling pool is frozen", saplingFrozen = true)
        )

        assertEquals(message, (viewModel.uiState.result as OfflineBroadcastResult.Error).message)
        coVerify { repository.markBroadcastFailed(any(), ZCASH_TX_HASH, message) }
    }

    private fun TestScope.broadcastZcashRejection(rejection: BroadcastResult): OfflineBroadcastViewModel {
        setActiveWallets(listOf(zcashWallet))
        every { payloadEncoder.decode(any()) } returns decoded(blockchainUid = "zcash", txHash = ZCASH_TX_HASH)
        every { marketKit.blockchain("zcash") } returns zcash
        coEvery { pendingRegistrar.register(any()) } returns "draft"
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), any()) } answers { rejection.toBroadcastResult(ZCASH_TX_HASH) }
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Error)
        return viewModel
    }

    @Test
    fun onBroadcast_zcashPlainRawHex_passesNullMetadataAndShowsError() = runTest(dispatcher) {
        setActiveWallets(listOf(zcashWallet))
        every { payloadEncoder.decode(any()) } returns null
        every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(zcashToken)
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery {
            adapter.broadcastRawTransaction(any(), null)
        } throws UnsupportedOperationException()
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        advanceUntilIdle()
        viewModel.onSelectBlockchain(zcash)
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertEquals(OfflineBroadcastStep.Result, viewModel.uiState.step)
        assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Error)
        coVerify { adapter.broadcastRawTransaction("deadbeefdeadbeefdead", null) }
        coVerify(exactly = 0) { repository.saveRawImported(any(), any(), any()) }
    }

    @Test
    fun onSelectBlockchain_zcashOpaqueOrMalformedRawHexWithoutWallet_rejectsBeforeConfirmOrEnableNetwork() =
        runTest(dispatcher) {
            setActiveWallets(emptyList())
            every { payloadEncoder.decode(any()) } returns null
            every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(zcashToken)
            every { tokenResolver.resolveTokenToEnable(BlockchainType.Zcash, account) } returns zcashToken
            coEvery { ZcashSdk.transactionId(any()) } throws ZcashException("uninterpreted bundle")

            val viewModel = createViewModel()
            viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
            advanceUntilIdle()
            viewModel.onPickNetwork()
            viewModel.onSelectBlockchain(zcash)
            advanceUntilIdle()

            assertNotNull(viewModel.uiState.dismissError)
            assertNull(viewModel.uiState.selectedBlockchain)
            assertFalse(viewModel.uiState.confirm?.action is OfflineBroadcastConfirmAction.EnableNetwork)
            assertFalse(viewModel.uiState.step == OfflineBroadcastStep.Confirm)
            coVerify(exactly = 0) { walletUseCase.createWallets(any()) }
            verify { repository wasNot Called }
        }

    @Test
    fun prefillAndAdvance_zcashEnvelopeAboveTheRelayLimit_rejectsItAsTooLarge() = runTest(dispatcher) {
        val envelope = decoded(blockchainUid = "zcash", txHash = ZCASH_TX_HASH)
        every { payloadEncoder.decode(any()) } returns envelope
        every { marketKit.blockchain("zcash") } returns zcash
        every { tokenResolver.resolveTokenToEnable(BlockchainType.Zcash, account) } returns zcashToken
        every { ZcashSdk.MAX_RELAY_TX_SIZE } returns envelope.rawHex.length / 2 - 1
        setActiveWallets(listOf(zcashWallet))
        val viewModel = createViewModel()

        viewModel.prefillAndAdvance("pcash:tx:v1:zcash:payload")
        advanceUntilIdle()

        assertEquals("zcash_error_raw_tx_too_large", viewModel.uiState.dismissError)
        assertNull(viewModel.uiState.confirm)
    }

    @Test
    fun prefillAndAdvance_zcashEnvelopeAtTheRelayLimit_isAccepted() = runTest(dispatcher) {
        val envelope = decoded(blockchainUid = "zcash", txHash = ZCASH_TX_HASH)
        every { payloadEncoder.decode(any()) } returns envelope
        every { marketKit.blockchain("zcash") } returns zcash
        every { tokenResolver.resolveTokenToEnable(BlockchainType.Zcash, account) } returns zcashToken
        every { ZcashSdk.MAX_RELAY_TX_SIZE } returns envelope.rawHex.length / 2
        setActiveWallets(listOf(zcashWallet))
        val viewModel = createViewModel()

        viewModel.prefillAndAdvance("pcash:tx:v1:zcash:payload")
        advanceUntilIdle()

        assertNull(viewModel.uiState.dismissError)
    }

    @Test
    fun prefillAndAdvance_zcashEnvelopeOpaqueOrMalformed_rejectsBeforeConfirmEnableOrSave() = runTest(dispatcher) {
        val envelope = decoded(blockchainUid = "zcash", txHash = ZCASH_TX_HASH)
        every { payloadEncoder.decode(any()) } returns envelope
        every { marketKit.blockchain("zcash") } returns zcash
        every { tokenResolver.resolveTokenToEnable(BlockchainType.Zcash, account) } returns zcashToken
        coEvery { ZcashSdk.transactionId(any()) } throws ZcashException("malformed zcash tx")

        for (wallets in listOf(listOf(zcashWallet), emptyList())) {
            setActiveWallets(wallets)
            val viewModel = createViewModel()
            viewModel.prefillAndAdvance("pcash:tx:v1:zcash:payload")
            advanceUntilIdle()

            assertNotNull(viewModel.uiState.dismissError)
            assertNull(viewModel.uiState.confirm)
            assertFalse(viewModel.uiState.step == OfflineBroadcastStep.Confirm)
        }

        verify { repository wasNot Called }
        coVerify(exactly = 0) { walletUseCase.createWallets(any()) }
    }

    @Test
    fun onSelectBlockchain_zcashValidationSuspendedThenBitcoinSelected_ignoresLateZcashValidation() =
        runTest(dispatcher) {
            setActiveWallets(listOf(bitcoinWallet))
            every { payloadEncoder.decode(any()) } returns null
            every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(bitcoinToken, zcashToken)
            val validationGate = CompletableDeferred<String>()
            coEvery { ZcashSdk.transactionId(any()) } coAnswers {
                withContext(NonCancellable) { validationGate.await() }
            }

            val viewModel = createViewModel()
            viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
            advanceUntilIdle()
            viewModel.onPickNetwork()
            viewModel.onSelectBlockchain(zcash)
            viewModel.onSelectBlockchain(bitcoin)
            validationGate.completeExceptionally(ZcashException("opaque v7"))
            advanceUntilIdle()

            assertEquals(bitcoin, viewModel.uiState.selectedBlockchain)
            assertEquals(OfflineBroadcastStep.Confirm, viewModel.uiState.step)
            assertNull(viewModel.uiState.dismissError)
        }

    @Test
    fun onBack_duringZcashValidationWithActivation_ignoresLateZcashAndKeepsRestoredWallet() = runTest(dispatcher) {
        setActiveWallets(emptyList())
        every { payloadEncoder.decode(any()) } returns null
        every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(bitcoinToken, zcashToken)
        every { tokenResolver.resolveTokenToEnable(BlockchainType.Bitcoin, account) } returns bitcoinToken
        val validationGate = CompletableDeferred<String>()
        coEvery { ZcashSdk.transactionId(any()) } coAnswers {
            withContext(NonCancellable) { validationGate.await() }
        }
        val btcAdapter = mockk<TestOfflineTransactionAdapter>()
        coEvery {
            btcAdapter.broadcastRawTransaction(any(), null)
        } returns BroadcastRawTransactionResult("btc-hash", BroadcastRawTransactionStatus.Submitted)
        coEvery { walletUseCase.createWallets(setOf(bitcoinToken)) } answers {
            setActiveWallets(listOf(bitcoinWallet))
            true
        }
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(bitcoinWallet, any()) } returns btcAdapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        advanceUntilIdle()
        viewModel.onSelectBlockchain(bitcoin)
        assertTrue(viewModel.uiState.confirm?.action is OfflineBroadcastConfirmAction.EnableNetwork)

        viewModel.onPickNetwork()
        viewModel.onSelectBlockchain(zcash)
        assertTrue(viewModel.onBack())
        assertEquals(OfflineBroadcastStep.Confirm, viewModel.uiState.step)
        assertEquals(bitcoin, viewModel.uiState.selectedBlockchain)

        viewModel.onPrimaryAction()
        validationGate.complete(ZCASH_TX_HASH)
        advanceUntilIdle()

        assertEquals(bitcoin, viewModel.uiState.selectedBlockchain)
        assertTrue(viewModel.uiState.confirm?.action is OfflineBroadcastConfirmAction.Send)

        viewModel.onPrimaryAction()
        advanceUntilIdle()

        coVerify(exactly = 1) { btcAdapter.broadcastRawTransaction("deadbeefdeadbeefdead", null) }
    }

    @Test
    fun onPickNetwork_followedByOnBack_preservesInFlightBeamPreparation() = runTest(dispatcher) {
        every { payloadEncoder.decode(any()) } returns null
        every { marketKit.blockchain("beam") } returns beamBlockchain
        val beamGate = CompletableDeferred<BeamOfflineTransactionRelay.Prepared>()
        coEvery { beamRelay.prepare(any(), any(), any()) } coAnswers { beamGate.await() }
        val prepared = mockk<BeamOfflineTransactionRelay.Prepared>()

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        viewModel.onSelectBlockchain(beamBlockchain)
        assertFalse(viewModel.uiState.confirm?.validated == true)

        viewModel.onPickNetwork()
        assertTrue(viewModel.onBack())
        beamGate.complete(prepared)
        advanceUntilIdle()

        assertEquals(OfflineBroadcastStep.Confirm, viewModel.uiState.step)
        assertEquals(beamBlockchain, viewModel.uiState.selectedBlockchain)
        assertTrue(viewModel.uiState.confirm?.validated == true)
    }

    @Test
    fun onBack_fromPendingZcashRawHex_preservesExistingPreparedBeam() = runTest(dispatcher) {
        every { payloadEncoder.decode(any()) } returns null
        every { marketKit.blockchain("beam") } returns beamBlockchain
        every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(zcashToken)
        val prepared = mockk<BeamOfflineTransactionRelay.Prepared>()
        coEvery { beamRelay.prepare(any(), any(), any()) } returns prepared
        coEvery { beamRelay.relay(prepared) } returns
            BeamRelayResult(mockk { every { mainKernelId } returns BEAM_KERNEL_ID }, BeamRelayOutcome.Accepted)
        val validationGate = CompletableDeferred<String>()
        coEvery { ZcashSdk.transactionId(any()) } coAnswers {
            withContext(NonCancellable) { validationGate.await() }
        }

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        viewModel.onSelectBlockchain(beamBlockchain)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.confirm?.validated == true)

        viewModel.onPickNetwork()
        viewModel.onSelectBlockchain(zcash)
        assertTrue(viewModel.onBack())
        validationGate.complete(ZCASH_TX_HASH)
        advanceUntilIdle()

        assertEquals(beamBlockchain, viewModel.uiState.selectedBlockchain)
        assertTrue(viewModel.uiState.confirm?.validated == true)

        viewModel.onPrimaryAction()
        advanceUntilIdle()

        coVerify(exactly = 1) { beamRelay.prepare(any(), any(), any()) }
        coVerify(exactly = 1) { beamRelay.relay(prepared) }
    }

    @Test
    fun onSelectBlockchain_zcashValidationActiveWhenBeamPrepareFails_ignoresStaleBeamError() =
        runTest(dispatcher) {
            every { payloadEncoder.decode(any()) } returns null
            every { marketKit.blockchain("beam") } returns beamBlockchain
            every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(zcashToken)
            val beamGate = CompletableDeferred<BeamOfflineTransactionRelay.Prepared>()
            coEvery { beamRelay.prepare(any(), any(), any()) } coAnswers { beamGate.await() }
            val validationGate = CompletableDeferred<String>()
            coEvery { ZcashSdk.transactionId(any()) } coAnswers {
                withContext(NonCancellable) { validationGate.await() }
            }

            val viewModel = createViewModel()
            viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
            viewModel.onSelectBlockchain(beamBlockchain)
            viewModel.onPickNetwork()
            viewModel.onSelectBlockchain(zcash)

            beamGate.completeExceptionally(IllegalArgumentException("bad beam tx"))
            advanceUntilIdle()
            assertNull(viewModel.uiState.dismissError)

            validationGate.complete(ZCASH_TX_HASH)
            advanceUntilIdle()

            assertNull(viewModel.uiState.dismissError)
            assertEquals(OfflineBroadcastStep.Confirm, viewModel.uiState.step)
            assertEquals(zcash, viewModel.uiState.selectedBlockchain)
            assertTrue(viewModel.uiState.confirm?.validated == true)
        }

    @Test
    fun onBroadcast_tonPlainRawHex_passesNullMetadata() = runTest(dispatcher) {
        setActiveWallets(listOf(tonWallet))
        every { payloadEncoder.decode(any()) } returns null
        every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(tonToken)
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } returns
                BroadcastRawTransactionResult(TON_MESSAGE_HASH, BroadcastRawTransactionStatus.Submitted)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        advanceUntilIdle()
        viewModel.onSelectBlockchain(ton)
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        coVerify { adapter.broadcastRawTransaction("deadbeefdeadbeefdead", null) }
    }

    @Test
    fun prefillAndAdvance_tonWatchAccount_allowsRelay() = runTest(dispatcher) {
        val watchAccount = watchAccount()
        every { accountManager.activeAccount } returns watchAccount
        setActiveWallets(listOf(wallet(tonToken, watchAccount)))
        every { payloadEncoder.decode(any()) } returns decoded(
            blockchainUid = "the-open-network",
            txHash = TON_MESSAGE_HASH,
            tonRetryMetadata = OfflineTonRetryMetadata(
                validUntil = 1_700_000_300L,
                senderAddress = "EQSender",
                seqno = 7,
            ),
        )
        every { marketKit.blockchain("the-open-network") } returns ton
        every { tokenResolver.resolveTokenToEnable(BlockchainType.Ton, watchAccount) } returns tonToken

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()

        assertEquals(OfflineBroadcastStep.Confirm, viewModel.uiState.step)
        assertTrue(viewModel.uiState.confirm?.action is OfflineBroadcastConfirmAction.Send)
        assertNull(viewModel.uiState.dismissError)
    }

    @Test
    fun onBroadcast_adapterQueues_keepsRecordPendingAndShowsQueuedSuccess() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } returns
                BroadcastRawTransactionResult("hash", BroadcastRawTransactionStatus.Queued)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        val result = viewModel.uiState.result as? OfflineBroadcastResult.Success
        assertTrue(result?.queued == true)
        // A queued send did not reach the network, so the record must stay Pending ("awaiting send")
        // and only the attempt is recorded — never a false "Sent".
        coVerify { repository.markBroadcastAttempt("account-id", "hash") }
        coVerify(exactly = 0) { repository.markBroadcasted(any(), any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcastedByRawHex(any(), any()) }
    }

    @Test
    fun onBroadcast_plainRawHexSubmitted_persistsBroadcastedRawTransaction() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns null
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } returns
                BroadcastRawTransactionResult("derived-hash", BroadcastRawTransactionStatus.Submitted)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        advanceUntilIdle()
        viewModel.onSelectBlockchain(bitcoin)
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        coVerifyOrder {
            repository.saveRawImported(bitcoinWallet, "deadbeefdeadbeefdead", "derived-hash")
            repository.markBroadcastAttempt("account-id", "derived-hash")
            repository.markBroadcasted("account-id", "derived-hash", "derived-hash")
            repository.markBroadcastedByRawHex("deadbeefdeadbeefdead", "derived-hash")
        }
        coVerify { adapter.broadcastRawTransaction("deadbeefdeadbeefdead", null) }
    }

    @Test
    fun onBroadcast_plainRawHexQueued_persistsPendingRawTransaction() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns null
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } returns
                BroadcastRawTransactionResult("queued-hash", BroadcastRawTransactionStatus.Queued)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        advanceUntilIdle()
        viewModel.onSelectBlockchain(bitcoin)
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        coVerifyOrder {
            repository.saveRawImported(bitcoinWallet, "deadbeefdeadbeefdead", "queued-hash")
            repository.markBroadcastAttempt("account-id", "queued-hash")
        }
        coVerify(exactly = 0) { repository.markBroadcasted(any(), any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcastedByRawHex(any(), any()) }
    }

    @Test
    fun onBroadcast_importStillSaving_persistsImportBeforeMarkingBroadcast() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } returns
                BroadcastRawTransactionResult("hash", BroadcastRawTransactionStatus.Submitted)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter
        // Keep the import insert in flight while the user reaches broadcast.
        val importGate = CompletableDeferred<Unit>()
        coEvery { repository.saveImported(any(), any(), any()) } coAnswers { importGate.await() }

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        // Broadcast must block on the still-pending insert: no status write may target a not-yet-saved row.
        coVerify(exactly = 0) { repository.markBroadcastAttempt(any(), any()) }

        importGate.complete(Unit)
        advanceUntilIdle()

        coVerifyOrder {
            repository.saveImported(bitcoinWallet, any(), any())
            repository.markBroadcastAttempt("account-id", "hash")
            repository.markBroadcasted("account-id", "hash", "hash")
            repository.markBroadcastedByRawHex("deadbeefdeadbeefdead", "hash")
        }
    }

    @Test
    fun onBroadcast_adapterDerivesDifferentTxHash_reconcilesRecordToDerivedHash() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        val adapter = mockk<TestOfflineTransactionAdapter>()
        // The payload claimed "hash"; the kit derives the real txid from the raw bytes.
        coEvery { adapter.broadcastRawTransaction(any(), null) } returns
                BroadcastRawTransactionResult("derived-hash", BroadcastRawTransactionStatus.Submitted)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        coVerify { repository.markBroadcasted("account-id", "hash", "derived-hash") }
        coVerify { repository.markBroadcastedByRawHex("deadbeefdeadbeefdead", "derived-hash") }
    }

    @Test
    fun onBroadcast_adapterReturnsAlreadyKnown_showsAlreadyInNetworkWithoutMutatingRecord() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } returns
                BroadcastRawTransactionResult("hash", BroadcastRawTransactionStatus.AlreadyKnown)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        val result = viewModel.uiState.result as? OfflineBroadcastResult.Error
        assertNotNull(result)
        assertEquals(CommonTranslator.getString(Res.string.offline_broadcast_error_already_sent), result?.message)
        coVerify(exactly = 0) { repository.markBroadcastAttempt(any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcasted(any(), any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcastedByRawHex(any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcastFailed(any(), any(), any()) }
    }

    @Test
    fun onBroadcast_adapterReturnsSeqnoConsumed_showsSeqnoConsumedWithoutMutatingRecord() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } returns
                BroadcastRawTransactionResult("hash", BroadcastRawTransactionStatus.SeqnoConsumed)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        val result = viewModel.uiState.result as? OfflineBroadcastResult.Error
        assertNotNull(result)
        assertEquals(CommonTranslator.getString(Res.string.offline_broadcast_error_seqno_consumed), result?.message)
        coVerify(exactly = 0) { repository.markBroadcastAttempt(any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcasted(any(), any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcastedByRawHex(any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcastFailed(any(), any(), any()) }
    }

    @Test
    fun onBroadcast_adapterReturnsOutcomeUnknown_keepsRecordPendingAndShowsOutcomeUnknown() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } returns
                BroadcastRawTransactionResult("hash", BroadcastRawTransactionStatus.OutcomeUnknown)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        val result = viewModel.uiState.result as? OfflineBroadcastResult.Error
        assertNotNull(result)
        assertEquals(CommonTranslator.getString(Res.string.offline_broadcast_error_outcome_unknown), result?.message)
        coVerify { repository.markBroadcastAttempt("account-id", "hash") }
        coVerify(exactly = 0) { repository.markBroadcasted(any(), any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcastedByRawHex(any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcastFailed(any(), any(), any()) }
    }

    @Test
    fun onBroadcast_plainRawHexOutcomeUnknown_persistsPendingRawTransaction() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns null
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } returns
                BroadcastRawTransactionResult("unknown-hash", BroadcastRawTransactionStatus.OutcomeUnknown)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        advanceUntilIdle()
        viewModel.onSelectBlockchain(bitcoin)
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        val result = viewModel.uiState.result as? OfflineBroadcastResult.Error
        assertEquals(CommonTranslator.getString(Res.string.offline_broadcast_error_outcome_unknown), result?.message)
        coVerifyOrder {
            repository.saveRawImported(bitcoinWallet, "deadbeefdeadbeefdead", "unknown-hash")
            repository.markBroadcastAttempt("account-id", "unknown-hash")
        }
        coVerify(exactly = 0) { repository.markBroadcasted(any(), any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcastedByRawHex(any(), any()) }
    }

    @Test
    fun onBroadcast_plainRawHexAlreadyKnown_showsAlreadyInNetworkWithoutPersistingRecord() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns null
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } returns
                BroadcastRawTransactionResult("derived-hash", BroadcastRawTransactionStatus.AlreadyKnown)
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        advanceUntilIdle()
        viewModel.onSelectBlockchain(bitcoin)
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        val result = viewModel.uiState.result as? OfflineBroadcastResult.Error
        assertNotNull(result)
        assertEquals(CommonTranslator.getString(Res.string.offline_broadcast_error_already_sent), result?.message)
        coVerify(exactly = 0) { repository.saveRawImported(any(), any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcastAttempt(any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcasted(any(), any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcastedByRawHex(any(), any()) }
    }

    @Test
    fun onBroadcast_adapterThrows_stillRecordsBroadcastAttempt() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } throws Exception("boom")
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Error)
        coVerify { repository.markBroadcastAttempt("account-id", "hash") }
        coVerify { repository.markBroadcastFailed("account-id", "hash", any()) }
    }

    @Test
    fun onBroadcast_unknownErrorMessage_usesGenericSendError() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        val adapter = mockk<TestOfflineTransactionAdapter>()
        coEvery { adapter.broadcastRawTransaction(any(), null) } throws Exception("Error")
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns adapter

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        val result = viewModel.uiState.result as? OfflineBroadcastResult.Error
        assertNotNull(result)
        assertTrue(result?.message != "Error")
    }

    @Test
    fun offlineBroadcastErrorText_knownErrors_returnsLocalizedResources() {
        assertErrorTextRes(
            error = Exception(),
            expectedRes = Res.string.offline_broadcast_error_send_failed,
        )
        assertErrorTextRes(
            error = Exception("Error"),
            expectedRes = Res.string.offline_broadcast_error_send_failed,
        )
        assertErrorTextRes(
            error = UnknownHostException(),
            expectedRes = Res.string.Hud_Text_NoInternet,
        )
        assertErrorTextRes(
            error = TimeoutException(),
            expectedRes = Res.string.offline_broadcast_error_timeout,
        )
        assertErrorTextRes(
            error = EvmError.RpcError("already known"),
            expectedRes = Res.string.offline_broadcast_error_already_sent,
        )
        assertErrorTextRes(
            error = Exception("transaction was committed to the best chain"),
            expectedRes = Res.string.offline_broadcast_error_already_sent,
        )
        assertErrorTextRes(
            error = EvmError.RpcError("nonce too low"),
            expectedRes = Res.string.offline_broadcast_error_nonce_used,
        )
        assertErrorTextRes(
            error = EvmError.RpcError("transaction underpriced"),
            expectedRes = Res.string.offline_broadcast_error_low_fee,
        )
        assertErrorTextRes(
            error = EvmError.RpcError("invalid sender"),
            expectedRes = Res.string.offline_broadcast_error_rejected,
        )
    }

    @Test
    fun onBroadcast_adapterNeverReady_showsUnsupportedBlockchain() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns decoded()
        every { marketKit.blockchain("bitcoin") } returns bitcoin
        coEvery { adapterManager.awaitAdapterForWallet<IAdapter>(any(), any()) } returns null

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertEquals(OfflineBroadcastStep.Result, viewModel.uiState.step)
        assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Error)
    }

    @Test
    fun prefillAndAdvance_plainRawHex_isSelectableWithoutEnableAction() = runTest(dispatcher) {
        setActiveWallets(listOf(bitcoinWallet))
        every { payloadEncoder.decode(any()) } returns null
        every { tokenResolver.resolveTokenToEnable(any(), any()) } returns bitcoinToken

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        advanceUntilIdle()

        val confirm = viewModel.uiState.confirm
        assertTrue(confirm?.selectable == true)
        assertTrue(confirm?.action is OfflineBroadcastConfirmAction.Send)
        assertNull(confirm?.enableNetworkName)
        coVerify(exactly = 0) { walletUseCase.createWallets(any()) }
    }

    @Test
    fun prefillAndAdvance_plainRawHex_showsSupportedWalletBlockchains() = runTest(dispatcher) {
        val ethereum = Blockchain(BlockchainType.Ethereum, "Ethereum", null)
        val ethereumToken = token(ethereum)
        setActiveWallets(emptyList())
        every { payloadEncoder.decode(any()) } returns null
        every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(bitcoinToken, ethereumToken)

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        advanceUntilIdle()

        assertEquals(listOf(bitcoin, ethereum), viewModel.uiState.selectableBlockchains)
    }

    @Test
    fun prefillAndAdvance_plainRawHex_doesNotUseMarketWideBlockchains() = runTest(dispatcher) {
        setActiveWallets(emptyList())
        every { payloadEncoder.decode(any()) } returns null
        every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(bitcoinToken)

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        advanceUntilIdle()

        assertEquals(listOf(bitcoin), viewModel.uiState.selectableBlockchains)
        verify(exactly = 0) { marketKit.allBlockchains() }
    }

    @Test
    fun onSelectBlockchain_plainRawHexMissingBroadcastableWallet_offersEnableNetwork() = runTest(dispatcher) {
        setActiveWallets(emptyList())
        every { payloadEncoder.decode(any()) } returns null
        every { tokenResolver.resolveTokenToEnable(BlockchainType.Bitcoin, account) } returns bitcoinToken

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        advanceUntilIdle()
        viewModel.onSelectBlockchain(bitcoin)
        advanceUntilIdle()

        val confirm = viewModel.uiState.confirm
        assertEquals("Bitcoin", confirm?.blockchainName)
        assertEquals("Bitcoin", confirm?.enableNetworkName)
        assertTrue(confirm?.action is OfflineBroadcastConfirmAction.EnableNetwork)
    }

    @Test
    fun onPrimaryAction_plainRawHexUnsupportedBlockchain_showsUnsupportedError() = runTest(dispatcher) {
        val ethereum = Blockchain(BlockchainType.Ethereum, "Ethereum", null)
        val ethereumToken = token(ethereum)
        setActiveWallets(emptyList())
        every { payloadEncoder.decode(any()) } returns null
        every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(ethereumToken)
        every { tokenResolver.resolveTokenToEnable(BlockchainType.Ethereum, account) } returns null

        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        advanceUntilIdle()
        viewModel.onSelectBlockchain(ethereum)
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertEquals(OfflineBroadcastStep.Result, viewModel.uiState.step)
        val result = viewModel.uiState.result as? OfflineBroadcastResult.Error
        assertEquals("Ethereum", result?.networkName)
        assertNotNull(result?.message)
    }

    @Test
    fun prefill_malformedBeamEnvelope_rejectsWithoutWalletSideEffects() = runTest(dispatcher) {
        val encoder = OfflineTransactionPayloadEncoder()
        every { payloadEncoder.decodeResult(any()) } answers { encoder.decodeResult(firstArg()) }
        val viewModel = createViewModel()

        viewModel.prefillAndAdvance("pcash:tx:v1:beam:not-a-valid-envelope")

        assertNotNull(viewModel.uiState.dismissError)
        assertNull(viewModel.uiState.confirm)
        verify { listOf(walletUseCase, adapterManager, repository, beamRelay) wasNot Called }
    }

    @Test
    fun prefill_beamWithoutWallet_relaysForAbsentMnemonicWatchAndHardwareAccounts() = runTest(dispatcher) {
        val beam = Blockchain(BlockchainType.Beam, "BEAM", null)
        val envelope = beamEnvelope()
        val prepared = mockk<BeamOfflineTransactionRelay.Prepared>()
        every { marketKit.blockchain("beam") } returns beam
        every { payloadEncoder.decodeResult(any()) } returns
            OfflineTransactionPayloadEncoder.DecodeResult.Decoded(envelope)
        coEvery { beamRelay.prepare(envelope.rawHex, BeamNetwork.Mainnet, envelope) } returns prepared
        coEvery { beamRelay.relay(prepared) } returns BeamRelayResult(
            mockk { every { mainKernelId } returns envelope.txHash }, BeamRelayOutcome.Accepted,
        )

        for (active in listOf(null, account, watchAccount(), hardwareAccount())) {
            every { accountManager.activeAccount } returns active
            val viewModel = createViewModel()
            viewModel.prefillAndAdvance("pcash:tx:v1:beam:payload")
            advanceUntilIdle()
            assertTrue(viewModel.uiState.confirm?.canBroadcast == true)
            assertEquals(OfflineBroadcastConfirmAction.Send, viewModel.uiState.confirm?.action)
            viewModel.onPrimaryAction()
            advanceUntilIdle()
            assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Success)
        }

        verify { listOf(adapterManager, repository, tokenResolver) wasNot Called }
        coVerify(exactly = 0) { walletUseCase.createWallets(any()) }
    }

    @Test
    fun selectBeam_noAccount_inspectsExplicitMainnetBeforeArmingSend() = runTest(dispatcher) {
        val beam = Blockchain(BlockchainType.Beam, "BEAM", null)
        every { accountManager.activeAccount } returns null
        every { marketKit.blockchain("beam") } returns beam
        every { payloadEncoder.decode(any()) } returns null
        val inspection = CompletableDeferred<BeamOfflineTransactionRelay.Prepared>()
        coEvery { beamRelay.prepare(any(), BeamNetwork.Mainnet, null) } coAnswers { inspection.await() }
        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        assertEquals(listOf(beam), viewModel.uiState.selectableBlockchains)
        viewModel.onSelectBlockchain(beam)
        assertTrue(viewModel.uiState.confirm?.canBroadcast == false)
        viewModel.onPrimaryAction()
        coVerify(exactly = 0) { beamRelay.relay(any()) }

        inspection.complete(mockk())
        advanceUntilIdle()
        assertTrue(viewModel.uiState.confirm?.canBroadcast == true)
        verify { listOf(adapterManager, repository, tokenResolver) wasNot Called }
        coVerify(exactly = 0) { walletUseCase.createWallets(any()) }
    }

    @Test
    fun selectNetwork_cancelledBeamInspection_cannotReplaceNewSelection() = runTest(dispatcher) {
        val beam = Blockchain(BlockchainType.Beam, "BEAM", null)
        every { marketKit.blockchain("beam") } returns beam
        every { payloadEncoder.decode(any()) } returns null
        val inspection = CompletableDeferred<BeamOfflineTransactionRelay.Prepared>()
        coEvery { beamRelay.prepare(any(), any(), null) } coAnswers {
            withContext(NonCancellable) { inspection.await() }
        }
        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        viewModel.onSelectBlockchain(beam)
        viewModel.onSelectBlockchain(bitcoin)
        inspection.complete(mockk())
        advanceUntilIdle()

        assertEquals(bitcoin, viewModel.uiState.selectedBlockchain)
        assertNull(viewModel.uiState.dismissError)
        coVerify(exactly = 0) { beamRelay.relay(any()) }
    }

    @Test
    fun onRetry_unknownBeamAcceptance_reusesPreparedBytesAndRejectsDoubleTap() = runTest(dispatcher) {
        val beam = Blockchain(BlockchainType.Beam, "BEAM", null)
        val prepared = mockk<BeamOfflineTransactionRelay.Prepared>()
        every { marketKit.blockchain("beam") } returns beam
        every { payloadEncoder.decodeResult(any()) } returns
            OfflineTransactionPayloadEncoder.DecodeResult.Decoded(beamEnvelope())
        coEvery { beamRelay.prepare(any(), any(), any()) } returns prepared
        val attempt = CompletableDeferred<BeamRelayResult>()
        coEvery { beamRelay.relay(prepared) } coAnswers { attempt.await() }
        val viewModel = createViewModel()
        viewModel.prefillAndAdvance("pcash:tx:v1:beam:payload")
        viewModel.onPrimaryAction()
        viewModel.onPrimaryAction()
        viewModel.onRetry()
        coVerify(exactly = 1) { beamRelay.relay(prepared) }
        attempt.complete(BeamRelayResult(mockk(), BeamRelayOutcome.UnknownAcceptance))
        advanceUntilIdle()
        assertTrue((viewModel.uiState.result as OfflineBroadcastResult.Error).acceptanceUnknown)

        viewModel.onRetry()
        advanceUntilIdle()
        coVerify(exactly = 2) { beamRelay.relay(prepared) }
        coVerify(exactly = 1) { beamRelay.prepare(any(), any(), any()) }
        verify { listOf(adapterManager, repository) wasNot Called }
        coVerify(exactly = 0) { walletUseCase.createWallets(any()) }
    }

    @Test
    fun onBroadcast_beamEnvelopeWithWallet_listsImportAndMarksItSent() = runTest(dispatcher) {
        val envelope = beamEnvelope()
        stubBeamRelay(envelope, BeamRelayOutcome.Accepted)
        setActiveWallets(listOf(beamWallet))
        val viewModel = createViewModel()

        viewModel.prefillAndAdvance("pcash:tx:v1:beam:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        coVerifyOrder {
            repository.saveImported(beamWallet, envelope, "pcash:tx:v1:beam:payload")
            repository.markBroadcastAttempt("account-id", BEAM_KERNEL_ID)
            repository.markBroadcasted("account-id", BEAM_KERNEL_ID, BEAM_KERNEL_ID)
            repository.markBroadcastedByRawHex(envelope.rawHex, BEAM_KERNEL_ID)
        }
        assertEquals(
            "https://explorer.beam.mw/block?kernel_id=$BEAM_KERNEL_ID",
            (viewModel.uiState.result as OfflineBroadcastResult.Success).explorerUrl,
        )
        coVerify(exactly = 0) { walletUseCase.createWallets(any()) }
    }

    @Test
    fun onBroadcast_beamEnvelopeRejected_marksImportFailed() = runTest(dispatcher) {
        val envelope = beamEnvelope()
        stubBeamRelay(envelope, BeamRelayOutcome.Rejected(nodeStatus = 1))
        setActiveWallets(listOf(beamWallet))
        val viewModel = createViewModel()

        viewModel.prefillAndAdvance("pcash:tx:v1:beam:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        coVerifyOrder {
            repository.saveImported(beamWallet, envelope, "pcash:tx:v1:beam:payload")
            repository.markBroadcastAttempt("account-id", BEAM_KERNEL_ID)
            repository.markBroadcastFailed("account-id", BEAM_KERNEL_ID, any())
        }
        coVerify(exactly = 0) { repository.markBroadcasted(any(), any(), any()) }
        coVerify(exactly = 0) { repository.markBroadcastedByRawHex(any(), any()) }
    }

    @Test
    fun onBroadcast_beamPlainRawHexAccepted_persistsBroadcastedRawTransaction() = runTest(dispatcher) {
        stubBeamRelay(null, BeamRelayOutcome.Accepted)
        setActiveWallets(listOf(beamWallet))
        every { payloadEncoder.decode(any()) } returns null
        val viewModel = createViewModel()

        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        viewModel.onSelectBlockchain(beamBlockchain)
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        coVerifyOrder {
            repository.saveRawImported(beamWallet, "deadbeefdeadbeefdead", BEAM_KERNEL_ID)
            repository.markBroadcastAttempt("account-id", BEAM_KERNEL_ID)
            repository.markBroadcasted("account-id", BEAM_KERNEL_ID, BEAM_KERNEL_ID)
            repository.markBroadcastedByRawHex("deadbeefdeadbeefdead", BEAM_KERNEL_ID)
        }
    }

    @Test
    fun onBroadcast_beamEnvelopeTimedOut_marksImportFailedWithUnknownAcceptance() = runTest(dispatcher) {
        val envelope = beamEnvelope()
        stubBeamRelay(envelope, BeamRelayOutcome.Timeout(acceptanceUnknown = true))
        setActiveWallets(listOf(beamWallet))
        val viewModel = createViewModel()

        viewModel.prefillAndAdvance("pcash:tx:v1:beam:payload")
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertTrue((viewModel.uiState.result as OfflineBroadcastResult.Error).acceptanceUnknown)
        coVerify { repository.markBroadcastFailed("account-id", BEAM_KERNEL_ID, any()) }
        coVerify(exactly = 0) { repository.markBroadcasted(any(), any(), any()) }
    }

    @Test
    fun onBroadcast_beamPlainRawHexRejected_persistsNothing() = runTest(dispatcher) {
        stubBeamRelay(null, BeamRelayOutcome.Rejected(nodeStatus = 1))
        setActiveWallets(listOf(beamWallet))
        every { payloadEncoder.decode(any()) } returns null
        val viewModel = createViewModel()

        viewModel.prefillAndAdvance("deadbeefdeadbeefdead")
        viewModel.onSelectBlockchain(beamBlockchain)
        advanceUntilIdle()
        viewModel.onPrimaryAction()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.result is OfflineBroadcastResult.Error)
        verify { repository wasNot Called }
    }

    @Test
    fun prefill_beamEnvelopeFailsInspection_isNotListed() = runTest(dispatcher) {
        val envelope = beamEnvelope()
        every { marketKit.blockchain("beam") } returns beamBlockchain
        every { payloadEncoder.decodeResult(any()) } returns
            OfflineTransactionPayloadEncoder.DecodeResult.Decoded(envelope)
        coEvery { beamRelay.prepare(any(), any(), any()) } throws IllegalArgumentException("invalid")
        setActiveWallets(listOf(beamWallet))
        val viewModel = createViewModel()

        viewModel.prefillAndAdvance("pcash:tx:v1:beam:payload")
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.dismissError)
        verify { repository wasNot Called }
    }

    private fun stubBeamRelay(envelope: DecodedOfflineTransaction?, outcome: BeamRelayOutcome) {
        every { marketKit.blockchain("beam") } returns beamBlockchain
        envelope?.let {
            every { payloadEncoder.decodeResult(any()) } returns
                OfflineTransactionPayloadEncoder.DecodeResult.Decoded(it)
        }
        val prepared = mockk<BeamOfflineTransactionRelay.Prepared>()
        coEvery { beamRelay.prepare(any(), BeamNetwork.Mainnet, envelope) } returns prepared
        coEvery { beamRelay.relay(prepared) } returns
            BeamRelayResult(mockk { every { mainKernelId } returns BEAM_KERNEL_ID }, outcome)
    }

    private val beamBlockchain = Blockchain(BlockchainType.Beam, "BEAM", null)
    private val beamWallet = wallet(
        token(beamBlockchain, Coin(uid = "beam", name = "Beam", code = "BEAM")),
        account,
    )

    private fun beamEnvelope() = decoded("beam", BEAM_KERNEL_ID).copy(
        toAddress = "",
        beamMetadata = OfflineBeamMetadata(1, "mainnet", "sdk-rules", BEAM_KERNEL_ID),
    )

    @Test
    fun onCleared_beamRelayDraining_dropsLateAcceptance() = runTest(dispatcher) {
        val beam = Blockchain(BlockchainType.Beam, "BEAM", null)
        every { marketKit.blockchain("beam") } returns beam
        every { payloadEncoder.decodeResult(any()) } returns
            OfflineTransactionPayloadEncoder.DecodeResult.Decoded(beamEnvelope())
        coEvery { beamRelay.prepare(any(), any(), any()) } returns mockk()
        val drain = CompletableDeferred<Unit>()
        coEvery { beamRelay.relay(any()) } coAnswers {
            withContext(NonCancellable) { drain.await() }
            BeamRelayResult(mockk { every { mainKernelId } returns "ab".repeat(32) }, BeamRelayOutcome.Accepted)
        }
        val viewModel = createViewModel()
        val store = ViewModelStore().apply { register(viewModel) }
        viewModel.prefillAndAdvance("pcash:tx:v1:beam:payload")
        viewModel.onPrimaryAction()
        store.clear()
        drain.complete(Unit)
        advanceUntilIdle()

        assertNull(viewModel.uiState.result)
        verify { repository wasNot Called }
    }

    private fun createViewModel() = OfflineBroadcastViewModel(
        payloadEncoder = payloadEncoder,
        offlineSignedTransactionRepository = repository,
        accountManager = accountManager,
        adapterManager = adapterManager,
        walletUseCase = walletUseCase,
        marketKit = marketKit,
        offlineBroadcastTokenResolver = tokenResolver,
        dispatcherProvider = dispatcherProvider,
        pendingRegistrar = pendingRegistrar,
        beamRelay = beamRelay,
    )

    private fun decoded(
        blockchainUid: String = "bitcoin",
        txHash: String = "hash",
        solanaRetryMetadata: OfflineSolanaRetryMetadata? = null,
        tonRetryMetadata: OfflineTonRetryMetadata? = null,
        tronRetryMetadata: OfflineTronRetryMetadata? = null,
        stellarRetryMetadata: OfflineStellarRetryMetadata? = null,
    ) = DecodedOfflineTransaction(
        blockchainUid = blockchainUid,
        rawHex = "deadbeefdeadbeefdead",
        txHash = txHash,
        token = OfflineTokenMetadata(
            tokenQueryId = "$blockchainUid|native",
            coinUid = blockchainUid,
            coinCode = blockchainUid.uppercase(),
            coinName = blockchainUid,
            decimals = 8,
        ),
        amountAtomic = "1000",
        fee = null,
        toAddress = "address",
        createdAt = 0L,
        inputOutpoints = emptyList(),
        solanaRetryMetadata = solanaRetryMetadata,
        tonRetryMetadata = tonRetryMetadata,
        tronRetryMetadata = tronRetryMetadata,
        stellarRetryMetadata = stellarRetryMetadata,
    )

    private fun token(
        blockchain: Blockchain,
        coin: Coin = Coin(uid = blockchain.type.uid, name = blockchain.name, code = blockchain.name),
        tokenType: TokenType = TokenType.Native,
        decimals: Int = 8,
    ) = Token(
        coin = coin,
        blockchain = blockchain,
        type = tokenType,
        decimals = decimals,
    )

    private fun wallet(token: Token, account: Account) = mockk<Wallet>(relaxed = true) {
        every { this@mockk.token } returns token
        every { this@mockk.account } returns account
    }

    private fun assertErrorTextRes(error: Throwable, expectedRes: StringResource) {
        val message = error.offlineBroadcastErrorText("BNB") as? TranslatableString.ResString
        assertEquals(expectedRes, message?.id)
    }

    private fun mnemonicAccount() = mockk<Account>(relaxed = true) {
        every { isWatchAccount } returns false
        every { type } returns AccountType.Mnemonic(listOf("word"), "", MnemonicScheme.Standard)
        every { id } returns "account-id"
    }

    private fun hardwareAccount() = mockk<Account>(relaxed = true) {
        every { isWatchAccount } returns false
        every { isHardwareWalletAccount } returns true
        every { type } returns AccountType.HardwareCard(
            cardId = "card",
            backupCardsCount = 0,
            walletPublicKey = "pub",
            signedHashes = 0,
        )
        every { id } returns "account-id"
    }

    // A public account xPubKey is a watch-only account: isWatchAccount is derived from the real
    // AccountType, so the upfront watch rejection runs against production logic, not a stubbed flag.
    private fun watchAccount() = Account(
        id = "watch-id",
        name = "Watch",
        type = AccountType.HdExtendedKey(WATCH_XPUB),
        origin = AccountOrigin.Restored,
        level = 0,
    )

    private companion object {
        const val BEAM_KERNEL_ID = "8a2b7c1d9e0f3a4b5c6d7e8f9a0b1c2d3e4f5a6b7c8d9e0f1a2b3c4d5e6f7a8b"
        const val WATCH_XPUB =
            "xpub6CudKadFxkN6jXWcJDJSWzt4tNt86ThhYEjtcTywfD5nsYcySEEhfGugKDLnv14ZDNnYBV" +
                    "bfYXbNvRp8cNNw9JAfoMTeph1BqGWYZA4DBDi"
        const val SOLANA_SIGNATURE =
            "7jMAQMhBNsY4eqqGVRYP9ddHbR1vrMvF5qWZbGzMbfyqGzHGmhrxXfQnk74T9JbX8FD9Fyi7Jw1pB8HgZCkP1KKL"
        const val TON_MESSAGE_HASH = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        const val TRON_TX_HASH = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789"
        const val STELLAR_TX_HASH = "1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef"
        const val MONERO_TX_HASH = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210"
        const val ZCASH_TX_HASH = "456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123"
    }
}
