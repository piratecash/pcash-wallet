package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.tangem.domain.AndroidNfcStateProvider
import cash.p.terminal.tangem.domain.sdk.TangemSdkManager
import cash.p.terminal.tangem.domain.usecase.VerifyTangemCardUseCase.VerificationOutcome
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.HardwarePublicKeyType
import cash.p.terminal.wallet.entities.SecretString
import cash.p.terminal.wallet.entities.TokenType
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import com.tangem.common.card.CardWallet
import com.tangem.common.core.TangemSdkError
import com.tangem.common.extensions.toHexString
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalCoroutinesApi::class)
class VerifyTangemCardUseCaseTest {

    private val dispatcher = StandardTestDispatcher()
    private val testScope = TestScope(dispatcher)
    private val tangemSdkManager = mockk<TangemSdkManager>()
    private val hardwarePublicKeyStorage = mockk<IHardwarePublicKeyStorage>()
    private val nfcStateProvider = mockk<AndroidNfcStateProvider>()
    private val dispatcherProvider = object : DispatcherProvider {
        override val io: CoroutineDispatcher = dispatcher
        override val default: CoroutineDispatcher = dispatcher
        override val main: CoroutineDispatcher = dispatcher
        override val applicationScope: CoroutineScope = testScope
    }

    private val useCase = VerifyTangemCardUseCase(
        tangemSdkManager = tangemSdkManager,
        hardwarePublicKeyStorage = hardwarePublicKeyStorage,
        nfcStateProvider = nfcStateProvider,
        dispatcherProvider = dispatcherProvider,
    )

    private val walletKey = byteArrayOf(0x02, 0x03, 0x04)
    private val otherKey = byteArrayOf(0x09, 0x08, 0x07)
    private val cardAccount = Account(
        id = "tangem-1",
        name = "Tangem 1",
        type = AccountType.HardwareCard(
            cardId = "CARD-1",
            backupCardsCount = 1,
            walletPublicKey = "AABB",
            signedHashes = 0,
        ),
        origin = AccountOrigin.Created,
        level = 0,
    )

    @Before
    fun setUp() {
        every { nfcStateProvider.refresh() } returns true
    }

    @Test
    fun verifyAgainstPinnedKeys_matchingCard_scansWithNullCardIdAndReturnsMatched() = runTest(dispatcher) {
        val card = mockCard("BACKUP", walletKeys = listOf(walletKey))
        coEvery {
            tangemSdkManager.scanCard(cardId = null, allowRequestAccessCodeFromRepository = true)
        } returns CompletionResult.Success(card)

        val outcome = useCase.verifyAgainstPinnedKeys(setOf(walletKey.toHexString()))

        assertEquals(VerificationOutcome.Matched(setOf(walletKey.toHexString().lowercase())), outcome)
        coVerify(exactly = 1) {
            tangemSdkManager.scanCard(cardId = null, allowRequestAccessCodeFromRepository = true)
        }
    }

    @Test
    fun verifyAgainstPinnedKeys_emptyPins_returnsWrongCardWithoutScanning() = runTest(dispatcher) {
        val outcome = useCase.verifyAgainstPinnedKeys(emptySet())

        assertEquals(VerificationOutcome.WrongCard, outcome)
        coVerify(exactly = 0) { tangemSdkManager.scanCard(any(), any(), any()) }
    }

    @Test
    fun verifyAgainstPinnedKeys_foreignCard_returnsWrongCard() = runTest(dispatcher) {
        val card = mockCard("OTHER", walletKeys = listOf(otherKey))
        coEvery {
            tangemSdkManager.scanCard(cardId = null, allowRequestAccessCodeFromRepository = true)
        } returns CompletionResult.Success(card)

        val outcome = useCase.verifyAgainstPinnedKeys(setOf(walletKey.toHexString()))

        assertEquals(VerificationOutcome.WrongCard, outcome)
    }

    @Test
    fun verifyForEnable_canonicalMatch_returnsMatched() = runTest(dispatcher) {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys(cardAccount.id) } returns listOf(storedKey())
        coEvery {
            tangemSdkManager.scanCard(cardId = null, allowRequestAccessCodeFromRepository = true)
        } returns CompletionResult.Success(mockCard("BACKUP", walletKeys = listOf(walletKey)))

        val outcome = useCase.verifyForEnable(cardAccount)

