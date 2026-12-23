package cash.p.terminal.core.managers

import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.modules.pin.core.PinDbStorage
import cash.p.terminal.tangem.domain.usecase.IClearPendingTangemImportUseCase

class AndroidPlatformAccountDataCleaner(
    private val localStorage: ILocalStorage,
    private val pinDbStorage: PinDbStorage,
    private val clearPendingTangemImportUseCase: IClearPendingTangemImportUseCase,
) : PlatformAccountDataCleaner {

    override fun clear(accountId: String) {
        pinDbStorage.getAllLevels().forEach { level ->
            if (localStorage.getSmsNotificationAccountId(level) == accountId) {
                localStorage.clearSmsNotificationConfig(level)
            }
        }
        localStorage.removeManualAssetOrder(accountId)
        clearPendingTangemImportUseCase.clearSync(accountId)
    }
}
