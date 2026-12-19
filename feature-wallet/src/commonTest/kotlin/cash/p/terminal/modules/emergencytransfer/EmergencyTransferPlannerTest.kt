package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.INativeBalanceProvider
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.tokenQueryId
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.math.BigDecimal
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

internal class EmergencyTransferPlannerTest : EmergencyTransferPlannerTestBase() {
    @Test
    fun plan_zeroBalanceSynced_excludesWallet() = runTest(dispatcher) {
        balance("0", AdapterState.Synced)

        assertEquals(emptyList<PlannedAsset>(), planner().planAll(source, destination, FeeLevel.Normal))
    }

    @Test
    fun plan_zeroBalanceStillSyncing_includesWallet() = runTest(dispatcher) {
        balance("0", AdapterState.Syncing())

        assertEquals(1, planner().planAll(source, destination, FeeLevel.Normal).size)
    }

    @Test
    fun plan_noSender_skipsUnsupported() = runTest(dispatcher) {
        balance("1", AdapterState.Synced)

        val asset = planner(senders = emptyList()).planAll(source, destination, FeeLevel.Normal).single()

        assertEquals(AssetState.Skipped(SkipReason.Unsupported), asset.state)
    }

    @Test
    fun plan_destinationAddressUnavailable_skipsRetriablyWithoutQuote() = runTest(dispatcher) {
        balance("1", AdapterState.Synced)
        coEvery { resolver.destination(destination, any(), any()) } returns DestinationUnavailable

        val asset = planner().planAll(source, destination, FeeLevel.Normal).single()

        assertEquals(AssetState.Skipped(SkipReason.AddressUnavailable), asset.state)
        coVerify(exactly = 0) { sender.quote(any(), any(), any(), any()) }
    }

    @Test
    fun plan_destinationAddressEqualsSource_skipsSameAddressWithoutQuote() = runTest(dispatcher) {
        balance("1", AdapterState.Synced)
        coEvery { resolver.resolve(source, any(), any()) } returns DEST_ADDRESS

        val asset = planner().planAll(source, destination, FeeLevel.Normal).single()

        assertEquals(AssetState.Skipped(SkipReason.SameAddress), asset.state)
        coVerify(exactly = 0) { sender.quote(any(), any(), any(), any()) }
    }

    @Test
    fun plan_readyQuote_plannedWithLockedAmountAndDestinationToken() = runTest(dispatcher) {
        balance("1", AdapterState.Synced)
        val params = object : SendParams {}
        coEvery { sender.quote(btcWallet, DEST_ADDRESS, FeeLevel.High, null) } returns Quote.Ready(
            btcWallet, DEST_ADDRESS, BigDecimal("0.9"), BigDecimal("0.1"), btcWallet.token, BigDecimal("0.3"), params,
        )

        val asset = planner().planAll(source, destination, FeeLevel.High).single()

        assertEquals(AssetState.Planned(BigDecimal("0.9"), BigDecimal("0.1"), btcWallet.token, null), asset.state)
        assertEquals(BigDecimal("0.3"), asset.lockedAmount)
        assertEquals(btcWallet.tokenQueryId, asset.destinationTokenQueryId)
        assertSame(params, asset.confirmedParams)
    }

    @Test
    fun plan_readyQuoteHeldBySize_lockedReasonTooManyCoins() = runTest(dispatcher) {
        balance("1", AdapterState.Synced)
        coEvery { sender.quote(btcWallet, DEST_ADDRESS, FeeLevel.High, null) } returns Quote.Ready(
            btcWallet, DEST_ADDRESS, BigDecimal("0.5"), BigDecimal("0.1"), btcWallet.token, BigDecimal("0.4"),
            object : SendParams {}, heldReason = SkipReason.TooManyCoins,
        )

        val asset = planner().planAll(source, destination, FeeLevel.High).single()

        assertEquals(SkipReason.TooManyCoins, asset.lockedReason)
    }

