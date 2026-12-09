package cash.p.terminal.modules.hardwarewallet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.usecase.CreateHardwareWalletUseCase
import cash.p.terminal.tangem.domain.TangemConfig
import cash.p.terminal.tangem.domain.usecase.TangemScanUseCase
import cash.p.terminal.tangem.ui.HardwareWalletError
import co.touchlab.kermit.Logger
import com.tangem.common.doOnFailure
import com.tangem.common.doOnSuccess
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

internal class HardwareCardViewModel(
    private val tangemScanUseCase: TangemScanUseCase,
    private val createHardwareWalletUseCase: CreateHardwareWalletUseCase,
) : ViewModel() {
    var created by mutableStateOf(false)
        private set

    private val _errorEvents = Channel<HardwareWalletError>(capacity = 1)
    val errorEvents = _errorEvents.receiveAsFlow()

    fun scanCard(accountName: String) = viewModelScope.launch {
        tangemScanUseCase.scanProduct(TangemConfig.getDefaultTokens)
            .doOnSuccess { scanResponse ->
                if (scanResponse.card.isAccessCodeSet && scanResponse.card.wallets.isNotEmpty()) {
                    // Card already activated, need to add tokens
                    createHardwareWalletUseCase(accountName, scanResponse)
                    created = true
                } else {
                    _errorEvents.trySend(HardwareWalletError.CardNotActivated)
                }
            }
            .doOnFailure {
                logger.d { "Error scanning card: ${it.customMessage}" }
            }
    }

    private companion object {
        val logger = Logger.withTag("HardwareCardViewModel")
    }
}