        assertIs<VerificationOutcome.Matched>(outcome)
        assertEquals(setOf(walletKey.toHexString().lowercase()), outcome.walletPublicKeys)
    }

    @Test
    fun verifyForEnable_foreignInitializedCard_returnsWrongCard() = runTest(dispatcher) {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys(cardAccount.id) } returns listOf(storedKey())
        coEvery {
            tangemSdkManager.scanCard(cardId = null, allowRequestAccessCodeFromRepository = true)
        } returns CompletionResult.Success(mockCard("OTHER", walletKeys = listOf(otherKey)))

        val outcome = useCase.verifyForEnable(cardAccount)

        assertEquals(VerificationOutcome.WrongCard, outcome)
    }

    @Test
    fun verifyForEnable_zeroKeyAccountWithEnrollmentCard_returnsMatchedWalletKeys() = runTest(dispatcher) {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys(cardAccount.id) } returns emptyList()
        coEvery {
            tangemSdkManager.scanCard(cardId = null, allowRequestAccessCodeFromRepository = true)
        } returns CompletionResult.Success(mockCard("CARD-1", walletKeys = listOf(walletKey)))

        val outcome = useCase.verifyForEnable(cardAccount)

        assertEquals(VerificationOutcome.Matched(setOf(walletKey.toHexString().lowercase())), outcome)
    }

    @Test
    fun verifyForEnable_nonHardwareAccount_returnsCancelledOrFailed() = runTest(dispatcher) {
        val watchAccount = cardAccount.copy(type = AccountType.EvmAddress("0x1234"))

        assertEquals(VerificationOutcome.CancelledOrFailed, useCase.verifyForEnable(watchAccount))
        coVerify(exactly = 0) { tangemSdkManager.scanCard(any(), any(), any()) }
    }

    @Test
    fun scan_nfcDisabled_returnsNfcDisabledWithoutScanning() = runTest(dispatcher) {
        every { nfcStateProvider.refresh() } returns false

        val outcome = useCase.verifyAgainstPinnedKeys(setOf(walletKey.toHexString()))

        assertEquals(VerificationOutcome.NfcDisabled, outcome)
        coVerify(exactly = 0) { tangemSdkManager.scanCard(any(), any(), any()) }
    }

    @Test
    fun scan_sdkFailure_returnsCancelledOrFailed() = runTest(dispatcher) {
        coEvery {
            tangemSdkManager.scanCard(cardId = null, allowRequestAccessCodeFromRepository = true)
        } returns CompletionResult.Failure(TangemSdkError.UserCancelled())

        assertEquals(
            VerificationOutcome.CancelledOrFailed,
            useCase.verifyAgainstPinnedKeys(setOf(walletKey.toHexString())),
        )
    }

    @Test
    fun scan_overlappingInvocation_returnsAlreadyInProgress() = runTest(dispatcher) {
        val gate = CompletableDeferred<CompletionResult<Card>>()
        coEvery {
            tangemSdkManager.scanCard(cardId = null, allowRequestAccessCodeFromRepository = true)
        } coAnswers { gate.await() }

        val first = async { useCase.verifyAgainstPinnedKeys(setOf(walletKey.toHexString())) }
        advanceUntilIdle()
        val second = useCase.verifyAgainstPinnedKeys(setOf(walletKey.toHexString()))

        assertEquals(VerificationOutcome.AlreadyInProgress, second)

        gate.complete(CompletionResult.Success(mockCard("C1", walletKeys = listOf(walletKey))))
        assertIs<VerificationOutcome.Matched>(first.await())
    }

    @Test
    fun verifyForEnable_storageReadThrows_returnsCancelledOrFailed() = runTest(dispatcher) {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys(cardAccount.id) } throws NullPointerException("decrypt")
        coEvery {
            tangemSdkManager.scanCard(cardId = null, allowRequestAccessCodeFromRepository = true)
        } returns CompletionResult.Success(mockCard("C1", walletKeys = listOf(walletKey)))

        assertEquals(VerificationOutcome.CancelledOrFailed, useCase.verifyForEnable(cardAccount))
    }

    private fun storedKey() = HardwarePublicKey(
        id = 1,
        accountId = cardAccount.id,
        blockchainType = BlockchainType.Bitcoin.uid,
        type = HardwarePublicKeyType.PUBLIC_KEY,
        tokenType = TokenType.Derived(TokenType.Derivation.Bip84),
        key = SecretString("xpub"),
        derivationPath = "m/84'/0'/0'",
        publicKey = walletKey,
        derivedPublicKey = walletKey,
    )

    private fun mockCard(cardId: String, walletKeys: List<ByteArray>): Card {
        val cardWallets = walletKeys.map { key -> mockk<CardWallet> { every { publicKey } returns key } }
        return mockk {
            every { this@mockk.cardId } returns cardId
            every { cardPublicKey } returns byteArrayOf(0xAA.toByte(), 0xBB.toByte())
            every { wallets } returns cardWallets
        }
    }
}
