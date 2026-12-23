package cash.p.terminal.core.usecase

import cash.p.terminal.core.IAccountFactory
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.OfflineKey
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.WalletActivator
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.entities.OfflineBlockchain
import cash.p.terminal.tangem.domain.TangemConfig
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.usecase.BuildHardwarePublicKeyUseCase
import cash.p.terminal.tangem.domain.usecase.IClearPendingTangemImportUseCase
import cash.p.terminal.tangem.domain.usecase.Step4WalletSnapshot
import cash.p.terminal.tangem.domain.usecase.TangemImportFinalizeResult
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountDeletionBlockedException
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountCleaner
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.VisibleAccounts
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.HardwarePublicKeyType
import cash.p.terminal.wallet.entities.SecretString
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import com.tangem.common.card.Card
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class FinalizeTangemImportUseCaseTest {

    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { visibleAccounts } returns null
    }
    private val accountFactory = mockk<IAccountFactory>()
    private val walletManager = mockk<IWalletManager>(relaxed = true)
    private val walletFactory = WalletFactory(
        object : HardwareWalletTokenPolicy {
            override fun isSupported(blockchainType: BlockchainType, tokenType: TokenType): Boolean = true
        },
    )
    private val walletActivator = mockk<WalletActivator>(relaxed = true)
    private val hardwarePublicKeyStorage = mockk<IHardwarePublicKeyStorage>(relaxed = true)
    private val storageRouter = mockk<StorageRouter>(relaxed = true)
    private val offlineState = MutableStateFlow<Map<OfflineKey, OfflineBlockchain>>(emptyMap())
    private val offlineModeManager = mockk<OfflineModeManager>(relaxed = true) {
        every { stateFlow } returns offlineState
    }
    private val accountCleaner = mockk<IAccountCleaner>(relaxed = true)
    private val clearPendingUseCase = mockk<IClearPendingTangemImportUseCase>(relaxed = true)
    private val buildKeys = mockk<BuildHardwarePublicKeyUseCase>()
    private val sourceAccount = Account(
        id = "src-1",
        name = "Main Wallet",
        type = AccountType.Mnemonic(TEST_WORDS, passphrase = "", scheme = MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )
    private val scanResponse = mockScanResponse()

    @Test
    fun finalize_sourceMissing_returnsFailure() = runTest {
        every { accountManager.account(sourceAccount.id) } returns null

        val result = useCase().finalize(sourceAccount.id, scanResponse, 1, emptySnapshot(), deleteSourceWallet = false)

        assertIs<TangemImportFinalizeResult.Failure>(result)
    }

    @Test
    fun finalize_newUnsupportedAssetWhenDeleting_returnsUnsupportedAssetsChanged() = runTest {
        val solWallet = wallet(sourceAccount, BlockchainType.Solana, "SOL", TokenType.Native)
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(solWallet)

        val result = useCase().finalize(sourceAccount.id, scanResponse, 1, emptySnapshot(), deleteSourceWallet = true)

        assertIs<TangemImportFinalizeResult.UnsupportedAssetsChanged>(result)
        verify(exactly = 0) { accountManager.save(any(), any()) }
        coVerify(exactly = 0) { accountManager.delete(any()) }
    }

    @Test
    fun finalize_missingDerivedKey_returnsSupportedChainsChanged() = runTest {
        val btcWallet = wallet(
            sourceAccount,
            BlockchainType.Bitcoin,
            "BTC",
            TokenType.Derived(TokenType.Derivation.Bip84),
        )
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(btcWallet)
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", any()) } returns emptyList()

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(btcWallet.token.tokenQuery)),
            deleteSourceWallet = false,
        )

        assertIs<TangemImportFinalizeResult.SupportedChainsChanged>(result)
        verify(exactly = 0) { accountManager.save(any(), any()) }
    }

    @Test
    fun finalize_newUnverifiedTargetWithSharedKey_returnsSupportedChainsChanged() = runTest {
        val tonV4 = wallet(sourceAccount, BlockchainType.Ton, "TON", TokenType.Native)
        val tonW5 = wallet(sourceAccount, BlockchainType.Ton, "TON", TokenType.TonW5Native)
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(tonV4, tonW5)

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(TokenQuery(BlockchainType.Ton, TokenType.Native))),
            deleteSourceWallet = true,
        )

        assertIs<TangemImportFinalizeResult.SupportedChainsChanged>(result)
        verify(exactly = 0) { accountManager.save(any(), any()) }
    }

    @Test
    fun finalize_stellarAssetOnly_persistsNativeKeyAndPersistedDuressLevel() = runTest {
        val stellarAsset = wallet(sourceAccount, BlockchainType.Stellar, "USDC", TokenType.Asset("USDC", "GISSUER"))
        val nativeQuery = TokenQuery(BlockchainType.Stellar, TokenType.Native)
        val savedAccountSlot = slot<Account>()
        val savedKeysSlot = slot<List<HardwarePublicKey>>()
        val savedWalletsSlot = slot<List<Wallet>>()
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 2
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(stellarAsset)
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(nativeQuery)) } returns listOf(hwKey("new-hw", nativeQuery))
        every { accountManager.save(capture(savedAccountSlot), false) } returns Unit
        coEvery { hardwarePublicKeyStorage.save(capture(savedKeysSlot)) } returns Unit
        coEvery { walletManager.saveSuspended(capture(savedWalletsSlot)) } returns Unit

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            2,
            emptySnapshot(verificationTargets = listOf(nativeQuery)),
            deleteSourceWallet = false,
        )

        assertIs<TangemImportFinalizeResult.Success>(result)
        assertEquals(2, savedAccountSlot.captured.level)
        assertEquals(AccountOrigin.Restored, savedAccountSlot.captured.origin)
        assertEquals(2, (savedAccountSlot.captured.type as AccountType.HardwareCard).backupCardsCount)
        assertEquals(listOf(nativeQuery.tokenType), savedKeysSlot.captured.map { it.tokenType })
        assertEquals(nativeQuery.tokenType, savedWalletsSlot.captured.single().hardwarePublicKey?.tokenType)
        coVerify(exactly = 1) { clearPendingUseCase.clear(sourceAccount.id) }
        coVerify(exactly = 0) { accountManager.delete(any()) }
    }

    @Test
    fun finalize_zeroSupportedWallets_savesDefaultKeysBeforeActivatingDefaultWallets() = runTest {
        val monero = wallet(sourceAccount, BlockchainType.Monero, "XMR", TokenType.Native)
        val defaultKeyQueries = normalizeKeyQueries(TangemConfig.getDefaultTokens)
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(monero)
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", defaultKeyQueries) } returns
            defaultKeyQueries.map { hwKey("new-hw", it) }

        val result = useCase().finalize(
            sourceAccountId = sourceAccount.id,
            scanResponse = scanResponse,
            verifiedBackupCardsCount = 1,
            snapshot = emptySnapshot(unsupportedIds = setOf(monero.token.tokenQuery.id)),
            deleteSourceWallet = false,
        )

        assertIs<TangemImportFinalizeResult.Success>(result)
        coVerifyOrder {
            accountManager.save(any(), false)
            hardwarePublicKeyStorage.save(match { it.size == defaultKeyQueries.size })
            walletActivator.activateWalletsSuspended(any(), TangemConfig.getDefaultTokens)
            accountManager.setActiveAccountId("new-hw")
            clearPendingUseCase.clear(sourceAccount.id)
        }
    }

    @Test
    fun finalize_pausedOfflineBlockchains_copiesOfflineFlagsBeforeActivatingNewAccount() = runTest {
        val btc = wallet(sourceAccount, BlockchainType.Bitcoin, "BTC", TokenType.Derived(TokenType.Derivation.Bip84))
        val eth = wallet(sourceAccount, BlockchainType.Ethereum, "ETH", TokenType.Native)
        offlineState.value = mapOf(
            OfflineKey(sourceAccount.id, BlockchainType.Bitcoin) to OfflineBlockchain(
                accountId = sourceAccount.id,
                blockchainType = BlockchainType.Bitcoin,
                offline = true,
                enabledAt = 100L,
                lastSyncedAt = null,
            ),
            OfflineKey(sourceAccount.id, BlockchainType.Ethereum) to OfflineBlockchain(
                accountId = sourceAccount.id,
                blockchainType = BlockchainType.Ethereum,
                offline = false,
                enabledAt = null,
                lastSyncedAt = null,
            ),
        )
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(btc, eth)
        stubNewAccountCreation()
        val keyQueries = normalizeKeyQueries(listOf(btc.token.tokenQuery, eth.token.tokenQuery))
        every { buildKeys(scanResponse, "new-hw", keyQueries) } returns keyQueries.map { hwKey("new-hw", it) }

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = keyQueries),
            deleteSourceWallet = false,
        )

        assertIs<TangemImportFinalizeResult.Success>(result)
        coVerifyOrder {
            offlineModeManager.persistAndPublish("new-hw", BlockchainType.Bitcoin, offline = true)
            accountManager.setActiveAccountId("new-hw")
        }
        coVerify(exactly = 0) {
            offlineModeManager.persistAndPublish("new-hw", BlockchainType.Ethereum, any())
        }
    }

    @Test
    fun finalize_persistenceThrows_rollsBackNewAccountAndOfflineRowsAndKeepsPending() = runTest {
        val eth = wallet(sourceAccount, BlockchainType.Ethereum, "ETH", TokenType.Native)
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(eth)
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(eth.token.tokenQuery)) } returns
            listOf(hwKey("new-hw", eth.token.tokenQuery))
        coEvery { walletManager.saveSuspended(any()) } throws IOException("db failure")

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(eth.token.tokenQuery)),
            deleteSourceWallet = true,
        )

        assertIs<TangemImportFinalizeResult.Failure>(result)
        coVerify(exactly = 1) { accountManager.delete("new-hw") }
        coVerify(exactly = 1) { offlineModeManager.forgetAccounts(listOf("new-hw")) }
        coVerify(exactly = 0) { accountManager.delete(sourceAccount.id) }
        coVerify(exactly = 0) { clearPendingUseCase.clear(any()) }
    }

    @Test
    fun finalize_cancelledDuringPersistence_rollsBackUnderNonCancellable() = runTest {
        val eth = wallet(sourceAccount, BlockchainType.Ethereum, "ETH", TokenType.Native)
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(eth)
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(eth.token.tokenQuery)) } returns
            listOf(hwKey("new-hw", eth.token.tokenQuery))
        coEvery { walletManager.saveSuspended(any()) } throws CancellationException("cancelled")

        assertFailsWith<CancellationException> {
            useCase().finalize(
                sourceAccount.id,
                scanResponse,
                1,
                emptySnapshot(verificationTargets = listOf(eth.token.tokenQuery)),
                deleteSourceWallet = true,
            )
        }

        coVerify(exactly = 1) { accountManager.delete("new-hw") }
        coVerify(exactly = 1) { offlineModeManager.forgetAccounts(listOf("new-hw")) }
    }

    @Test
    fun finalize_deleteSourceWalletSuccess_clearsPendingDeletesSourceAndPurgesTombstone() = runTest {
        val eth = wallet(sourceAccount, BlockchainType.Ethereum, "ETH", TokenType.Native)
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(eth)
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(eth.token.tokenQuery)) } returns
            listOf(hwKey("new-hw", eth.token.tokenQuery))

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(eth.token.tokenQuery)),
            deleteSourceWallet = true,
        )

        assertIs<TangemImportFinalizeResult.Success>(result)
        coVerifyOrder {
            accountManager.setActiveAccountId("new-hw")
            clearPendingUseCase.clear(sourceAccount.id)
            accountManager.delete(sourceAccount.id)
            accountCleaner.clearAccounts(listOf(sourceAccount.id))
            accountManager.clearDeleted(listOf(sourceAccount.id))
        }
    }

    @Test
    fun finalize_deleteSourceWalletBlocked_clearsPendingAndReturnsPartialSuccess() = runTest {
        val eth = wallet(sourceAccount, BlockchainType.Ethereum, "ETH", TokenType.Native)
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(eth)
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(eth.token.tokenQuery)) } returns
            listOf(hwKey("new-hw", eth.token.tokenQuery))
        coEvery { accountManager.delete(sourceAccount.id) } throws AccountDeletionBlockedException()

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(eth.token.tokenQuery)),
            deleteSourceWallet = true,
        )

        assertIs<TangemImportFinalizeResult.SuccessSourceDeletionFailed>(result)
        coVerify(exactly = 1) { clearPendingUseCase.clear(sourceAccount.id) }
        coVerify(exactly = 0) { accountCleaner.clearAccounts(any()) }
    }

    @Test
    fun finalize_deleteSourceWalletThrowsNonBlockedException_clearsPendingAndReturnsPartialSuccess() = runTest {
        val eth = wallet(sourceAccount, BlockchainType.Ethereum, "ETH", TokenType.Native)
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(eth)
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(eth.token.tokenQuery)) } returns
            listOf(hwKey("new-hw", eth.token.tokenQuery))
        coEvery { accountManager.delete(sourceAccount.id) } throws IOException("room read failed")

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(eth.token.tokenQuery)),
            deleteSourceWallet = true,
        )

        assertIs<TangemImportFinalizeResult.SuccessSourceDeletionFailed>(result)
        coVerify(exactly = 1) { clearPendingUseCase.clear(sourceAccount.id) }
        coVerify(exactly = 0) { accountCleaner.clearAccounts(any()) }
    }

    @Test
    fun finalize_purgeTombstoneThrows_returnsPartialSuccessWarning() = runTest {
        val eth = wallet(sourceAccount, BlockchainType.Ethereum, "ETH", TokenType.Native)
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(eth)
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(eth.token.tokenQuery)) } returns
            listOf(hwKey("new-hw", eth.token.tokenQuery))
        coEvery { accountCleaner.clearAccounts(listOf(sourceAccount.id)) } throws IOException("cleanup error")

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(eth.token.tokenQuery)),
            deleteSourceWallet = true,
        )

        assertIs<TangemImportFinalizeResult.SuccessSourceDeletionFailed>(result)
    }

    @Test
    fun finalize_erc20UncataloguedToken_preservesExactTokenWithNormalizedNativeKey() = runTest {
        val customErc20 = wallet(
            sourceAccount,
            BlockchainType.Ethereum,
            "CUSTOM",
            TokenType.Eip20("0x1111111111111111111111111111111111111111"),
        )
        val ethNativeQuery = TokenQuery(BlockchainType.Ethereum, TokenType.Native)
        val savedWalletsSlot = slot<List<Wallet>>()
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(customErc20)
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(ethNativeQuery)) } returns
            listOf(hwKey("new-hw", ethNativeQuery))
        coEvery { walletManager.saveSuspended(capture(savedWalletsSlot)) } returns Unit

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(ethNativeQuery)),
            deleteSourceWallet = false,
        )

        assertIs<TangemImportFinalizeResult.Success>(result)
        assertEquals(listOf(customErc20.token), savedWalletsSlot.captured.map { it.token })
    }

    @Test
    fun finalize_walletReadThrows_returnsFailureWithoutSavingAccount() = runTest {
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } throws IOException("read error")

        val result = useCase().finalize(sourceAccount.id, scanResponse, 1, emptySnapshot(), deleteSourceWallet = false)

        assertIs<TangemImportFinalizeResult.Failure>(result)
        verify(exactly = 0) { accountManager.save(any(), any()) }
    }

    @Test
    fun finalize_pinLevelSwitchesDuringWalletRead_abortsBeforeSavingHardwareAccount() = runTest {
        val eth = wallet(sourceAccount, BlockchainType.Ethereum, "ETH", TokenType.Native)
        var currentVisible = VisibleAccounts(level = 0, accountIds = setOf(sourceAccount.id))
        every { accountManager.visibleAccounts } answers { currentVisible }
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } answers {
            currentVisible = VisibleAccounts(level = 1, accountIds = setOf("other-level-account"))
            listOf(eth)
        }
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(eth.token.tokenQuery)) } returns
            listOf(hwKey("new-hw", eth.token.tokenQuery))

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(eth.token.tokenQuery)),
            deleteSourceWallet = false,
        )

        assertIs<TangemImportFinalizeResult.Failure>(result)
        verify(exactly = 0) { accountManager.save(any(), any()) }
        verify(exactly = 0) { accountManager.setActiveAccountId(any()) }
    }

    @Test
    fun finalize_pinLevelSwitchesDuringWalletPersistence_rollsBackWithoutActivating() = runTest {
        val eth = wallet(sourceAccount, BlockchainType.Ethereum, "ETH", TokenType.Native)
        var currentVisible = VisibleAccounts(level = 0, accountIds = setOf(sourceAccount.id))
        every { accountManager.visibleAccounts } answers { currentVisible }
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(eth)
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(eth.token.tokenQuery)) } returns
            listOf(hwKey("new-hw", eth.token.tokenQuery))
        coEvery { walletManager.saveSuspended(any()) } answers {
            currentVisible = VisibleAccounts(level = 1, accountIds = setOf("other-level-account"))
        }

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(eth.token.tokenQuery)),
            deleteSourceWallet = false,
        )

        assertIs<TangemImportFinalizeResult.Failure>(result)
        coVerify(exactly = 1) { accountManager.delete("new-hw") }
        verify(exactly = 0) { accountManager.setActiveAccountId(any()) }
    }

    @Test
    fun finalize_duressSharedWalletUnderMainPin_succeedsAndPreservesPersistedDuressLevel() = runTest {
        val eth = wallet(sourceAccount, BlockchainType.Ethereum, "ETH", TokenType.Native)
        val savedAccountSlot = slot<Account>()
        every { accountManager.visibleAccounts } returns VisibleAccounts(
            level = 0,
            accountIds = setOf(sourceAccount.id),
        )
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 1
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(eth)
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(eth.token.tokenQuery)) } returns
            listOf(hwKey("new-hw", eth.token.tokenQuery))
        every { accountManager.save(capture(savedAccountSlot), false) } returns Unit

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(eth.token.tokenQuery)),
            deleteSourceWallet = false,
        )

        assertIs<TangemImportFinalizeResult.Success>(result)
        assertEquals(1, savedAccountSlot.captured.level)
        verify(exactly = 1) { accountManager.setActiveAccountId("new-hw") }
    }

    @Test
    fun finalize_existingHardwareAccountAlreadySaved_activatesWithoutCreatingDuplicate() = runTest {
        val eth = wallet(sourceAccount, BlockchainType.Ethereum, "ETH", TokenType.Native)
        val existingHw = Account(
            id = "existing-hw",
            name = sourceAccount.name,
            type = AccountType.HardwareCard(
                cardId = "CARD-1",
                backupCardsCount = 1,
                walletPublicKey = "02".repeat(33),
                signedHashes = 0,
            ),
            origin = AccountOrigin.Restored,
            level = 0,
        )
        val ethKey = hwKey("new-hw", eth.token.tokenQuery)
        every { accountManager.visibleAccounts } returns VisibleAccounts(
            level = 0,
            accountIds = setOf(sourceAccount.id),
        )
        every { accountManager.accounts } returns listOf(sourceAccount, existingHw)
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(eth)
        coEvery { walletManager.getWallets(existingHw) } returns
            listOf(wallet(existingHw, BlockchainType.Ethereum, "ETH", TokenType.Native))
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(eth.token.tokenQuery)) } returns listOf(ethKey)
        coEvery {
            hardwarePublicKeyStorage.getKey("existing-hw", BlockchainType.Ethereum, TokenType.Native)
        } returns hwKey("existing-hw", eth.token.tokenQuery)

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(eth.token.tokenQuery)),
            deleteSourceWallet = false,
        )

        assertIs<TangemImportFinalizeResult.Success>(result)
        verify(exactly = 0) { accountManager.save(any(), any()) }
        verify(exactly = 1) { accountManager.setActiveAccountId("existing-hw") }
        coVerify(exactly = 1) { clearPendingUseCase.clear(sourceAccount.id) }
    }

    @Test
    fun finalize_existingHardwareAccountWithStaleKeys_createsFreshVerifiedAccount() = runTest {
        val eth = wallet(sourceAccount, BlockchainType.Ethereum, "ETH", TokenType.Native)
        val staleHw = Account(
            id = "stale-hw",
            name = sourceAccount.name,
            type = AccountType.HardwareCard(
                cardId = "CARD-1",
                backupCardsCount = 1,
                walletPublicKey = "02".repeat(33),
                signedHashes = 0,
            ),
            origin = AccountOrigin.Restored,
            level = 0,
        )
        val freshKey = hwKey("new-hw", eth.token.tokenQuery)
        every { accountManager.visibleAccounts } returns VisibleAccounts(
            level = 0,
            accountIds = setOf(sourceAccount.id),
        )
        every { accountManager.accounts } returns listOf(sourceAccount, staleHw)
        every { accountManager.account(sourceAccount.id) } returns sourceAccount
        every { storageRouter.levelOf(sourceAccount.id) } returns 0
        coEvery { walletManager.getWallets(sourceAccount) } returns listOf(eth)
        coEvery { walletManager.getWallets(staleHw) } returns
            listOf(wallet(staleHw, BlockchainType.Ethereum, "ETH", TokenType.Native))
        stubNewAccountCreation()
        every { buildKeys(scanResponse, "new-hw", listOf(eth.token.tokenQuery)) } returns listOf(freshKey)
        coEvery {
            hardwarePublicKeyStorage.getKey("stale-hw", BlockchainType.Ethereum, TokenType.Native)
        } returns hwKey("stale-hw", eth.token.tokenQuery, keyValue = "stale-different-key")

        val result = useCase().finalize(
            sourceAccount.id,
            scanResponse,
            1,
            emptySnapshot(verificationTargets = listOf(eth.token.tokenQuery)),
            deleteSourceWallet = false,
        )

        assertIs<TangemImportFinalizeResult.Success>(result)
        verify(exactly = 1) { accountManager.save(match { it.id == "new-hw" }, false) }
        verify(exactly = 1) { accountManager.setActiveAccountId("new-hw") }
    }

    private fun stubNewAccountCreation() {
        val typeSlot = slot<AccountType>()
        val nameSlot = slot<String>()
        val originSlot = slot<AccountOrigin>()
        every {
            accountFactory.account(
                name = capture(nameSlot),
                type = capture(typeSlot),
                origin = capture(originSlot),
                backedUp = false,
                fileBackedUp = false,
            )
        } answers {
            Account(
                id = "new-hw",
                name = nameSlot.captured,
                type = typeSlot.captured,
                origin = originSlot.captured,
                level = 0,
            )
        }
    }

    private fun mockScanResponse(): ScanResponse {
        val card = mockk<Card>(relaxed = true) {
            every { cardId } returns "CARD-1"
            every { cardPublicKey } returns ByteArray(33) { 0x02 }
            every { wallets } returns emptyList()
        }
        return mockk(relaxed = true) {
            every { this@mockk.card } returns card
        }
    }

    private fun emptySnapshot(
        unsupportedIds: Set<String> = emptySet(),
        verificationTargets: List<TokenQuery> = emptyList(),
    ) = Step4WalletSnapshot(
        unsupportedTokenQueryIds = unsupportedIds,
        derivationQueries = emptyList(),
        verificationTargets = verificationTargets,
        unsupportedAssets = emptyList(),
    )

    private fun hwKey(
        accountId: String,
        query: TokenQuery,
        keyValue: String = "xpub-${query.blockchainType.uid}",
    ): HardwarePublicKey = HardwarePublicKey(
        accountId = accountId,
        blockchainType = query.blockchainType.uid,
        type = HardwarePublicKeyType.PUBLIC_KEY,
        tokenType = query.tokenType,
        key = SecretString(keyValue),
        derivationPath = "m/44'/0'/0'",
        publicKey = ByteArray(33) { 1 },
        derivedPublicKey = ByteArray(32) { 2 },
    )

    private fun wallet(
        account: Account,
        blockchainType: BlockchainType,
        code: String,
        tokenType: TokenType,
    ): Wallet {
        val token = Token(
            coin = Coin(uid = code.lowercase(), name = code, code = code),
            blockchain = Blockchain(type = blockchainType, name = blockchainType.uid, eip3091url = null),
            type = tokenType,
            decimals = 8,
        )
        return requireNotNull(walletFactory.create(token, account, null))
    }

    private fun TestScope.useCase(): FinalizeTangemImportUseCase = FinalizeTangemImportUseCase(
        accountManager = accountManager,
        accountFactory = accountFactory,
        walletManager = walletManager,
        walletFactory = walletFactory,
        walletActivator = walletActivator,
        persistence = FinalizeTangemImportPersistence(
            hardwarePublicKeyStorage = hardwarePublicKeyStorage,
            storageRouter = storageRouter,
            offlineModeManager = offlineModeManager,
            accountCleaner = accountCleaner,
        ),
        clearPendingTangemImportUseCase = clearPendingUseCase,
        buildHardwarePublicKeyUseCase = buildKeys,
        dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler), backgroundScope),
    )

    private companion object {
        val TEST_WORDS = listOf(
            "abandon", "abandon", "abandon", "abandon",
            "abandon", "abandon", "abandon", "abandon",
            "abandon", "abandon", "abandon", "about",
        )
    }
}
