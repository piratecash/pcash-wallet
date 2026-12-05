package cash.p.terminal.core.usecase

import cash.p.terminal.core.managers.nativeWallet
import cash.p.terminal.core.managers.withStubbedMoneroNative
import com.m2049r.xmrwallet.model.Wallet
import com.m2049r.xmrwallet.model.WalletManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MoneroWalletUseCaseRestoreTest {
    private val walletsRoot: File = Files.createTempDirectory("monero-restore").toFile()
    private val storage = mockk<MoneroWalletStorage> {
        every { walletsRoot() } returns walletsRoot
        every { newWalletPassword() } returns "password"
    }
    private val serviceProvider = mockk<MoneroWalletServiceProvider> {
        every { service } returns mockk(relaxed = true)
    }
    private val useCase = MoneroWalletUseCase(serviceProvider, GenerateMoneroWalletUseCase(storage), storage)
    private val recovered = nativeWallet()
    private val cacheExistedAtClose = mutableListOf<Boolean>()

    @AfterTest
    fun tearDown() {
        unmockkStatic(WalletManager::class)
        walletsRoot.deleteRecursively()
    }

    @Test
    fun restore_recoverySucceeds_closesWalletBeforeDeletingCache() = runTest {
        recoverWallet(statusOk = true, closed = true)

        assertNotNull(useCase.restore(WORDS, HEIGHT, walletInnerNameExisting = WALLET_NAME))

        verifyOrder {
            recovered.status
            recovered.close()
        }
        assertEquals(listOf(true), cacheExistedAtClose)
        assertFalse(cacheFile().exists())
    }

    @Test
    fun restore_recoveryFails_closesWalletAndReturnsNull() = runTest {
        recoverWallet(statusOk = false, closed = true)

        assertNull(useCase.restore(WORDS, HEIGHT, walletInnerNameExisting = WALLET_NAME))

        verify(exactly = 1) { recovered.close() }
        assertEquals(listOf(true), cacheExistedAtClose)
        assertFalse(cacheFile().exists())
    }

    @Test
    fun restore_closeRefused_returnsAccountAndDeletesCache() = runTest {
        recoverWallet(statusOk = true, closed = false)

        assertNotNull(useCase.restore(WORDS, HEIGHT, walletInnerNameExisting = WALLET_NAME))

        assertFalse(cacheFile().exists())
    }

    private fun recoverWallet(statusOk: Boolean, closed: Boolean) {
        every { recovered.status } returns mockk<Wallet.Status> {
            every { isOk } returns statusOk
            every { errorString } returns "recovery failed"
        }
        every { recovered.close() } answers {
            cacheExistedAtClose += cacheFile().exists()
            closed
        }
        // Creating the mock runs WalletManager's static initializer, which loads the native library.
        withStubbedMoneroNative {
            val manager = mockk<WalletManager> {
                every { recoveryWallet(any(), any(), any(), any(), any()) } answers {
                    // The native recovery stores the cache next to the keys file.
                    firstArg<File>().createNewFile()
                    recovered
                }
            }
            mockkStatic(WalletManager::class)
            every { WalletManager.getInstance() } returns manager
        }
    }

    private fun cacheFile() = File(walletsRoot, WALLET_NAME)

    private companion object {
        const val WALLET_NAME = "wallet_restore_test"
        const val HEIGHT = 3_000_000L
        val WORDS = List(25) { "word$it" }
    }
}
