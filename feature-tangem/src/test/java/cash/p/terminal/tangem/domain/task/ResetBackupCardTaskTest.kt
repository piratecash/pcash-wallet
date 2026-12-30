package cash.p.terminal.tangem.domain.task

import com.tangem.common.CompletionResult
import com.tangem.common.SuccessResponse
import com.tangem.common.card.Card
import com.tangem.common.card.CardWallet
import com.tangem.common.card.FirmwareVersion
import com.tangem.common.core.CardSession
import com.tangem.common.core.CompletionCallback
import com.tangem.common.core.SessionEnvironment
import com.tangem.common.core.TangemSdkError
import com.tangem.operations.backup.ResetBackupCommand
import com.tangem.operations.backup.ResetBackupResponse
import com.tangem.operations.read.ReadCommand
import com.tangem.operations.read.ReadResponse
import com.tangem.operations.read.ReadWalletsListCommand
import com.tangem.operations.read.ReadWalletsListResponse
import com.tangem.operations.wallet.PurgeWalletCommand
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ResetBackupCardTaskTest {

    private val expectedKey = byteArrayOf(0x01, 0x0A, 0x0B)
    private val foreignKey = byteArrayOf(0x09, 0x0F, 0x0E)

    private lateinit var cardOnReader: Card

    @Before
    fun setUp() {
        mockkConstructor(
            ReadCommand::class,
            ReadWalletsListCommand::class,
            PurgeWalletCommand::class,
            ResetBackupCommand::class,
        )
        every { anyConstructed<ReadCommand>().run(any(), any()) } answers {
            secondArg<CompletionCallback<ReadResponse>>()(CompletionResult.Success(ReadResponse(cardOnReader, null)))
        }
        every { anyConstructed<ReadWalletsListCommand>().run(any(), any()) } answers {
            secondArg<CompletionCallback<ReadWalletsListResponse>>()(CompletionResult.Success(mockk()))
        }
        every { anyConstructed<PurgeWalletCommand>().run(any(), any()) } answers {
            cardOnReader = mockCard(cardOnReader.wallets.dropLast(1))
            secondArg<CompletionCallback<SuccessResponse>>()(CompletionResult.Success(mockk()))
        }
        every { anyConstructed<ResetBackupCommand>().run(any(), any()) } answers {
            secondArg<CompletionCallback<ResetBackupResponse>>()(CompletionResult.Success(mockk()))
        }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun run_expectedKeyInAnotherArray_resetsCard() {
        val result = resetCardWith(expectedKey.copyOf())

        assertCardReset(result, purgedWallets = 1)
    }

    @Test
    fun run_expectedKeyBetweenOthers_resetsCard() {
        val result = resetCardWith(foreignKey, expectedKey.copyOf(), foreignKey.reversedArray())

        assertCardReset(result, purgedWallets = 3)
    }

    @Test
    fun run_foreignCard_returnsWalletNotFoundWithoutReset() {
        val result = resetCardWith(foreignKey, foreignKey.reversedArray())

        assertRejectedWithoutReset(result)
    }

    @Test
    fun run_cardWithoutWallets_returnsWalletNotFoundWithoutReset() {
        val result = resetCardWith()

        assertRejectedWithoutReset(result)
    }

    private fun assertCardReset(result: CompletionResult<Pair<ByteArray?, Boolean>>, purgedWallets: Int) {
        assertTrue(assertIs<CompletionResult.Success<Pair<ByteArray?, Boolean>>>(result).data.second)
        verify(exactly = purgedWallets) { anyConstructed<PurgeWalletCommand>().run(any(), any()) }
        verify(exactly = 1) { anyConstructed<ResetBackupCommand>().run(any(), any()) }
    }

    private fun assertRejectedWithoutReset(result: CompletionResult<Pair<ByteArray?, Boolean>>) {
        assertIs<TangemSdkError.WalletNotFound>(assertIs<CompletionResult.Failure<*>>(result).error)
        verify(exactly = 0) { anyConstructed<PurgeWalletCommand>().run(any(), any()) }
        verify(exactly = 0) { anyConstructed<ResetBackupCommand>().run(any(), any()) }
    }

    private fun resetCardWith(vararg walletKeys: ByteArray): CompletionResult<Pair<ByteArray?, Boolean>> {
        cardOnReader = mockCard(
            walletKeys.map { key -> mockk<CardWallet> { every { publicKey } returns key } }
        )
        val env = mockk<SessionEnvironment>(relaxed = true) {
            every { card } answers { cardOnReader }
            every { config.handleErrors } returns true
        }
        val session = mockk<CardSession>(relaxed = true) {
            every { environment } returns env
        }
        var result: CompletionResult<Pair<ByteArray?, Boolean>>? = null
        ResetBackupCardTask(expectedKey).run(session) { result = it }
        return requireNotNull(result)
    }

    private fun mockCard(cardWallets: List<CardWallet>): Card = mockk {
        every { firmwareVersion } returns FirmwareVersion.Ed25519Slip0010Available
        every { wallets } returns cardWallets
        every { backupStatus } returns Card.BackupStatus.Active(cardsCount = 1)
    }
}
