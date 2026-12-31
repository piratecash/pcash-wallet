package cash.p.terminal.modules.transactionInfo

import cash.p.terminal.core.adapters.EvmTransactionsAdapter
import cash.p.terminal.core.managers.TransactionAdapterManager
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.entities.transactionrecords.evm.EvmTransactionRecord
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.policy.PlatformOperation
import cash.p.terminal.wallet.policy.PlatformOperationSupport
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeedUpAvailabilityTest {

    private val account = mockk<Account> { every { isWatchAccount } returns false }
    private val wallets = (offeredNetworks + otherNetworks).map(::wallet)
    private val transactionAdapterManager = mockk<TransactionAdapterManager> {
        every { getAdapter(any()) } returns mockk<EvmTransactionsAdapter>(relaxed = true)
    }
    private val platformOperationSupport = mockk<PlatformOperationSupport> {
        every { supports(any()) } returns true
    }
    private val availability = SpeedUpAvailability(
        walletManager = mockk<IWalletManager> { every { activeWallets } returns wallets },
        transactionAdapterManager = transactionAdapterManager,
        platformOperationSupport = platformOperationSupport,
    )

    @Test
    fun walletFor_pendingOutgoingInOfferedNetwork_returnsItsWallet() {
        offeredNetworks.forEach { network ->
            assertEquals(network, availability.walletFor(pending(network), HEIGHT)?.token?.blockchainType)
        }
    }

    @Test
    fun walletFor_otherNetwork_returnsNull() {
        otherNetworks.forEach { network ->
            assertNull(network.uid, availability.walletFor(pending(network), HEIGHT))
        }
    }

    // The provider of a swap can still report "pending" here: only the chain counts.
    @Test
    fun walletFor_confirmedOnChain_returnsNull() {
        assertUnavailable { every { status(HEIGHT) } returns TransactionStatus.Completed }
    }

    @Test
    fun walletFor_incoming_returnsNull() {
        assertNull(availability.walletFor(bitcoin(type = TransactionRecordType.BITCOIN_INCOMING), HEIGHT))
        assertNull(availability.walletFor(evm(foreign = true), HEIGHT))
        assertNull(availability.walletFor(evm(type = TransactionRecordType.EVM_INCOMING), HEIGHT))
    }

    @Test
    fun walletFor_contractCreation_returnsNull() {
        assertNull(availability.walletFor(evm(type = TransactionRecordType.EVM_CONTRACT_CREATION), HEIGHT))
    }

    @Test
    fun walletFor_notReplaceable_returnsNull() {
        assertNull(availability.walletFor(bitcoin(replaceable = false), HEIGHT))
        assertNull(availability.walletFor(evm(protected = true), HEIGHT))
    }

    // The recipient of a transfer into MWEB has no public address, and a replacement would lose the private part.
    @Test
    fun walletFor_litecoinSentToMweb_returnsNull() {
        assertNull(availability.walletFor(bitcoin(BlockchainType.Litecoin, recipients = emptyList()), HEIGHT))
    }

    @Test
    fun walletFor_watchAccount_returnsNull() {
        every { account.isWatchAccount } returns true

        assertUnavailable {}
    }

    @Test
    fun walletFor_evmWithoutKitWrapper_returnsNull() {
        every { transactionAdapterManager.getAdapter(any()) } returns null

        assertNull(availability.walletFor(evm(), HEIGHT))
    }

    @Test
    fun walletFor_operationMissingOnPlatform_returnsNull() {
        every { platformOperationSupport.supports(PlatformOperation.Resend) } returns false
        every { platformOperationSupport.supports(PlatformOperation.SpeedUpCancel) } returns false

        assertUnavailable {}
    }

    private fun assertUnavailable(change: TransactionRecord.() -> Unit) {
        listOf(bitcoin(), evm()).forEach { record ->
            record.change()
            assertNull(availability.walletFor(record, HEIGHT))
        }
    }

    private fun pending(network: BlockchainType) =
        if (network in evmNetworks) evm(network) else bitcoin(network)

    private fun bitcoin(
        network: BlockchainType = BlockchainType.Bitcoin,
        type: TransactionRecordType = TransactionRecordType.BITCOIN_OUTGOING,
        replaceable: Boolean = true,
        recipients: List<String> = listOf("address"),
    ) = mockk<BitcoinTransactionRecord> {
        stubCommon(network)
        every { to } returns recipients
        every { transactionRecordType } returns type
        every { this@mockk.replaceable } returns replaceable
    }

    private fun evm(
        network: BlockchainType = BlockchainType.Ethereum,
        foreign: Boolean = false,
        protected: Boolean = false,
        type: TransactionRecordType = TransactionRecordType.EVM_OUTGOING,
    ) = mockk<EvmTransactionRecord> {
        stubCommon(network)
        every { transactionRecordType } returns type
        every { foreignTransaction } returns foreign
        every { this@mockk.protected } returns protected
    }

    private fun TransactionRecord.stubCommon(network: BlockchainType) {
        val record = this
        val source = mockk<TransactionSource> { every { account } returns this@SpeedUpAvailabilityTest.account }
        every { record.blockchainType } returns network
        every { record.source } returns source
        every { record.status(HEIGHT) } returns TransactionStatus.Pending
    }

    private fun wallet(network: BlockchainType) = mockk<Wallet> {
        every { token } returns mockk { every { blockchainType } returns network }
    }

    private companion object {
        const val HEIGHT = 100

        val evmNetworks = listOf(
            BlockchainType.Ethereum,
            BlockchainType.BinanceSmartChain,
            BlockchainType.Polygon,
            BlockchainType.Avalanche,
            BlockchainType.Gnosis,
            BlockchainType.Fantom,
            BlockchainType.ArbitrumOne,
        )
        val offeredNetworks = listOf(BlockchainType.Bitcoin, BlockchainType.Litecoin) + evmNetworks.take(4)
        val otherNetworks = evmNetworks.drop(4) + listOf(
            BlockchainType.BitcoinCash,
            BlockchainType.Dash,
            BlockchainType.Dogecoin,
        )
    }
}
