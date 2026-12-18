package cash.p.terminal.core.managers

import cash.p.beam.BeamAddressType
import cash.p.beam.BeamTokenParser
import cash.p.beam.BeamWalletState
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import cash.p.beam.BeamNetwork as SdkBeamNetwork

class BeamSessionOwnerPeekNativeDesktopTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun peekReceiveAddress_secondAccountWhileSourceRuns_readsItsAddressAndSourceKeepsRunning() = runBlocking {
        val owner = BeamSessionOwner(sessionFactory())
        val source = account("source")
        val destination = account("destination")

        withTimeout(TIMEOUT_MILLIS) {
            val session = owner.acquire(source)
            try {
                owner.start(session)
                val before = session.wallet.state.value
                assertTrue(before.isRunning())

                val first = owner.peekReceiveAddress(destination) as BeamSessionOwner.PeekResult.Address
                val again = owner.peekReceiveAddress(destination) as BeamSessionOwner.PeekResult.Address

                // Public offline tokens are re-signed on every read, so compare what they decode to.
                listOf(first, again).forEach {
                    assertEquals(SdkBeamNetwork.Mainnet, it.address.network)
                    assertEquals(BeamAddressType.PublicOffline, BeamTokenParser.parse(it.address.token).type)
                }
                assertNotEquals(session.receiveAddress.token, first.address.token)
                val sourceAddress = owner.withSession(session) { it.receiveAddress(BeamAddressType.PublicOffline) }
                assertEquals(BeamAddressType.PublicOffline, BeamTokenParser.parse(sourceAddress.token).type)
                assertSame(session, owner.current)
                // The peek must cause no transition: any change, even to Offline, would mean it touched the source.
                assertEquals(before, session.wallet.state.value)
                assertTrue(session.wallet.state.value.isRunning())

                // Control: the same probe sees a stop, so a peek that stopped the source would fail above.
                owner.stop(session)
                assertEquals(BeamWalletState.Stopped, session.wallet.state.value)
            } finally {
                owner.close()
            }
        }
    }

    private fun BeamWalletState.isRunning() =
        this != BeamWalletState.Stopped && this != BeamWalletState.Closed && this !is BeamWalletState.Error

    private fun sessionFactory(): BeamSessionFactory {
        val keyProvider = mockk<BeamKitDatabaseKeyProvider>(relaxUnitFun = true) {
            every { keyForInitialization(any(), any()) } answers { DatabaseKey(ByteArray(32) { 7 }, isNew = true) }
        }
        val storageLocator = mockk<BeamStorageLocator> {
            every { storagePath(any(), any()) } answers { File(folder.root, firstArg<String>()) }
            every { databaseFile(any(), any()) } answers { File(File(folder.root, firstArg<String>()), "wallet.db") }
        }
        val restoreSettingsManager = mockk<RestoreSettingsManager> {
            every { hasBeamRestoreIntent(any()) } returns false
        }
        return BeamSessionFactory(
            keyProvider = keyProvider,
            storageLocator = storageLocator,
            dispatcherProvider = TestDispatcherProvider(Dispatchers.IO, CoroutineScope(Dispatchers.IO)),
            restoreSettingsManager = restoreSettingsManager,
        )
    }

    private fun account(id: String) = Account(
        id = id,
        name = id,
        type = AccountType.Mnemonic(
            Mnemonic().generate(Mnemonic.EntropyStrength.VeryHigh),
            "",
            MnemonicScheme.Standard,
        ),
        origin = AccountOrigin.Created,
        level = 0,
    )

    private companion object {
        const val TIMEOUT_MILLIS = 60_000L
    }
}
