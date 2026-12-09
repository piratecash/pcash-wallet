package cash.p.terminal.modules.receive.viewmodels

import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.FullCoin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException
import cash.p.terminal.wallet.policy.PlatformChainSupport
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.test.runTest
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NetworkSelectViewModelTest {

    private val walletUseCase = mockk<WalletUseCase> {
        every { getWallet(any<Token>()) } returns null
    }
    private val account = mockk<Account>(relaxed = true) {
        every { type } returns AccountType.Mnemonic(listOf("word"), "", MnemonicScheme.Standard)
    }
    private val coin = Coin(uid = "ethereum", name = "Ethereum", code = "ETH")
    private val token = Token(
        coin = coin,
        blockchain = Blockchain(type = BlockchainType.Ethereum, name = "Ethereum", eip3091url = null),
        type = TokenType.Native,
        decimals = 18,
    )

    @Before
    fun setUp() {
        startKoin {
            modules(module {
                single { walletUseCase }
                single<PlatformChainSupport> { mockk(relaxed = true) }
            })
        }
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } answers { firstArg<StringResource>().key }
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkObject(Translator)
    }

    @Test
    fun getOrCreateWallet_trezorClaimedByOtherApp_showsBusyTextAndReturnsNull() = runTest {
        coEvery { walletUseCase.createWalletIfNotExists(token) } throws
            DesktopUsbSetupException(DesktopUsbSetupException.Problem.ClaimedByOtherApp, IllegalStateException())
        val viewModel = NetworkSelectViewModel(account, FullCoin(coin, listOf(token)), mockk<IAdapterManager>())

        val wallet = viewModel.getOrCreateWallet(token)

        assertNull(wallet)
        assertEquals("trezor_usb_claimed_by_other_app", viewModel.errorEvent?.message)
    }
}
