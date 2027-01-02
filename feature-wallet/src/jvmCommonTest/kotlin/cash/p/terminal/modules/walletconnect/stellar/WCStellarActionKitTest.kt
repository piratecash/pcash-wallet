package cash.p.terminal.modules.walletconnect.stellar

import cash.p.terminal.core.ISendMemoAdapter
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.StellarKitManager
import cash.p.terminal.core.managers.StellarKitWrapper
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError
import cash.p.terminal.modules.walletconnect.request.AbstractWCAction
import cash.p.terminal.modules.walletconnect.request.WCRequestPayload
import cash.p.terminal.modules.walletconnect.wcRequest
import cash.p.terminal.modules.walletconnect.wcSessionRequest
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.stellarkit.StellarKit
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.koin.dsl.module
import org.koin.test.KoinTestRule

class WCStellarActionKitTest : WCStellarTxTestBase() {

    private val account = mockk<Account>(relaxed = true)
    private val sessionManager = mockk<WCSessionManager>(relaxed = true)
    private val taken = mutableListOf<Account>()
    private val kitManager = mockk<StellarKitManager> {
        coEvery { getStellarKitWrapper(any()) } answers {
            taken += firstArg<Account>()
            StellarKitWrapper(stellarKit)
        }
        coEvery { unlink(any()) } answers { check(taken.remove(firstArg())) }
    }
    private val stellarKit = mockk<StellarKit>(relaxed = true) { every { sendFee } returns BigDecimal.ONE }
    private val payload = transaction(nativePayment()).let {
        WCRequestPayload.StellarTransaction(it.toEnvelopeXdrBase64(), it)
    }

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(module {
            single { kitManager }
            single { mockk<IAccountManager>(relaxed = true) { every { activeAccount } returns account } }
            single { sessionManager }
            single { mockk<WalletUseCase>(relaxed = true) }
            single {
                mockk<IAdapterManager>(relaxed = true) {
                    every { getAdjustedBalanceData(any()) } returns null
                    coEvery { awaitAdapterForWallet<ISendMemoAdapter>(any(), any()) } returns
                        mockk { every { maxSpendableBalance } returns BigDecimal.TEN }
                }
            }
            single {
                mockk<MarketKitWrapper>(relaxed = true) {
                    every { token(any()) } returns mockk<Token>(relaxed = true)
                    every { coinPrice(any(), any()) } returns null
                }
            }
            single { mockk<CurrencyManager> { every { baseCurrency } returns Currency("USD", "$", 2) } }
            single { mockk<IAppNumberFormatter>(relaxed = true) }
            single { mockk<LocallyCreatedTransactionRepository>(relaxed = true) }
            single { mockk<OfflineOperationGate>(relaxed = true) }
            single { mockk<PendingTransactionRegistrar>(relaxed = true) }
        })
    }

    @Test
    fun release_signXdr_returnsTheKitItTook() = runTest {
        assertReleasesItsKit(WCActionStellarSignXdr(payload, "dApp", null, account, kitManager))
    }

    @Test
    fun release_signAndSubmitXdr_returnsTheKitItTook() = runTest {
        assertReleasesItsKit(submitAction())
    }

    @Test
    fun performAction_requestExpiresDuringSigning_throwsInsteadOfReportingSuccess() = runTest {
        every { sessionManager.ensureRequestValid(any()) } throws RequestDataError.RequestExpired
        coEvery { stellarKit.sendTransaction(any(), any()) } answers {
            secondArg<() -> Unit>().invoke()
            mockk(relaxed = true)
        }
        val action = submitAction()
        action.start(backgroundScope)
        runCurrent()

        assertFailsWith<RequestDataError.RequestExpired> { action.performAction() }
    }

    private fun submitAction() = WCHandlerStellar(kitManager, koinRule.koin.get(), koinRule.koin.get()).getAction(
        wcRequest(wcSessionRequest(method = "stellar_signAndSubmitXDR"), account.id, payload)
    )

    private suspend fun assertReleasesItsKit(action: AbstractWCAction) {
        assertEquals(listOf(account), taken)

        action.release()

        assertEquals(emptyList(), taken)
        coVerify(exactly = 1) { kitManager.unlink(account) }
    }
}