    @Test
    fun plan_storedAsset_quotesToStoredAddress() = runTest(dispatcher) {
        balance("1", AdapterState.Synced)
        val stored = EmergencyTransferAsset("t1", btcWallet.tokenQueryId, "stored-address", SOURCE_ADDRESS, null)

        planner().planAll(source, destination, FeeLevel.Normal, mapOf(btcWallet.tokenQueryId to stored))

        coVerify { sender.quote(btcWallet, "stored-address", FeeLevel.Normal, null) }
    }

    @Test
    fun plan_storedAddressOfOtherDerivation_enablesTheStoredDestinationWallet() = runTest(dispatcher) {
        balance("1", AdapterState.Synced)
        val bip44 = TokenQuery(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip44))
        coEvery { resolver.destination(destination, any(), any()) } returns DestinationAddress(
            DEST_ADDRESS,
            btcWallet.token.copy(type = TokenType.Derived(TokenType.Derivation.Bip84)),
        )
        val stored = EmergencyTransferAsset(
            "t1", btcWallet.tokenQueryId, "stored-bip44-address", SOURCE_ADDRESS, null, bip44.id,
        )

        val asset = planner().planAll(source, destination, FeeLevel.Normal, mapOf(btcWallet.tokenQueryId to stored))
            .single()

