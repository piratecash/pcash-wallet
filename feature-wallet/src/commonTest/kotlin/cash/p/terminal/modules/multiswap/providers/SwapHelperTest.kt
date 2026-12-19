package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.EvmSignerFactory
import cash.p.terminal.core.managers.ThorchainKitManagers
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.modules.emergencytransfer.DestinationAddressResolver
import cash.p.terminal.modules.emergencytransfer.KitManagerAddresses
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.ethereumkit.models.Address
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigDecimal
import kotlin.test.assertFailsWith
import cash.p.terminal.wallet.MnemonicScheme

class SwapHelperTest {

    private val dispatcher = StandardTestDispatcher()
    private val thorchainKitManagers = mockk<ThorchainKitManagers>()
    private val evmSignerFactory = mockk<EvmSignerFactory>()
    private val runeToken = Token(
        coin = Coin(uid = "thorchain", name = "THORChain", code = "RUNE"),
        blockchain = Blockchain(BlockchainType.Thorchain, "THORChain", null),
        type = TokenType.Native,
        decimals = 8,
    )
    private val ethToken = Token(
        coin = Coin(uid = "ethereum", name = "Ethereum", code = "ETH"),
        blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null),
        type = TokenType.Native,
        decimals = 18,
    )

    @After
    fun tearDown() {
        unmockkAll()
        stopKoin()
    }

    @Test
    fun requiredInput_amountInMaxPresent_returnsMaximum() {
        assertEquals(
            BigDecimal("1.2"),
            requiredInput(BigDecimal.ONE, BigDecimal("1.2")),
        )
    }

    @Test
    fun insufficientAllowanceCaution_allowanceBelowRequiredInput_returnsTypedCaution() {
        assertTrue(
            insufficientAllowanceCaution(
                allowance = BigDecimal.ONE,
                requiredInput = BigDecimal("1.2"),
            ) is InsufficientAllowanceCaution
        )
    }

    @Test
    fun insufficientAllowanceCaution_allowanceCoversRequiredInput_returnsNull() {
        assertNull(
            insufficientAllowanceCaution(
                allowance = BigDecimal("1.2"),
                requiredInput = BigDecimal("1.2"),
            )
        )
    }

    @Test
    fun getReceiveAddressForToken_thorchainWithoutWalletMnemonic_returnsKitAddress() = runTest(dispatcher) {
        val account = account(AccountType.Mnemonic(List(11) { "abandon" } + "about", "", MnemonicScheme.Standard))
        mockActiveAccount(account)
        coEvery { thorchainKitManagers.forType(BlockchainType.Thorchain).getAddress(account) } returns THOR_ADDRESS

        assertEquals(THOR_ADDRESS, SwapHelper.getReceiveAddressForToken(runeToken))
    }

    @Test
    fun getReceiveAddressForToken_thorchainWithoutWalletLedger_returnsKitAddress() = runTest(dispatcher) {
        val account = account(AccountType.LedgerDevice("ledger-id", "nanoSP", "wallet-key"))
        mockActiveAccount(account)
        coEvery { thorchainKitManagers.forType(BlockchainType.Thorchain).getAddress(account) } returns THOR_ADDRESS

        assertEquals(THOR_ADDRESS, SwapHelper.getReceiveAddressForToken(runeToken))
    }

    @Test
    fun getReceiveAddressForToken_thorchainWithoutWalletNonMnemonic_throwsNoDestinationAddress() = runTest(dispatcher) {
        mockActiveAccount(account(AccountType.EvmAddress("0x1111111111111111111111111111111111111111")))

        assertFailsWith<SwapError.NoDestinationAddress> { SwapHelper.getReceiveAddressForToken(runeToken) }
    }

    @Test
    fun getReceiveAddressForToken_evmWithoutAdapterHardwareAccount_throwsNoDestinationAddress() = runTest(dispatcher) {
        val account = account(AccountType.LedgerDevice("ledger-id", "nanoSP", "wallet-key"))
        mockActiveAccount(account)
        coEvery {
            evmSignerFactory.resolveAddress(account, BlockchainType.Ethereum, any())
        } returns Address(EVM_ADDRESS)
        // The shared resolver does give the hardware account an address: only the swap refuses it.
        assertEquals(EVM_ADDRESS, getKoinInstance<DestinationAddressResolver>().resolve(account, ethToken))

        assertFailsWith<SwapError.NoDestinationAddress> { SwapHelper.getReceiveAddressForToken(ethToken) }
    }

    private fun mockActiveAccount(account: Account) {
        startKoin {
            modules(module {
                single { thorchainKitManagers }
                single<IAdapterManager> {
                    mockk { every { getAdapterForToken<IReceiveAdapter>(any()) } returns null }
                }
                single<IAccountManager> { mockk { every { activeAccount } returns account } }
                single {
                    DestinationAddressResolver(
                        walletStorage = mockk { coEvery { wallets(any()) } returns emptyList() },
                        walletFactory = WalletFactory(mockk(relaxed = true)),
                        evmSignerFactory = evmSignerFactory,
                        kitManagerAddresses = KitManagerAddresses(mockk(), mockk(), mockk(), thorchainKitManagers),
                        fallbackAddressProvider = mockk(),
                        beamSessionOwner = mockk(),
                        dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
                    )
                }
            })
        }
    }

    private fun account(type: AccountType) = Account(
        id = "account-id",
        name = "Account",
        type = type,
        origin = AccountOrigin.Created,
        level = 0,
    )

    private companion object {
        init {
            // Address.eip55 needs ETH-KECCAK-256, which EthereumKit registers at runtime.
            EthereumKit.init()
        }

        const val THOR_ADDRESS = "thor166n4w5039meulfa3p6ydg60ve6ueac7tlt0jws"
        const val EVM_ADDRESS = "0x1111111111111111111111111111111111111111"
    }
}
