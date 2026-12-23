package cash.p.terminal.tangem.domain.task

import cash.p.terminal.tangem.domain.usecase.CollectDerivationsUseCase
import cash.p.terminal.tangem.domain.usecase.walletPublicKeyHexSet
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import com.tangem.common.card.CardWallet
import com.tangem.common.card.EllipticCurve
import com.tangem.common.card.FirmwareVersion
import com.tangem.common.core.CardSession
import com.tangem.common.core.CompletionCallback
import com.tangem.common.core.SessionEnvironment
import com.tangem.common.core.TangemSdkError
import com.tangem.common.extensions.toHexString
import com.tangem.common.extensions.toMapKey
import com.tangem.crypto.hdWallet.DerivationPath
import com.tangem.crypto.hdWallet.bip32.ExtendedPublicKey
import com.tangem.operations.backup.StartPrimaryCardLinkingCommand
import com.tangem.operations.derivation.DerivationTaskResponse
import com.tangem.operations.derivation.DeriveMultipleWalletPublicKeysTask
import com.tangem.operations.derivation.ExtendedPublicKeysMap
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VerifyPrimaryAndDeriveTaskTest {

    private val collectDerivations = mockk<CollectDerivationsUseCase>()
    private val primaryKey = ByteArray(33) { 5 }
    private val otherKey = ByteArray(33) { 6 }
    private val expectedKeys = setOf(primaryKey.toHexString())
    private val ethPath = DerivationPath("m/44'/60'/0'/0/0")
    private val btcPath = DerivationPath("m/84'/0'/0'")
    private val queries = listOf(
        TokenQuery(BlockchainType.Ethereum, TokenType.Native),
        TokenQuery(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84)),
    )

    @Before
    fun setUp() {
        mockkConstructor(
            DeriveMultipleWalletPublicKeysTask::class,
            StartPrimaryCardLinkingCommand::class,
        )
        every { collectDerivations(any(), any(), any()) } returns mapOf(
            primaryKey.toMapKey() to listOf(ethPath, btcPath),
        )
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun run_emptyCard_returnsEmptyCard() {
        val card = mockCard(wallets = emptyList())

        val result = execute(card, requireNoBackup = true)

        assertEquals(VerifyPrimaryCardResult.EmptyCard, (result as CompletionResult.Success).data)
        verify(exactly = 0) { anyConstructed<DeriveMultipleWalletPublicKeysTask>().run(any(), any()) }
    }

    @Test
    fun run_walletPublicKeyMismatch_returnsPublicKeyMismatch() {
        val card = mockCard(wallets = listOf(mockWallet(otherKey)))

        val result = execute(card, requireNoBackup = false)

        assertEquals(VerifyPrimaryCardResult.PublicKeyMismatch, (result as CompletionResult.Success).data)
    }

    @Test
    fun run_requireNoBackup_rejectsLinkedActiveAndNull() {
        val rejectedStatuses = listOf(
            Card.BackupStatus.CardLinked(1),
            Card.BackupStatus.Active(1),
            null,
        )

        rejectedStatuses.forEach { status ->
            val card = mockCard(backupStatus = status)
            val result = execute(card, requireNoBackup = true)
            assertEquals(VerifyPrimaryCardResult.InvalidBackupStatus, (result as CompletionResult.Success).data)
        }
    }

    @Test
    fun run_requireNoBackupFalse_acceptsAllNonNullStatusesAndRejectsNull() {
        stubDerive(
            CompletionResult.Success(
                DerivationTaskResponse(
                    mapOf(
                        primaryKey.toMapKey() to ExtendedPublicKeysMap(
                            mapOf(ethPath to extendedKey(), btcPath to extendedKey()),
                        ),
                    ),
                ),
            ),
        )

        listOf(
            Card.BackupStatus.NoBackup,
            Card.BackupStatus.CardLinked(1),
            Card.BackupStatus.Active(2),
        ).forEach { status ->
            val result = execute(mockCard(backupStatus = status), requireNoBackup = false)
            assertTrue((result as CompletionResult.Success).data is VerifyPrimaryCardResult.Success)
        }

        val nullStatusResult = execute(mockCard(backupStatus = null), requireNoBackup = false)
        assertEquals(VerifyPrimaryCardResult.InvalidBackupStatus, (nullStatusResult as CompletionResult.Success).data)
    }

    @Test
    fun run_partialDerivation_returnsIncompleteDerivation() {
        stubDerive(
            CompletionResult.Success(
                DerivationTaskResponse(
                    mapOf(primaryKey.toMapKey() to ExtendedPublicKeysMap(mapOf(ethPath to extendedKey()))),
                ),
            ),
        )

        val result = execute(mockCard(), requireNoBackup = true)

        assertEquals(VerifyPrimaryCardResult.IncompleteDerivation, (result as CompletionResult.Success).data)
    }

    @Test
    fun run_derivationFailure_propagatesSdkError() {
        stubDerive(CompletionResult.Failure(TangemSdkError.UserCancelled()))

        val result = execute(mockCard(), requireNoBackup = true)

        assertTrue(result is CompletionResult.Failure)
        assertTrue((result as CompletionResult.Failure).error is TangemSdkError.UserCancelled)
    }

    @Test
    fun run_validPrimaryCard_returnsDerivedScanResponseWithoutLinkingCommand() {
        val card = mockCard(backupStatus = Card.BackupStatus.NoBackup)
        stubDerive(
            CompletionResult.Success(
                DerivationTaskResponse(
                    mapOf(
                        primaryKey.toMapKey() to ExtendedPublicKeysMap(
                            mapOf(ethPath to extendedKey(), btcPath to extendedKey()),
                        ),
                    ),
                ),
            ),
        )

        val result = execute(card, requireNoBackup = true)

        val success = (result as CompletionResult.Success).data as VerifyPrimaryCardResult.Success
        assertEquals(expectedKeys, success.scanResponse.card.walletPublicKeyHexSet())
        assertEquals(2, success.scanResponse.derivedKeys[primaryKey.toMapKey()]?.size)
        verify(exactly = 0) { anyConstructed<StartPrimaryCardLinkingCommand>().run(any(), any()) }
    }

    private fun execute(
        card: Card,
        requireNoBackup: Boolean,
    ): CompletionResult<VerifyPrimaryCardResult> {
        val env = mockk<SessionEnvironment>(relaxed = true) {
            every { this@mockk.card } returns card
            every { walletData } returns null
        }
        val session = mockk<CardSession>(relaxed = true) {
            every { environment } returns env
        }
        var result: CompletionResult<VerifyPrimaryCardResult>? = null
        VerifyPrimaryAndDeriveTask(
            expectedWalletPublicKeys = expectedKeys,
            requireNoBackup = requireNoBackup,
            blockchainsToDerive = queries,
            collectDerivationsUseCase = collectDerivations,
        ).run(session) { result = it }
        return requireNotNull(result)
    }

    private fun stubDerive(outcome: CompletionResult<DerivationTaskResponse>) {
        every { anyConstructed<DeriveMultipleWalletPublicKeysTask>().run(any(), any()) } answers {
            secondArg<CompletionCallback<DerivationTaskResponse>>()(outcome)
        }
    }

    private fun mockCard(
        wallets: List<CardWallet> = listOf(mockWallet(primaryKey)),
        backupStatus: Card.BackupStatus? = Card.BackupStatus.NoBackup,
    ): Card = mockk(relaxed = true) {
        every { batchId } returns "AF99"
        every { firmwareVersion } returns FirmwareVersion.Ed25519Slip0010Available
        every { settings.isKeysImportAllowed } returns true
        every { settings.isHDWalletAllowed } returns true
        every { this@mockk.wallets } returns wallets
        every { this@mockk.backupStatus } returns backupStatus
    }

    private fun mockWallet(key: ByteArray): CardWallet = mockk(relaxed = true) {
        every { curve } returns EllipticCurve.Secp256k1
        every { publicKey } returns key
    }

    private fun extendedKey() = ExtendedPublicKey(ByteArray(33) { 2 }, ByteArray(32) { 3 }, 0, ByteArray(4), 0L)
}
