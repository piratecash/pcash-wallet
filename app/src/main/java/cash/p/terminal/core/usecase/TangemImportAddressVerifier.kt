package cash.p.terminal.core.usecase

import cash.p.terminal.core.adapters.BitcoinAdapter
import cash.p.terminal.core.adapters.BitcoinCashAdapter
import cash.p.terminal.core.adapters.CosantaAdapter
import cash.p.terminal.core.adapters.DashAdapter
import cash.p.terminal.core.adapters.DogecoinAdapter
import cash.p.terminal.core.adapters.LitecoinAdapter
import cash.p.terminal.core.adapters.PirateCashAdapter
import cash.p.terminal.core.managers.TonKitManager
import cash.p.terminal.core.managers.toStellarWallet
import cash.p.terminal.core.utils.TronAddressParser
import cash.p.terminal.tangem.common.CustomXPubKeyAddressParser
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.usecase.AddressVerificationResult
import cash.p.terminal.tangem.domain.usecase.BuildHardwarePublicKeyUseCase
import cash.p.terminal.tangem.domain.usecase.ITangemImportAddressVerifier
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.SeedAccountType
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TonWalletVersion
import cash.p.terminal.wallet.evmChain
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.stellarkit.StellarKit
import io.horizontalsystems.stellarkit.StellarWallet
import io.horizontalsystems.tronkit.TronKit
import io.horizontalsystems.tronkit.network.Network
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

class TangemImportAddressVerifier(
    private val accountManager: IAccountManager,
    private val tonKitManager: TonKitManager,
    private val buildHardwarePublicKeyUseCase: BuildHardwarePublicKeyUseCase,
    private val dispatcherProvider: DispatcherProvider,
) : ITangemImportAddressVerifier {

    override suspend fun verify(
        sourceAccountId: String,
        scanResponse: ScanResponse,
        verificationTargets: List<TokenQuery>,
    ): AddressVerificationResult = withContext(dispatcherProvider.default) {
        val sourceAccount = accountManager.account(sourceAccountId)
        if (sourceAccount == null || sourceAccount.type !is SeedAccountType) {
            return@withContext AddressVerificationResult.Mismatch(verificationTargets.map { it.id })
        }

        val keyQueries = normalizeKeyQueries(verificationTargets)
        val keysByQuery = buildHardwarePublicKeyUseCase(scanResponse, sourceAccountId, keyQueries)
            .associateBy { TokenQuery(BlockchainType.fromUid(it.blockchainType), it.tokenType) }

        val missingChains = mutableListOf<String>()
        val failedChains = mutableListOf<String>()

        for (target in verificationTargets) {
            val keyQuery = normalizeKeyQueries(listOf(target)).first()
            val hwKey = keysByQuery[keyQuery]
            if (hwKey == null) {
                missingChains += target.id
                continue
            }
            val matched = verifyTarget(sourceAccount, target, hwKey)
            if (!matched) {
                failedChains += target.id
            }
        }

        when {
            failedChains.isNotEmpty() -> AddressVerificationResult.Mismatch(failedChains)
            missingChains.isNotEmpty() -> AddressVerificationResult.IncompleteDerivation(missingChains)
            else -> AddressVerificationResult.Matched(
                verificationTargets.map { it.blockchainType }.distinct().size,
            )
        }
    }

    private suspend fun verifyTarget(
        sourceAccount: Account,
        target: TokenQuery,
        hwKey: HardwarePublicKey,
    ): Boolean = try {
        val hardwareAddress = deriveHardwareAddress(target, hwKey)
        val softwareAddress = deriveSoftwareAddress(sourceAccount, target)
        hardwareAddress != null && softwareAddress != null && hardwareAddress == softwareAddress
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private fun deriveHardwareAddress(target: TokenQuery, hwKey: HardwarePublicKey): String? {
        val evmChain = target.blockchainType.evmChain
        if (evmChain != null) {
            return Address(CustomXPubKeyAddressParser.parse(hwKey.key.value).addressBytes).eip55
        }
        return when (target.blockchainType) {
            BlockchainType.Bitcoin ->
                BitcoinAdapter.firstAddress(AccountType.HdExtendedKey(hwKey.key.value), target.tokenType)

            BlockchainType.Litecoin ->
                LitecoinAdapter.firstAddress(AccountType.HdExtendedKey(hwKey.key.value), target.tokenType)

            BlockchainType.BitcoinCash ->
                BitcoinCashAdapter.firstAddress(AccountType.HdExtendedKey(hwKey.key.value), target.tokenType)

            BlockchainType.Dash ->
                DashAdapter.firstAddress(AccountType.HdExtendedKey(hwKey.key.value))

            BlockchainType.Dogecoin ->
                DogecoinAdapter.firstAddressForExtendedKey(hwKey.key.value)

            BlockchainType.PirateCash ->
                PirateCashAdapter.firstAddress(AccountType.HdExtendedKey(hwKey.key.value))

            BlockchainType.Cosanta ->
                CosantaAdapter.firstAddress(AccountType.HdExtendedKey(hwKey.key.value))

            BlockchainType.Tron ->
                TronAddressParser.parseXpubToTronAddress(hwKey.key.value).address.base58

            BlockchainType.Stellar ->
                StellarKit.getAccountId(StellarWallet.Hardware(hwKey.derivedPublicKey))

            BlockchainType.Ton ->
                tonKitManager.hardwareReceiveAddress(hwKey.derivedPublicKey, target.tonVersion())

            else -> null
        }
    }

    private suspend fun deriveSoftwareAddress(sourceAccount: Account, target: TokenQuery): String? {
        val evmChain = target.blockchainType.evmChain
        if (evmChain != null) {
            return sourceAccount.type.evmAddress(evmChain)?.eip55
        }
        return when (target.blockchainType) {
            BlockchainType.Bitcoin ->
                BitcoinAdapter.firstAddress(sourceAccount.type, target.tokenType)

            BlockchainType.Litecoin ->
                LitecoinAdapter.firstAddress(sourceAccount.type, target.tokenType)

            BlockchainType.BitcoinCash ->
                BitcoinCashAdapter.firstAddress(sourceAccount.type, target.tokenType)

            BlockchainType.Dash ->
                DashAdapter.firstAddress(sourceAccount.type)

            BlockchainType.Dogecoin ->
                DogecoinAdapter.firstAddress(sourceAccount.type)

            BlockchainType.PirateCash ->
                PirateCashAdapter.firstAddress(sourceAccount.type)

            BlockchainType.Cosanta ->
                CosantaAdapter.firstAddress(sourceAccount.type)

            BlockchainType.Tron -> {
                val seed = (sourceAccount.type as? SeedAccountType)?.seed ?: return null
                TronKit.getAddress(seed, Network.Mainnet).base58
            }

            BlockchainType.Stellar ->
                StellarKit.getAccountId(sourceAccount.type.toStellarWallet())

            BlockchainType.Ton ->
                tonKitManager.getReceiveAddress(sourceAccount, target.tonVersion())

            else -> null
        }
    }

    private fun TokenQuery.tonVersion(): TonWalletVersion = when (tokenType) {
        TokenType.TonW5Native,
        is TokenType.TonW5Jetton,
        -> TonWalletVersion.W5

        else -> TonWalletVersion.V4R2
    }
}
