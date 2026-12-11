package cash.p.terminal.modules.configuredtoken

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.RestoreSettings
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.PirateContracts
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class ConfiguredTokenInfoViewModelTest {

    private val account = mockk<Account>()
    private val accountManager = mockk<IAccountManager> { every { activeAccount } returns account }
    private val restoreSettingsManager = mockk<RestoreSettingsManager> {
        every { settings(account, any()) } returns settings(height = null)
    }
    private val marketKit = mockk<MarketKitWrapper> {
        every { blockchain(BlockchainType.BinanceSmartChain.uid) } returns
            Blockchain(BlockchainType.BinanceSmartChain, "BNB Smart Chain", "https://bscscan.com/token/\$ref")
        every { blockchain(BlockchainType.Ton.uid) } returns Blockchain(BlockchainType.Ton, "TON", null)
    }

    private val mweb = token("litecoin", BlockchainType.Litecoin, TokenType.Mweb)
    private val pirateCash = token("piratecash", BlockchainType.PirateCash, TokenType.Native)

    @Test
    fun load_mwebAndZcashRows_showBirthdayHeight() = runTest {
        every { restoreSettingsManager.settings(account, BlockchainType.Litecoin) } returns settings(2850624)
        every { restoreSettingsManager.settings(account, BlockchainType.Zcash) } returns settings(3100000)
        val zcash = token(
            "zcash",
            BlockchainType.Zcash,
            TokenType.AddressSpecTyped(TokenType.AddressSpecType.Transparent)
        )

        assertEquals(2850624, loadedDetails(viewModel(mweb)).birthdayHeight)
        assertEquals(3100000, loadedDetails(viewModel(zcash)).birthdayHeight)
    }

    @Test
    fun load_otherLitecoinRow_hidesBirthdayHeight() = runTest {
        every { restoreSettingsManager.settings(account, BlockchainType.Litecoin) } returns settings(2850624)
        val bip84 = token("litecoin", BlockchainType.Litecoin, TokenType.Derived(TokenType.Derivation.Bip84))

        assertNull(loadedDetails(viewModel(bip84)).birthdayHeight)
    }

    @Test
    fun load_heightSavedAfterFirstOpening_showsItOnNextOpening() = runTest {
        val viewModel = viewModel(mweb)
        assertNull(loadedDetails(viewModel).birthdayHeight)

        every { restoreSettingsManager.settings(account, BlockchainType.Litecoin) } returns settings(2850624)

        assertEquals(2850624, loadedDetails(viewModel).birthdayHeight)
    }

    @Test
    fun load_nativePirateCashRow_linksBothContractsToExplorers() = runTest {
        val expected = mapOf(
            PirateContracts.PIRATE_CONTRACT to "https://bscscan.com/token/${PirateContracts.PIRATE_CONTRACT}",
            PirateContracts.PIRATE_JETTON_ADDRESS to "https://tonviewer.com/${PirateContracts.PIRATE_JETTON_ADDRESS}",
        )

        assertEquals(expected, loadedDetails(viewModel(pirateCash)).explorerUrls)
    }

    @Test
    fun load_blockchainMissingInCatalogue_omitsItsLink() = runTest {
        every { marketKit.blockchain(BlockchainType.BinanceSmartChain.uid) } returns null

        assertEquals(
            setOf(PirateContracts.PIRATE_JETTON_ADDRESS),
            loadedDetails(viewModel(pirateCash)).explorerUrls.keys
        )
    }

    @Test
    fun uiState_wrappedZcash_keepsContract() = runTest {
        val wrapped = token("zcash", BlockchainType.BinanceSmartChain, TokenType.Eip20("0xzec"))

        val info = assertIs<ConfiguredTokenInfoType.Contract>(viewModel(wrapped).uiState.tokenInfoType)
        assertEquals("0xzec", info.reference)
    }

    private suspend fun loadedDetails(viewModel: ConfiguredTokenInfoViewModel): TokenGuideDetails {
        viewModel.load()
        return assertIs<ConfiguredTokenInfoType.Guide>(viewModel.uiState.tokenInfoType).details
    }

    private fun TestScope.viewModel(token: Token) = ConfiguredTokenInfoViewModel(
        token = token,
        getTokenGuideDetails = GetTokenGuideDetailsUseCase(
            accountManager = accountManager,
            restoreSettingsManager = restoreSettingsManager,
            marketKit = marketKit,
            dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler), backgroundScope),
        ),
    )

    private fun settings(height: Long?) = RestoreSettings().apply { height?.let { birthdayHeight = it } }
}
