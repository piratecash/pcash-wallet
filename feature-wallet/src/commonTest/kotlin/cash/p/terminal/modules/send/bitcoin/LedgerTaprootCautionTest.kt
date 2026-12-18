package cash.p.terminal.modules.send.bitcoin

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import cash.p.terminal.ledger.bitcoin.LedgerTaprootSafety
import cash.p.terminal.ledger.domain.LedgerConnector
import cash.p.terminal.ledgerkit.apdu.StatusWord
import cash.p.terminal.ledgerkit.device.LedgerModel
import cash.p.terminal.ledgerkit.transport.LedgerTransport
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ledger_taproot_description
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.SecretString
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

class LedgerTaprootCautionTest {

    private val safety = mockk<LedgerTaprootSafety>()

    @Before
    fun setUp() {
        startKoin { modules(module { single { safety } }) }
    }

    @After
    fun tearDown() = stopKoin()

    @Test
    fun ledgerTaprootCaution_allModels_warnsWithRequiredVersionUntilSafe() = runTest {
        val models = mapOf(
            "NanoS" to "2.2.10",
            "NanoSPlus" to "2.6.0",
            "NanoX" to "2.6.0",
            "NanoGen5" to "2.6.0",
            "Flex" to "2.6.0",
            "Stax" to "2.6.0",
            "Unknown" to "2.6.0",
        )
        models.forEach { (model, required) ->
            every { safety.requiredVersion(ACCOUNT_KEY, model) } returns flowOf(required)
            val caution = taprootWallet(model).ledgerTaprootCaution().firstOrNull() as LedgerTaprootCaution
            assertEquals(model, LedgerTaprootCaution(required), caution)
            val description = caution.description as TranslatableString.ResString
            assertEquals(model, Res.string.ledger_taproot_description, description.id)
            assertEquals(model, listOf(required), description.formatArgs.toList())

            every { safety.requiredVersion(ACCOUNT_KEY, model) } returns flowOf(null)
            assertNull("$model safe", taprootWallet(model).ledgerTaprootCaution().firstOrNull())
        }
    }

    @Test
    fun ledgerTaprootCaution_missingHardwareKey_warnsWithModelMinimum() = runTest {
        every { safety.minFixedVersion("NanoS") } returns "2.2.10"
        every { safety.minFixedVersion("NanoSPlus") } returns "2.6.0"

        assertEquals(
            LedgerTaprootCaution("2.2.10"),
            bitcoinWallet(ledger("NanoS"), TokenType.Derivation.Bip86, hardwareKey = null)
                .ledgerTaprootCaution()
                .firstOrNull(),
        )
        assertEquals(
            LedgerTaprootCaution("2.6.0"),
            bitcoinWallet(ledger("NanoSPlus"), TokenType.Derivation.Bip86, hardwareKey = null)
                .ledgerTaprootCaution()
                .firstOrNull(),
        )
    }

    @Test
    fun ledgerTaprootCaution_withRealSafety_matchesTicketVersionMatrix() = runTest {
        listOf(
            Triple(LedgerModel.NanoS, "2.2.9", LedgerTaprootCaution("2.2.10")),
            Triple(LedgerModel.NanoS, "2.2.10", null),
            Triple(LedgerModel.NanoSPlus, "2.5.1", LedgerTaprootCaution("2.6.0")),
            Triple(LedgerModel.NanoSPlus, "2.6.0", null),
        ).forEach { (model, appVersion, expectedAfterRead) ->
            val realSafety = LedgerTaprootSafety(InMemoryPreferencesStore(), fakeConnector(model))
            stopKoin()
            startKoin { modules(module { single { realSafety } }) }

            val wallet = taprootWallet(model.name)
            val expectedBeforeRead = LedgerTaprootCaution(realSafety.minFixedVersion(model.name))
            assertEquals("${model.name} unknown", expectedBeforeRead, wallet.ledgerTaprootCaution().firstOrNull())

            realSafety.refresh(appVersionTransport(appVersion), wallet.token.tokenQuery, ACCOUNT_KEY)

            assertEquals("${model.name} $appVersion", expectedAfterRead, wallet.ledgerTaprootCaution().firstOrNull())
        }
    }

    @Test
    fun ledgerTaprootCaution_segwit_noWarning() = runTest {
        listOf("NanoS", "NanoSPlus", "NanoX").forEach { model ->
            val wallet = bitcoinWallet(ledger(model), TokenType.Derivation.Bip84)

            assertNull(model, wallet.ledgerTaprootCaution().firstOrNull())
        }
    }

    @Test
    fun ledgerTaprootCaution_mnemonicTaproot_noWarning() = runTest {
        val mnemonic = AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard)

        assertNull(bitcoinWallet(mnemonic, TokenType.Derivation.Bip86).ledgerTaprootCaution().firstOrNull())
    }

    private fun taprootWallet(model: String) = bitcoinWallet(ledger(model), TokenType.Derivation.Bip86)

    private fun fakeConnector(deviceModel: LedgerModel) = object : LedgerConnector {
        override val awaitingPermission = MutableStateFlow(false)
        override val isDevicePresent = true
        override val model: LedgerModel = deviceModel
        override suspend fun open(): LedgerTransport = error("not used")
    }

    private fun appVersionTransport(version: String) = object : LedgerTransport {
        override suspend fun exchange(apdu: ByteArray): ByteArray {
            val nameBytes = "Bitcoin".encodeToByteArray()
            val versionBytes = version.encodeToByteArray()
            val ok = byteArrayOf((StatusWord.OK shr 8).toByte(), StatusWord.OK.toByte())
            return byteArrayOf(1, nameBytes.size.toByte()) + nameBytes +
                byteArrayOf(versionBytes.size.toByte()) + versionBytes + ok
        }

        override fun close() = Unit
    }

    private class InMemoryPreferencesStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            state.updateAndGet { transform(it) }
    }

    private companion object {
        const val ACCOUNT_KEY = "taproot-account-key"
    }
}

internal fun ledger(model: String) = AccountType.LedgerDevice("device", model, "wallet-key")

internal fun bitcoinWallet(
    type: AccountType,
    derivation: TokenType.Derivation,
    hardwareKey: HardwarePublicKey? = mockk(relaxed = true) {
        every { key } returns SecretString("taproot-account-key")
    },
): Wallet {
    val token = Token(
        coin = Coin(uid = "bitcoin", name = "Bitcoin", code = "BTC"),
        blockchain = Blockchain(BlockchainType.Bitcoin, "Bitcoin", null),
        type = TokenType.Derived(derivation),
        decimals = 8,
    )
    val account = Account(
        id = "account",
        name = "Account",
        type = type,
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )
    val policy = mockk<HardwareWalletTokenPolicy> {
        every { isSupported(any<Account>(), any<Token>()) } returns true
    }
    return checkNotNull(WalletFactory(policy).create(token, account, hardwareKey))
}
