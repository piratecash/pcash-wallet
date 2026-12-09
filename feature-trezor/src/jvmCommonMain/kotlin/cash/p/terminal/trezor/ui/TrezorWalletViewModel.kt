package cash.p.terminal.trezor.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.trezor.domain.TrezorCancelledException
import cash.p.terminal.trezor.domain.usecase.ICreateTrezorWalletUseCase
import cash.p.terminal.trezor.domain.usecase.TrezorMoneroRestoreHeightProvider
import cash.p.terminal.trezor.domain.usecase.TrezorMoneroRestoreHeightResolver
import cash.p.terminal.trezorkit.TrezorNotInitializedException
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException.Problem
import cash.p.terminal.wallet.hardware.findDesktopUsbSetupException
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

private val logger = Logger.withTag("TrezorWalletViewModel")

class TrezorWalletViewModel(
    private val accountName: String,
    private val createTrezorWalletUseCase: ICreateTrezorWalletUseCase,
    private val moneroRestoreHeightResolver: TrezorMoneroRestoreHeightResolver,
) : ViewModel() {

    var uiState by mutableStateOf(TrezorSetupUiState())
        private set

    private val _sideEffects = Channel<TrezorSideEffect>(capacity = Channel.BUFFERED)
    val sideEffects = _sideEffects.receiveAsFlow()

    private var connectJob: Job? = null
    private var moneroRestoreHeightRequest: CompletableDeferred<Long>? = null

    fun connectTrezor() {
        if (connectJob?.isActive == true) return

        connectJob = viewModelScope.launch {
            uiState = uiState.copy(loading = true, showNotInitialized = false, osSetupProblem = null)
            try {
                // USB device acquisition (incl. permission) happens inside the USB ITrezorClient's connect().
                createTrezorWalletUseCase(
                    accountName = accountName,
                    moneroRestoreHeightProvider = object : TrezorMoneroRestoreHeightProvider {
                        override suspend fun getRestoreHeight(): Long =
                            requestMoneroRestoreHeight()
                    },
                )
                uiState = uiState.copy(success = true)
            } catch (e: TrezorNotInitializedException) {
                logger.w(e) { "Trezor is not set up" }
                uiState = uiState.copy(showNotInitialized = true)
            } catch (e: TrezorCancelledException) {
                // Intentional device/user cancel - not an error, show nothing.
            } catch (e: CancellationException) {
                // Coroutine cancellation must propagate, not HUD.
                throw e
            } catch (e: Exception) {
                logger.e(e) { "Failed to connect Trezor" }
                showFailure(e)
            } finally {
                uiState = uiState.copy(loading = false)
            }
        }
    }

    fun selectMoneroRestoreMode(mode: TrezorMoneroRestoreMode) {
        uiState = uiState.copy(
            moneroRestore = uiState.moneroRestore.copy(
                mode = mode,
                heightOrDate = "",
                invalidHeight = false,
                automaticHeightUnavailable = false,
            ),
        )
    }

    fun setMoneroRestoreHeight(value: String) {
        uiState = uiState.copy(
            moneroRestore = uiState.moneroRestore.copy(
                heightOrDate = value,
                invalidHeight = false,
                automaticHeightUnavailable = false,
            ),
        )
    }

    fun submitMoneroRestore() {
        val request = moneroRestoreHeightRequest ?: return
        val height = when (uiState.moneroRestore.mode) {
            TrezorMoneroRestoreMode.NewWallet ->
                moneroRestoreHeightResolver.getTodayHeight()
            TrezorMoneroRestoreMode.ExistingWallet ->
                moneroRestoreHeightResolver.resolve(uiState.moneroRestore.heightOrDate)
            null -> return
        }
        if (height < 0) {
            val automaticHeightUnavailable =
                uiState.moneroRestore.mode == TrezorMoneroRestoreMode.NewWallet
            uiState = uiState.copy(
                moneroRestore = uiState.moneroRestore.copy(
                    invalidHeight = !automaticHeightUnavailable,
                    automaticHeightUnavailable = automaticHeightUnavailable,
                ),
            )
            return
        }

        uiState = uiState.copy(
            loading = true,
            moneroRestore = TrezorMoneroRestoreUiState(),
        )
        request.complete(height)
    }

    private suspend fun requestMoneroRestoreHeight(): Long {
        check(moneroRestoreHeightRequest == null) {
            "Monero restore height is already being requested"
        }
        val request = CompletableDeferred<Long>()
        moneroRestoreHeightRequest = request
        uiState = uiState.copy(
            loading = false,
            moneroRestore = TrezorMoneroRestoreUiState(visible = true),
        )
        return try {
            request.await()
        } finally {
            if (moneroRestoreHeightRequest === request) {
                moneroRestoreHeightRequest = null
            }
        }
    }

    private fun showFailure(error: Exception) {
        val setupFailure = error.findDesktopUsbSetupException()
        val problem = setupFailure?.problem
        if (problem in OS_SETUP_URLS) {
            uiState = uiState.copy(osSetupProblem = problem)
        } else {
            _sideEffects.trySend(TrezorSideEffect.ShowError((setupFailure ?: error).message))
        }
    }

    fun openSetupGuide() {
        val url = OS_SETUP_URLS[uiState.osSetupProblem] ?: TREZOR_SETUP_URL
        // The sheet hides itself on the action; left in the state it would stay composed and block input.
        dismissSetupPrompt()
        _sideEffects.trySend(TrezorSideEffect.OpenUrl(url))
    }

    fun dismissSetupPrompt() {
        uiState = uiState.copy(showNotInitialized = false, osSetupProblem = null)
    }

    companion object {
        private const val TREZOR_SETUP_URL = "https://trezor.io/start"
        private val OS_SETUP_URLS = mapOf(
            Problem.OsAccessDenied to "https://trezor.io/guides/trezorctl/udev-rules",
            Problem.DriverMissing to "https://zadig.akeo.ie/",
        )
    }
}

sealed class TrezorSideEffect {
    data class OpenUrl(val url: String) : TrezorSideEffect()
    data class ShowError(val message: String?) : TrezorSideEffect()
}
