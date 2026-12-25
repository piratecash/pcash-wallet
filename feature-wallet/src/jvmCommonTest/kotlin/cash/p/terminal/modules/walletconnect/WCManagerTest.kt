package cash.p.terminal.modules.walletconnect

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.walletconnect.handler.IWCHandler
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class WCManagerTest {

    private val dispatcher = StandardTestDispatcher()
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val hardwareCardVerificationManager = mockk<HardwareCardVerificationManager>(relaxed = true) {
        every { isActiveAccountLocked } returns false
    }
    private val manager = createManager(WalletConnectAvailability(available = true))

    private fun createManager(availability: WalletConnectAvailability) = WCManager(
        accountManager = accountManager,
        dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
        hardwareCardVerificationManager = hardwareCardVerificationManager,
        evmBlockchainManager = mockk(relaxed = true),
        availability = availability,
    )

    @Before
    fun setUp() {
        mockkObject(WalletKit)
        // WalletKit methods may be @JvmStatic, which mockkObject does not intercept.
        mockkStatic(WalletKit::class)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun getActionForRequest_handlerThrows_returnsNull() {
        val handler = mockk<IWCHandler> {
            every { chainNamespace } returns CHAIN_NAMESPACE
            every { getAction(any()) } throws IllegalStateException("kit unavailable")
        }
        manager.addWcHandler(handler)

        assertNull(manager.getActionForRequest(wcRequest(sessionRequest())))
    }

    @Test
    fun getRequestVerifyAlert_sdkThrows_returnsNull() = runTest(dispatcher) {
        every { WalletKit.getVerifyContext(REQUEST_ID) } throws IllegalStateException("not initialized")

        assertNull(manager.getRequestVerifyAlert(REQUEST_ID))
    }

    @Test
    fun getRequestVerifyAlert_noContext_returnsNull() = runTest(dispatcher) {
        every { WalletKit.getVerifyContext(REQUEST_ID) } returns null

        assertNull(manager.getRequestVerifyAlert(REQUEST_ID))
    }

    @Test
    fun getRequestVerifyAlert_siteCheckedLater_waitsForTheResult() = runTest(dispatcher) {
        every { WalletKit.getVerifyContext(REQUEST_ID) } returnsMany
            listOf(null, null, verifyContext(Wallet.Model.Validation.INVALID))

        assertEquals(WCVerifyAlert.Impersonation(ORIGIN), manager.getRequestVerifyAlert(REQUEST_ID))
    }

    @Test
    fun getRequestVerifyAlert_invalidOrigin_returnsImpersonation() = runTest(dispatcher) {
        every { WalletKit.getVerifyContext(REQUEST_ID) } returns verifyContext(Wallet.Model.Validation.INVALID)

        assertEquals(WCVerifyAlert.Impersonation(ORIGIN), manager.getRequestVerifyAlert(REQUEST_ID))
    }

    @Test
    fun getRequestVerifyAlert_unknownOrigin_returnsNull() = runTest(dispatcher) {
        every { WalletKit.getVerifyContext(REQUEST_ID) } returns verifyContext(Wallet.Model.Validation.UNKNOWN)

        assertNull(manager.getRequestVerifyAlert(REQUEST_ID))
    }

    @Test
    fun getWalletConnectSupportState_noActiveAccount_returnsNoActiveAccount() {
        every { accountManager.activeAccount } returns null

        assertEquals(
            SupportState.NotSupportedDueToNoActiveAccount,
            manager.getWalletConnectSupportState(),
        )
    }

    @Test
    fun getWalletConnectSupportState_lockedHardwareCard_returnsLockedState() {
        every { accountManager.activeAccount } returns hardwareCardAccount()
        every { hardwareCardVerificationManager.isActiveAccountLocked } returns true

        assertEquals(
            SupportState.NotSupportedDueToLockedHardwareCard,
            manager.getWalletConnectSupportState(),
        )
    }

    @Test
    fun getWalletConnectSupportState_sdkNotInitialized_isUnavailableWhateverTheAccount() {
        val availability = WalletConnectAvailability(available = false)
        val manager = createManager(availability)

        every { hardwareCardVerificationManager.isActiveAccountLocked } returns true
        listOf(null, hardwareCardAccount()).forEach { account ->
            every { accountManager.activeAccount } returns account
            assertEquals(SupportState.Unavailable, manager.getWalletConnectSupportState())
        }

        availability.onInitialized()
        assertEquals(SupportState.NotSupportedDueToLockedHardwareCard, manager.getWalletConnectSupportState())
    }

    private fun hardwareCardAccount() = Account(
        id = "hw-1",
        name = "Tangem",
        type = AccountType.HardwareCard(
            cardId = "card-1",
            backupCardsCount = 1,
            walletPublicKey = "02ab",
            signedHashes = 0,
        ),
        origin = AccountOrigin.Created,
        level = 0,
    )

    private fun verifyContext(validation: Wallet.Model.Validation) = Wallet.Model.VerifyContext(
        id = REQUEST_ID,
        origin = ORIGIN,
        validation = validation,
        verifyUrl = "",
        isScam = false,
    )

    private fun sessionRequest() = Wallet.Model.SessionRequest(
        topic = "topic",
        chainId = "$CHAIN_NAMESPACE:pubnet",
        peerMetaData = null,
        request = Wallet.Model.SessionRequest.JSONRPCRequest(
            id = 1L,
            method = "stellar_signXDR",
            params = "{}",
        ),
    )

    private companion object {
        const val CHAIN_NAMESPACE = "stellar"
        const val REQUEST_ID = 7L
        const val ORIGIN = "https://evil.example"
    }
}
