package cash.p.terminal.core.usecase

import android.content.Context
import cash.p.terminal.tangem.domain.usecase.ITangemImportMnemonicFactory
import com.tangem.common.CompletionResult
import com.tangem.common.core.TangemSdkError
import com.tangem.crypto.bip39.DefaultMnemonic
import com.tangem.crypto.bip39.Mnemonic
import com.tangem.crypto.bip39.Wordlist
import com.tangem.sdk.extensions.getWordlist
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

class TangemImportMnemonicFactoryImpl(
    private val context: Context,
    private val dispatcherProvider: DispatcherProvider,
) : ITangemImportMnemonicFactory {

    private val wordlist: Wordlist by lazy { Wordlist.getWordlist(context) }

    override suspend fun create(words: List<String>): CompletionResult<Mnemonic> = withContext(dispatcherProvider.io) {
        try {
            val mnemonic = DefaultMnemonic(
                mnemonic = words.joinToString(" "),
                wordlist = wordlist,
            )
            CompletionResult.Success(mnemonic)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TangemSdkError.MnemonicException) {
            CompletionResult.Failure(e)
        } catch (e: Exception) {
            CompletionResult.Failure(TangemSdkError.Underlying(e.message.orEmpty()))
        }
    }
}
