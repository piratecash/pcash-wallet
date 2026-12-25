package cash.p.terminal.tangem.domain.task

import cash.p.terminal.tangem.domain.card.Wallet2CardConfig
import cash.p.terminal.tangem.domain.model.ProductType
import cash.p.terminal.tangem.domain.usecase.CollectDerivationsUseCase
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import com.tangem.common.card.CardWallet
import com.tangem.common.card.EllipticCurve
import com.tangem.common.card.EncryptionMode
import com.tangem.common.card.FirmwareVersion
import com.tangem.common.core.CardSession
import com.tangem.common.core.CompletionCallback
import com.tangem.common.core.SessionEnvironment
import com.tangem.common.core.TangemSdkError
import com.tangem.common.extensions.toMapKey
import com.tangem.common.services.InMemoryStorage
import com.tangem.crypto.CryptoUtils
import com.tangem.crypto.bip39.Mnemonic
import com.tangem.crypto.hdWallet.DerivationPath
import com.tangem.crypto.hdWallet.bip32.ExtendedPublicKey
import com.tangem.operations.attestation.Attestation
import com.tangem.operations.attestation.AttestationTask
import com.tangem.operations.backup.PrimaryCard
import com.tangem.operations.backup.StartPrimaryCardLinkingCommand
import com.tangem.operations.derivation.DerivationTaskResponse
import com.tangem.operations.derivation.DeriveMultipleWalletPublicKeysTask
import com.tangem.operations.derivation.ExtendedPublicKeysMap
import com.tangem.operations.read.ReadWalletsListCommand
import com.tangem.operations.read.ReadWalletsListResponse
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ImportProductWalletTaskTest {

    private val mnemonic = mockk<Mnemonic>(relaxed = true)
    private val collectDerivations = mockk<CollectDerivationsUseCase>()
    private val ethPath = DerivationPath("m/44'/60'/0'/0/0")
    private val btcPath = DerivationPath("m/84'/0'/0'")
    private val walletKey = ByteArray(33) { 1 }
    private val queries = listOf(
        TokenQuery(BlockchainType.Ethereum, TokenType.Native),
        TokenQuery(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84)),
    )

    @Before
    fun setUp() {
        CryptoUtils.initCrypto()
        mockkConstructor(
            AttestationTask::class,
            CreateWalletsTask::class,
            ReadWalletsListCommand::class,
            StartPrimaryCardLinkingCommand::class,
            DeriveMultipleWalletPublicKeysTask::class,
        )
        every { collectDerivations(any(), any(), any()) } returns mapOf(
            walletKey.toMapKey() to listOf(ethPath, btcPath),
        )
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun run_missingPreflightCard_returnsMissingPreflightReadFailure() {
        val result = execute(sessionWith(card = null))

        assertTrue(result is CompletionResult.Failure)
        assertTrue((result as CompletionResult.Failure).error is TangemSdkError.MissingPreflightRead)
    }

    @Test
    fun run_excludedCard_returnsExcludedCard() {
        val card = mockCard(batchId = "DA88")

        val result = execute(sessionWith(card))

        assertEquals(ImportPrimaryCardResult.ExcludedCard, (result as CompletionResult.Success).data)
        verify(exactly = 0) { anyConstructed<AttestationTask>().run(any(), any()) }
    }

    @Test
    fun run_twinsCard_returnsUnsupportedTwinsCard() {
        val card = mockCard(cardId = "CB61000000000001")

        val result = execute(sessionWith(card))

        assertEquals(ImportPrimaryCardResult.UnsupportedTwinsCard, (result as CompletionResult.Success).data)
        verify(exactly = 0) { anyConstructed<AttestationTask>().run(any(), any()) }
    }

    @Test
    fun run_wallet1Card_returnsUnsupportedWallet1Card() {
        val card = mockCard(firmware = FirmwareVersion(4, 52), isKeysImportAllowed = false)

        val result = execute(sessionWith(card))

        val payload = (result as CompletionResult.Success).data as ImportPrimaryCardResult.UnsupportedWallet1Card
        assertSame(card, payload.card)
        assertEquals(ProductType.Wallet, payload.scanResponse.productType)
    }

    @Test
    fun run_firmware633WithoutKeysImport_returnsUnsupportedWallet1Card() {
        val card = mockCard(firmware = FirmwareVersion.Ed25519Slip0010Available, isKeysImportAllowed = false)

        val result = execute(sessionWith(card))

        assertTrue((result as CompletionResult.Success).data is ImportPrimaryCardResult.UnsupportedWallet1Card)
    }

    @Test
    fun run_nonEmptyCard_returnsCardNotEmpty() {
        val card = mockCard(wallets = listOf(mockWallet(EllipticCurve.Secp256k1)))

        val result = execute(sessionWith(card))

        assertEquals(ImportPrimaryCardResult.CardNotEmpty("AF990001"), (result as CompletionResult.Success).data)
    }

    @Test
    fun run_emptyCardWithBackupNotAllowed_returnsCardNotEmpty() {
        val card = mockCard(wallets = emptyList(), backupStatus = Card.BackupStatus.CardLinked(1))

        val result = execute(sessionWith(card))

        assertEquals(ImportPrimaryCardResult.CardNotEmpty("AF990001"), (result as CompletionResult.Success).data)
    }

    @Test
    fun run_cardWithoutBackupOrHdSupport_returnsExcludedCardWithoutCreatingWallets() {
        val cards = listOf(
            mockCard(isHDWalletAllowed = false),
            mockCard(isBackupAllowed = false),
            mockCard(backupStatus = null),
        )

        cards.forEach { card ->
            val result = execute(sessionWith(card))
            assertEquals(ImportPrimaryCardResult.ExcludedCard, (result as CompletionResult.Success).data)
        }
        verify(exactly = 0) { anyConstructed<AttestationTask>().run(any(), any()) }
        verify(exactly = 0) { anyConstructed<CreateWalletsTask>().run(any(), any()) }
    }

    @Test
    fun run_attestationOffline_returnsAttestationOfflineWithoutCreatingWallets() {
        val card = mockCard()
        val session = sessionWith(card)
        stubAttestation(
            CompletionResult.Success(
                attestation(Attestation.Status.VerifiedOffline),
            ),
        )

        val result = execute(session)

        assertEquals(ImportPrimaryCardResult.AttestationOffline, (result as CompletionResult.Success).data)
        val env = session.environment
        verify { env.encryptionMode = EncryptionMode.Strong }
        verify { env.encryptionKey = null }
        verify { anyConstructed<AttestationTask>().shouldKeepSessionOpened = false }
        verify(exactly = 0) { anyConstructed<CreateWalletsTask>().run(any(), any()) }
    }

    @Test
    fun run_attestationUserCancelled_propagatesFailureInsteadOfAttestationFailed() {
        val card = mockCard()
        stubAttestation(CompletionResult.Failure(TangemSdkError.UserCancelled()))

        val result = execute(sessionWith(card))

        val failure = result as? CompletionResult.Failure
        assertTrue(failure?.error is TangemSdkError.UserCancelled)
        verify(exactly = 0) { anyConstructed<CreateWalletsTask>().run(any(), any()) }
    }

    @Test
    fun run_attestationFailuresAndNonVerifiedStatuses_returnAttestationFailedWithoutCreatingWallets() {
        val card = mockCard()
        val outcomes = listOf(
            CompletionResult.Failure(TangemSdkError.CardVerificationFailed()),
            CompletionResult.Success(attestation(Attestation.Status.Failed)),
            CompletionResult.Success(attestation(Attestation.Status.Warning)),
            CompletionResult.Success(attestation(Attestation.Status.Skipped)),
        )

        outcomes.forEach { outcome ->
            stubAttestation(outcome)
            val result = execute(sessionWith(card))
            assertEquals(ImportPrimaryCardResult.AttestationFailed, (result as CompletionResult.Success).data)
        }
        verify(exactly = 0) { anyConstructed<CreateWalletsTask>().run(any(), any()) }
    }

    @Test
    fun run_readWalletsMissingMandatoryCurve_returnsCardNotEmpty() {
        val card = mockCard()
        stubAttestation(CompletionResult.Success(attestation(Attestation.Status.Verified)))
        stubCreateWalletsSuccess()
        val missingOne = Wallet2CardConfig.mandatoryCurves.dropLast(1).map(::mockWallet)
        stubReadWallets(CompletionResult.Success(ReadWalletsListResponse(card.cardId, missingOne)))

        val result = execute(sessionWith(card))

        assertEquals(ImportPrimaryCardResult.CardNotEmpty(card.cardId), (result as CompletionResult.Success).data)
        verify(exactly = 0) { anyConstructed<StartPrimaryCardLinkingCommand>().run(any(), any()) }
    }

    @Test
    fun run_readWalletsWithExtraCurve_returnsCardNotEmpty() {
        val card = mockCard()
        stubAttestation(CompletionResult.Success(attestation(Attestation.Status.Verified)))
        stubCreateWalletsSuccess()
        val extra = (Wallet2CardConfig.mandatoryCurves + EllipticCurve.Secp256r1).map(::mockWallet)
        stubReadWallets(CompletionResult.Success(ReadWalletsListResponse(card.cardId, extra)))

        val result = execute(sessionWith(card))

        assertEquals(ImportPrimaryCardResult.CardNotEmpty(card.cardId), (result as CompletionResult.Success).data)
    }

    @Test
    fun run_partialDerivation_returnsIncompleteDerivationWithPrimaryCard() {
        val card = mockCard()
        val primaryCard = mockk<PrimaryCard>(relaxed = true)
        stubHappyPathUntilDerive(card, primaryCard)
        val partialMap = ExtendedPublicKeysMap(mapOf(ethPath to extendedKey()))
        stubDerive(
            CompletionResult.Success(
                DerivationTaskResponse(mapOf(walletKey.toMapKey() to partialMap)),
            ),
        )

        val result = execute(sessionWith(card))

        val incomplete = (result as CompletionResult.Success).data as ImportPrimaryCardResult.IncompleteDerivation
        assertEquals(card.cardId, incomplete.cardId)
        assertSame(primaryCard, incomplete.partialResponse.primaryCard)
        assertEquals(1, incomplete.partialResponse.derivedKeys[walletKey.toMapKey()]?.size)
    }

    @Test
    fun run_derivationFailureAfterLinking_returnsIncompleteDerivationWithPrimaryCard() {
        val card = mockCard()
        val primaryCard = mockk<PrimaryCard>(relaxed = true)
        stubHappyPathUntilDerive(card, primaryCard)
        stubDerive(CompletionResult.Failure(TangemSdkError.TagLost()))

        val result = execute(sessionWith(card))

        val incomplete = (result as CompletionResult.Success).data as ImportPrimaryCardResult.IncompleteDerivation
        assertEquals(card.cardId, incomplete.cardId)
        assertSame(primaryCard, incomplete.partialResponse.primaryCard)
    }

    @Test
    fun run_validCardAndCompleteDerivation_returnsSuccess() {
        val card = mockCard()
        val primaryCard = mockk<PrimaryCard>(relaxed = true)
        stubHappyPathUntilDerive(card, primaryCard)
        val completeMap = ExtendedPublicKeysMap(mapOf(ethPath to extendedKey(), btcPath to extendedKey()))
        stubDerive(
            CompletionResult.Success(
                DerivationTaskResponse(mapOf(walletKey.toMapKey() to completeMap)),
            ),
        )

        val session = sessionWith(card)
        val result = execute(session)

        val success = (result as CompletionResult.Success).data as ImportPrimaryCardResult.Success
        assertSame(primaryCard, success.response.primaryCard)
        assertEquals(2, success.response.derivedKeys[walletKey.toMapKey()]?.size)
        verify { anyConstructed<AttestationTask>().shouldKeepSessionOpened = false }
        verify(exactly = 1) { session.resume(any()) }
    }

    private fun stubHappyPathUntilDerive(card: Card, primaryCard: PrimaryCard) {
        stubAttestation(CompletionResult.Success(attestation(Attestation.Status.Verified)))
        stubCreateWalletsSuccess()
        stubReadWallets(
            CompletionResult.Success(
                ReadWalletsListResponse(card.cardId, Wallet2CardConfig.mandatoryCurves.map(::mockWallet)),
            ),
        )
        every { anyConstructed<StartPrimaryCardLinkingCommand>().run(any(), any()) } answers {
            secondArg<CompletionCallback<PrimaryCard>>()(CompletionResult.Success(primaryCard))
        }
    }

    private fun stubAttestation(outcome: CompletionResult<Attestation>) {
        every { anyConstructed<AttestationTask>().run(any(), any()) } answers {
            secondArg<CompletionCallback<Attestation>>()(outcome)
        }
    }

    private fun stubCreateWalletsSuccess() {
        every { anyConstructed<CreateWalletsTask>().run(any(), any()) } answers {
            secondArg<CompletionCallback<CreateWalletsResponse>>()(
                CompletionResult.Success(CreateWalletsResponse(emptyList())),
            )
        }
    }

    private fun stubReadWallets(outcome: CompletionResult<ReadWalletsListResponse>) {
        every { anyConstructed<ReadWalletsListCommand>().run(any(), any()) } answers {
            secondArg<CompletionCallback<ReadWalletsListResponse>>()(outcome)
        }
    }

    private fun stubDerive(outcome: CompletionResult<DerivationTaskResponse>) {
        every { anyConstructed<DeriveMultipleWalletPublicKeysTask>().run(any(), any()) } answers {
            secondArg<CompletionCallback<DerivationTaskResponse>>()(outcome)
        }
    }

    private fun execute(session: CardSession): CompletionResult<ImportPrimaryCardResult> {
        var result: CompletionResult<ImportPrimaryCardResult>? = null
        ImportProductWalletTask(
            mnemonic = mnemonic,
            passphrase = "",
            blockchainsToDerive = queries,
            collectDerivationsUseCase = collectDerivations,
        ).run(session) { result = it }
        return requireNotNull(result)
    }

    private fun sessionWith(card: Card?): CardSession {
        val env = mockk<SessionEnvironment>(relaxed = true) {
            every { this@mockk.card } returns card
            every { secureStorage } returns InMemoryStorage()
            every { walletData } returns null
        }
        return mockk(relaxed = true) {
            every { environment } returns env
        }
    }

    private fun mockCard(
        cardId: String = "AF990001",
        batchId: String = "AF99",
        issuerName: String = "TANGEM AG",
        firmware: FirmwareVersion = FirmwareVersion.Ed25519Slip0010Available,
        isKeysImportAllowed: Boolean = true,
        isHDWalletAllowed: Boolean = true,
        isBackupAllowed: Boolean = true,
        wallets: List<CardWallet> = emptyList(),
        backupStatus: Card.BackupStatus? = Card.BackupStatus.NoBackup,
    ): Card = mockk(relaxed = true) {
        every { this@mockk.cardId } returns cardId
        every { this@mockk.batchId } returns batchId
        every { issuer.name } returns issuerName
        every { firmwareVersion } returns firmware
        every { settings.isKeysImportAllowed } returns isKeysImportAllowed
        every { settings.isHDWalletAllowed } returns isHDWalletAllowed
        every { settings.isBackupAllowed } returns isBackupAllowed
        every { this@mockk.wallets } returns wallets
        every { this@mockk.backupStatus } returns backupStatus
    }

    private fun mockWallet(curve: EllipticCurve): CardWallet = mockk(relaxed = true) {
        every { this@mockk.curve } returns curve
        every { publicKey } returns walletKey
    }

    private fun attestation(status: Attestation.Status): Attestation = Attestation(
        cardKeyAttestation = status,
        walletKeysAttestation = Attestation.Status.Skipped,
        firmwareAttestation = Attestation.Status.Skipped,
        cardUniquenessAttestation = Attestation.Status.Skipped,
    )

    private fun extendedKey() = ExtendedPublicKey(ByteArray(33) { 2 }, ByteArray(32) { 3 }, 0, ByteArray(4), 0L)
}
