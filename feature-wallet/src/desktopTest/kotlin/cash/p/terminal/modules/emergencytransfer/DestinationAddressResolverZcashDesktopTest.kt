package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.adapters.zcash.ZcashAddressDeriver
import cash.p.terminal.core.providers.ZcashFallbackAddressProvider
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IWalletStorage
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Test

/** Zcash receivers come from the native SDK, which only the desktop test target loads. */
class DestinationAddressResolverZcashDesktopTest {

    private val resolver = DestinationAddressResolver(
        walletStorage = mockk<IWalletStorage> { coEvery { wallets(any()) } returns emptyList() },
        walletFactory = WalletFactory(mockk(relaxed = true)),
        evmSignerFactory = mockk(),
        kitManagerAddresses = mockk(),
        fallbackAddressProvider = ZcashFallbackAddressProvider(ZcashAddressDeriver()),
        beamSessionOwner = mockk(),
        dispatcherProvider = TestDispatcherProvider(Dispatchers.IO, TestScope()),
    )
    private val account = Account(
        id = "zcash",
        name = "Account",
        type = AccountType.Mnemonic(ECC_PHRASE.split(" "), "", MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
    )

    @Test
    fun resolve_zcashEachReceiver_matchesEccSdkVector() = runBlocking {
        mapOf(
            AddressSpecType.Unified to ECC_UNIFIED,
            AddressSpecType.Shielded to ECC_SAPLING,
            AddressSpecType.Transparent to ECC_TRANSPARENT,
        ).forEach { (spec, expected) ->
            assertEquals(expected, resolver.resolve(account, zcash(TokenType.AddressSpecTyped(spec))))
        }
    }

    private fun zcash(type: TokenType) = Token(
        coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
        blockchain = Blockchain(BlockchainType.Zcash, "Zcash", null),
        type = type,
        decimals = 8,
    )

    // ECC SDK regression vector, pinned in ZcashAddressDerivationTest and zcash-sdk-kmp; holds no funds.
    private companion object {
        const val ECC_PHRASE =
            "deputy visa gentle among clean scout farm drive comfort patch skin salt ranch cool ramp" +
                " warrior drink narrow normal lunch behind salt deal person"

        const val ECC_UNIFIED =
            "u1t23erzgkn7c6c2jn66rspl4m45lg8rn3f7mn7le4yxk7693wr7sgx472jn95s00x8kx3hct5ej4tf76k59dfhsd8" +
                "09t7mzt9ldzw8f5083fw4xqvxfshl9u7ed2wyv6ypmzny0px0nvszslr5kr7fgk2zgfnlycddzqak4adsqjdzp76y7" +
                "fl0k4ygamjr43t6rpxsf6xql8g20rdk0h"
        const val ECC_SAPLING = "zs1yc4sgtfwwzz6xfsy2xsradzr6m4aypgxhfw2vcn3hatrh5ryqsr08sgpemlg39vdh9kfupx20py"
        const val ECC_TRANSPARENT = "t1WksXp7ci6XkPNkEHNkFfzQXbRpBCQw7kW"
    }
}