        assertEquals("stored-bip44-address" to bip44.id, asset.destinationAddress to asset.destinationTokenQueryId)
        assertEquals(bip44, asset.destinationToken?.tokenQuery)
    }

    @Test
    fun plan_newDestinationBeam_estimatesAgainstOwnAddressWithoutPeek() = runTest(dispatcher) {
        val beamWallet = testWallet(testToken(BlockchainType.Beam, code = "BEAM"), source)
        every { walletManager.activeWallets } returns listOf(beamWallet)
        every { adapterManager.getBalanceAdapterForWallet(beamWallet) } returns null
        coEvery { sender.quote(beamWallet, SOURCE_ADDRESS, FeeLevel.Normal, null) } returns Quote.Ready(
            beamWallet, SOURCE_ADDRESS, BigDecimal("1.99"), BigDecimal("0.01"), beamWallet.token, BigDecimal.ZERO,
            object : SendParams {},
        )

        val asset = planner().planAll(source, destination, FeeLevel.Normal, isNewDestination = true).single()

        assertEquals(AssetState.Planned(BigDecimal("1.99"), BigDecimal("0.01"), beamWallet.token, null), asset.state)
        assertEquals(null to beamWallet.token, asset.destinationAddress to asset.destinationToken)
        coVerify(exactly = 0) { resolver.destination(any(), any(), any()) }
    }

    @Test
    fun plan_existingDestinationBeam_quotesPeekedAddress() = runTest(dispatcher) {
        val beamWallet = testWallet(testToken(BlockchainType.Beam, code = "BEAM"), source)
        every { walletManager.activeWallets } returns listOf(beamWallet)
        every { adapterManager.getBalanceAdapterForWallet(beamWallet) } returns null

        val asset = planner().planAll(source, destination, FeeLevel.Normal).single()

        assertEquals(DEST_ADDRESS, asset.destinationAddress)
        coVerify { sender.quote(beamWallet, DEST_ADDRESS, FeeLevel.Normal, null) }
    }

    @Test
    fun plan_severalWallets_readsEachAccountsWalletsOnce() = runTest(dispatcher) {
        val ethWallet = testWallet(testToken(BlockchainType.Ethereum, code = "ETH", decimals = 18), source)
        every { walletManager.activeWallets } returns listOf(btcWallet, ethWallet)
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns null
        val destinationWallets = listOf(testWallet(btcWallet.token, destination))
        coEvery { resolver.enabledWallets(destination) } returns destinationWallets

        planner().planAll(source, destination, FeeLevel.Normal)

        coVerify(exactly = 1) { resolver.enabledWallets(source) }
        coVerify(exactly = 1) { resolver.enabledWallets(destination) }
        coVerify(exactly = 2) { resolver.destination(destination, any(), destinationWallets) }
    }

    @Test
    fun changes_kitsComingUpAfterSubscription_isNotAChange() = runTest(dispatcher) {
        every { adapterManager.getBalanceAdapterForWallet(btcWallet) } returns null
        initializing.value = true
        val emitted = mutableListOf<Any>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            planner().changes(source).toList(emitted)
        }

        every { adapterManager.getBalanceAdapterForWallet(btcWallet) } returns syncedAdapter(BigDecimal.ONE)
        initializing.value = false

        assertEquals(0, emitted.size)
        every { adapterManager.getBalanceAdapterForWallet(btcWallet) } returns syncedAdapter(BigDecimal.TEN)
        initializing.value = true
        initializing.value = false
        assertEquals(1, emitted.size)
        collector.cancel()
    }

    @Test
    fun quote_offline_skipsOfflineWithoutSender() = runTest(dispatcher) {
        every { offlineGate.isBlocked(btcWallet) } returns true

        assertEquals(AssetState.Skipped(SkipReason.Offline), planner().quote(btcWallet, DEST_ADDRESS, FeeLevel.Normal))
        coVerify(exactly = 0) { sender.quote(any(), any(), any(), any()) }
    }

    @Test
    fun quote_senderThrowsNonException_skipsWithError() = runTest(dispatcher) {
        coEvery { sender.quote(any(), any(), any(), any()) } throws object : Throwable("estimate rejected") {}

        assertEquals(
            AssetState.Skipped(SkipReason.Error),
            planner().quote(btcWallet, DEST_ADDRESS, FeeLevel.Normal),
        )
    }

    @Test
    fun quote_senderThrowsNodeText_skipsWithErrorWithoutTheText() = runTest(dispatcher) {
        coEvery { sender.quote(any(), any(), any(), any()) } throws IllegalStateException(CREDENTIAL_URL)

        assertEquals(
            AssetState.Skipped(SkipReason.Error),
            planner().quote(btcWallet, DEST_ADDRESS, FeeLevel.Normal),
        )
    }

    @Test
    fun quote_tokenSendStillPending_skipsLockedInsteadOfSendingAgain() = runTest(dispatcher) {
        val eth = testToken(BlockchainType.Ethereum, code = "ETH", decimals = 18)
        val usdtWallet = testWallet(testToken(BlockchainType.Ethereum, TokenType.Eip20(USDT), "USDT"), source)
        coEvery { sender.quote(usdtWallet, DEST_ADDRESS, FeeLevel.Normal, null) } returns Quote.Ready(
            usdtWallet, DEST_ADDRESS, BigDecimal("100"), BigDecimal("0.005"), eth, BigDecimal.ZERO,
            object : SendParams {},
        )
        // The kit still shows the whole balance; the earlier send's pending row holds all of it.
        every { adapterManager.getAdjustedBalanceData(usdtWallet) } returns BalanceData(BigDecimal.ZERO)

        assertEquals(
            AssetState.Skipped(SkipReason.Locked),
            planner().quote(usdtWallet, DEST_ADDRESS, FeeLevel.Normal),
        )
    }

    @Test
    fun quote_nativeSendStillPending_capsByAdjustedBalanceLessOwnFee() = runTest(dispatcher) {
        coEvery { sender.quote(btcWallet, DEST_ADDRESS, FeeLevel.Normal, null) } returns Quote.Ready(
            btcWallet, DEST_ADDRESS, BigDecimal("0.9"), BigDecimal("0.1"), btcWallet.token, BigDecimal.ZERO,
            object : SendParams {},
        )
        every { adapterManager.getAdjustedBalanceData(btcWallet) } returns BalanceData(BigDecimal("0.5"))

        val quote = planner().quote(btcWallet, DEST_ADDRESS, FeeLevel.Normal) as Quote.Ready

        assertEquals(0, BigDecimal("0.4").compareTo(quote.amount))
    }

    @Test
    fun plan_nativeAndTokenShareFeeBalance_nativeAmountLeavesTheTokenCost() = runTest(dispatcher) {
        val eth = testToken(BlockchainType.Ethereum, code = "ETH", decimals = 18)
        val ethWallet = testWallet(eth, source)
        val usdtWallet = testWallet(testToken(BlockchainType.Ethereum, TokenType.Eip20(USDT), "USDT"), source)
        every { walletManager.activeWallets } returns listOf(ethWallet, usdtWallet)
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns mockk {
            every { balanceData } returns BalanceData(BigDecimal.ONE)
            every { balanceState } returns AdapterState.Synced
            every { balanceUpdatedFlow } returns emptyFlow()
        }
        coEvery { resolver.destination(destination, any(), any()) } answers {
            DestinationAddress(DEST_ADDRESS, secondArg())
        }
        val params = object : SendParams {}
        coEvery { sender.quote(usdtWallet, any(), any(), any()) } returns Quote.Ready(
            usdtWallet, DEST_ADDRESS, BigDecimal("100"), BigDecimal("0.005"), eth, BigDecimal.ZERO, params,
        )
        coEvery { sender.quote(ethWallet, any(), any(), any()) } returns Quote.Ready(
            ethWallet, DEST_ADDRESS, BigDecimal("0.999"), BigDecimal("0.001"), eth, BigDecimal.ZERO, params,
        )

        val native = planner().planAll(source, destination, FeeLevel.Normal).single { it.wallet == ethWallet }

        assertEquals(0, BigDecimal("0.994").compareTo((native.state as AssetState.Planned).amount))
    }

    @Test
    fun plan_tokenCostsLeaveNativeLessThanItsFee_nativeSkippedBelowFee() = runTest(dispatcher) {
        val eth = testToken(BlockchainType.Ethereum, code = "ETH", decimals = 18)
        val ethWallet = testWallet(eth, source)
        val usdtWallet = testWallet(testToken(BlockchainType.Ethereum, TokenType.Eip20(USDT), "USDT"), source)
        every { walletManager.activeWallets } returns listOf(ethWallet, usdtWallet)
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns mockk {
            every { balanceData } returns BalanceData(BigDecimal("0.0015"))
            every { balanceState } returns AdapterState.Synced
            every { balanceUpdatedFlow } returns emptyFlow()
        }
        coEvery { resolver.destination(destination, any(), any()) } answers {
            DestinationAddress(DEST_ADDRESS, secondArg())
        }
        val params = object : SendParams {}
        coEvery { sender.quote(usdtWallet, any(), any(), any()) } returns Quote.Ready(
            usdtWallet, DEST_ADDRESS, BigDecimal("100"), BigDecimal("0.001"), eth, BigDecimal.ZERO, params,
        )
        coEvery { sender.quote(ethWallet, any(), any(), any()) } returns Quote.Ready(
            ethWallet, DEST_ADDRESS, BigDecimal("0.0005"), BigDecimal("0.001"), eth, BigDecimal.ZERO, params,
        )

        val assets = planner().planAll(source, destination, FeeLevel.Normal)

        assertEquals(AssetState.Skipped(SkipReason.BelowFee), assets.single { it.wallet == ethWallet }.state)
        assertTrue(assets.single { it.wallet == usdtWallet }.state is AssetState.Planned)
    }

    @Test
    fun changes_disabledNativeWalletBalanceArrives_emits() = runTest(dispatcher) {
        val usdtWallet = testWallet(testToken(BlockchainType.Ethereum, TokenType.Eip20(USDT), "USDT"), source)
        every { walletManager.activeWallets } returns listOf(usdtWallet)
        every { adapterManager.getBalanceAdapterForWallet(usdtWallet) } returns mockk {
            every { balanceData } returns BalanceData(BigDecimal.TEN)
            every { balanceState } returns AdapterState.Synced
            every { balanceUpdatedFlow } returns emptyFlow()
            every { balanceStateUpdatedFlow } returns emptyFlow()
        }
        val nativeUpdates = MutableSharedFlow<Unit>()
        var native = BigDecimal.ZERO
        every { adapterManager.getAdapterForWallet<IAdapter>(usdtWallet) } returns
            mockk<IAdapter>(moreInterfaces = arrayOf(INativeBalanceProvider::class)) {
                every { (this@mockk as INativeBalanceProvider).nativeBalanceData } answers { BalanceData(native) }
                every { (this@mockk as INativeBalanceProvider).nativeBalanceUpdatedFlow } returns nativeUpdates
            }
        val emitted = mutableListOf<Any>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            planner().changes(source).toList(emitted)
        }

        native = BigDecimal.ONE
        nativeUpdates.emit(Unit)

        assertEquals(listOf(setOf(usdtWallet)), emitted)
        collector.cancel()
    }

    @Test
    fun changes_updateWithSameBalanceThenNewBalance_emitsOnlyForTheNewBalance() = runTest(dispatcher) {
        val updates = MutableSharedFlow<Unit>()
        var total = BigDecimal.ZERO
        every { adapterManager.getBalanceAdapterForWallet(btcWallet) } returns mockk {
            every { balanceData } answers { BalanceData(total) }
            every { balanceState } returns AdapterState.Synced
            every { balanceUpdatedFlow } returns updates
            every { balanceStateUpdatedFlow } returns emptyFlow()
        }
        val emitted = mutableListOf<Any>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            planner().changes(source).toList(emitted)
        }

        updates.emit(Unit)
        assertEquals(0, emitted.size)
        total = BigDecimal.ONE
        updates.emit(Unit)

        assertEquals(1, emitted.size)
        collector.cancel()
    }

    @Test
    fun changes_oneOfTwoWalletsGetsNewBalance_emitsOnlyThatWallet() = runTest(dispatcher) {
        val other = testWallet(testToken(BlockchainType.Litecoin, code = "LTC"), source)
        every { walletManager.activeWallets } returns listOf(btcWallet, other)
        val updates = MutableSharedFlow<Unit>()
        var total = BigDecimal.ZERO
        every { adapterManager.getBalanceAdapterForWallet(btcWallet) } returns mockk {
            every { balanceData } answers { BalanceData(total) }
            every { balanceState } returns AdapterState.Synced
            every { balanceUpdatedFlow } returns updates
            every { balanceStateUpdatedFlow } returns emptyFlow()
        }
        every { adapterManager.getBalanceAdapterForWallet(other) } returns syncedAdapter(BigDecimal.ONE)
        val emitted = mutableListOf<Any>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            planner().changes(source).toList(emitted)
        }

        total = BigDecimal.ONE
        updates.emit(Unit)

        assertEquals(listOf(setOf(btcWallet)), emitted)
        collector.cancel()
    }

    @Test
    fun syncProgress_progressStepWithSameStateKind_emits() = runTest(dispatcher) {
        val stateUpdates = MutableSharedFlow<Unit>()
        every { adapterManager.getBalanceAdapterForWallet(btcWallet) } returns mockk {
            every { balanceData } returns BalanceData(BigDecimal.ZERO)
            every { balanceState } returns AdapterState.Syncing(progress = 40.0)
            every { balanceUpdatedFlow } returns emptyFlow()
            every { balanceStateUpdatedFlow } returns stateUpdates
        }
        val progress = mutableListOf<Unit>()
        val replans = mutableListOf<Any>()
        val collectors = listOf(
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                planner().syncProgress(source).toList(progress)
            },
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                planner().changes(source).toList(replans)
            },
        )

        stateUpdates.emit(Unit)

        assertEquals(1, progress.size)
        assertEquals(0, replans.size)
        collectors.forEach { it.cancel() }
    }

    @Test
    fun plan_anyCaller_readsSourceWalletsOnIo() = runTest(dispatcher) {
        val io = MarkingDispatcher(dispatcher)
        var onIo = false
        every { walletManager.activeWallets } answers {
            onIo = io.isCurrent
            emptyList()
        }
        val planner = EmergencyTransferPlanner(
            walletManager, adapterManager, resolver, offlineGate, listOf(sender),
            mockk(), mockk(relaxed = true), TestDispatcherProvider(dispatcher, TestScope(dispatcher), io),
        )

        planner.planAll(source, destination, FeeLevel.Normal)

        assertTrue(onIo)
    }

    @Test
    fun plan_tokenStillQuoting_holdsItsNativeCoinAsNotAnswered() = runTest(dispatcher) {
        val eth = testToken(BlockchainType.Ethereum, code = "ETH", decimals = 18)
        val ethWallet = testWallet(eth, source)
        val usdtWallet = testWallet(testToken(BlockchainType.Ethereum, TokenType.Eip20(USDT), "USDT"), source)
        every { walletManager.activeWallets } returns listOf(ethWallet, usdtWallet)
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns mockk {
            every { balanceData } returns BalanceData(BigDecimal.ONE)
            every { balanceState } returns AdapterState.Synced
        }
        coEvery { resolver.destination(destination, any(), any()) } answers {
            DestinationAddress(DEST_ADDRESS, secondArg())
        }
        coEvery { sender.quote(usdtWallet, any(), any(), any()) } coAnswers { awaitCancellation() }
        coEvery { sender.quote(ethWallet, any(), any(), any()) } returns Quote.Ready(
            ethWallet, DEST_ADDRESS, BigDecimal("0.999"), BigDecimal("0.001"), eth, BigDecimal.ZERO,
            object : SendParams {},
        )

        val progress = planner().plan(source, destination, FeeLevel.Normal).take(3).last()

        assertEquals(setOf(ethWallet, usdtWallet), progress.quoting.keys)
        assertEquals(AssetState.Skipped(SkipReason.NoResponse), progress.assets.single { it.wallet == ethWallet }.state)
    }

    @Test
    fun plan_oneWalletChanged_asksOnlyItAndKeepsTheOthers() = runTest(dispatcher) {
        val changed = testWallet(testToken(BlockchainType.Bitcoin, code = "BTC"), source)
        val unchanged = testWallet(testToken(BlockchainType.Litecoin, code = "LTC"), source)
        every { walletManager.activeWallets } returns listOf(changed, unchanged)
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns null
        val earlier = mapOf(changed to plannedAsset(changed), unchanged to plannedAsset(unchanged))

        val progress = planner()
            .plan(source, destination, FeeLevel.Normal, earlier = earlier, upToDate = setOf(unchanged))
            .last()

        coVerify(exactly = 1) { sender.quote(any(), any(), any(), any()) }
        coVerify { sender.quote(changed, any(), any(), any()) }
        assertEquals(earlier.getValue(unchanged), progress.assets.single { it.wallet == unchanged })
    }

    @Test
    fun plan_tokenChanged_asksItsNativeCoinAgainToo() = runTest(dispatcher) {
        val ethWallet = testWallet(testToken(BlockchainType.Ethereum, code = "ETH", decimals = 18), source)
        val usdtWallet = testWallet(testToken(BlockchainType.Ethereum, TokenType.Eip20(USDT), "USDT"), source)
        every { walletManager.activeWallets } returns listOf(ethWallet, usdtWallet)
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns null
        val earlier = mapOf(ethWallet to plannedAsset(ethWallet), usdtWallet to plannedAsset(usdtWallet))

        planner().plan(source, destination, FeeLevel.Normal, earlier = earlier, upToDate = setOf(ethWallet)).last()

        coVerify { sender.quote(ethWallet, any(), any(), any()) }
    }

    @Test
    fun plan_unchangedBusyWallet_isAskedAgain() = runTest(dispatcher) {
        every { walletManager.activeWallets } returns listOf(btcWallet)
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns null
        val busy = plannedAsset(btcWallet).copy(state = AssetState.Skipped(SkipReason.Busy, "120"))

        planner()
            .plan(source, destination, FeeLevel.Normal, earlier = mapOf(btcWallet to busy), upToDate = setOf(btcWallet))
            .last()

        coVerify { sender.quote(btcWallet, any(), any(), any()) }
    }

    @Test
    fun plan_kitsStillStarting_listsTheCoinsBeforeQuoting() = runTest(dispatcher) {
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns null
        initializing.value = true

        val progress = planner()
            .plan(source, destination, FeeLevel.Normal, earlier = mapOf(btcWallet to plannedAsset(btcWallet)))
            .first()

        assertEquals(mapOf(btcWallet to false), progress.quoting)
        coVerify(exactly = 0) { sender.quote(any(), any(), any(), any()) }
    }

    @Test
    fun plan_earlierQuoteWhileRequesting_showsIt() = runTest(dispatcher) {
        val bip84 = testWallet(testToken(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84)), source)
        every { walletManager.activeWallets } returns listOf(bip84)
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns null
        coEvery { sender.quote(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
        val earlier = plannedAsset(bip84)

        val progress = planner().plan(source, destination, FeeLevel.Normal, earlier = mapOf(bip84 to earlier)).first()

        assertEquals(listOf(earlier), progress.assets)
        assertTrue(progress.complete)
    }

    @Test
    fun plan_slowRequestWithEarlierQuote_keepsIt() = runTest(dispatcher) {
        balance("1", AdapterState.Synced)
        coEvery { sender.quote(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
        val earlier = plannedAsset(btcWallet)

        val progress = planner().plan(source, destination, FeeLevel.Normal, earlier = mapOf(btcWallet to earlier))
            .take(2)
            .last()

        assertTrue(progress.quoting.isEmpty())
        assertEquals(listOf(earlier), progress.assets)
    }

    @Test
    fun plan_earlierNativeWhileItsQuotedTokenIsRequested_keepsTheNative() = runTest(dispatcher) {
        val ethWallet = testWallet(testToken(BlockchainType.Ethereum, code = "ETH", decimals = 18), source)
        val usdtWallet = testWallet(testToken(BlockchainType.Ethereum, TokenType.Eip20(USDT), "USDT"), source)
        every { walletManager.activeWallets } returns listOf(ethWallet, usdtWallet)
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns null
        coEvery { sender.quote(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
        val earlier = mapOf(ethWallet to plannedAsset(ethWallet), usdtWallet to plannedAsset(usdtWallet))

        val progress = planner().plan(source, destination, FeeLevel.Normal, earlier = earlier).first()

        assertTrue(progress.quoting.isEmpty())
    }

    @Test
    fun plan_earlierNativeQuoteWhileItsTokenIsRequested_holdsTheNative() = runTest(dispatcher) {
        val eth = testToken(BlockchainType.Ethereum, code = "ETH", decimals = 18)
        val ethWallet = testWallet(eth, source)
        val usdtWallet = testWallet(testToken(BlockchainType.Ethereum, TokenType.Eip20(USDT), "USDT"), source)
        every { walletManager.activeWallets } returns listOf(ethWallet, usdtWallet)
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns null
        coEvery { sender.quote(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
        val earlier = mapOf(
            ethWallet to plannedAsset(ethWallet),
            usdtWallet to plannedAsset(usdtWallet).copy(state = AssetState.Skipped(SkipReason.Syncing)),
        )

        val progress = planner().plan(source, destination, FeeLevel.Normal, earlier = earlier).first()

        assertEquals(setOf(ethWallet), progress.quoting.keys)
        assertEquals(AssetState.Skipped(SkipReason.NoResponse), progress.assets.single { it.wallet == ethWallet }.state)
    }
}
