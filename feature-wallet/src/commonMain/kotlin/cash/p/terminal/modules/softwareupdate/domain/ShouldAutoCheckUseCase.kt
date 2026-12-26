package cash.p.terminal.modules.softwareupdate.domain

import cash.p.terminal.core.AppUpdateStorage

class ShouldAutoCheckUseCase(
    private val storage: AppUpdateStorage,
    private val timeProvider: TimeProvider,
) {
    operator fun invoke(): Boolean =
        timeProvider.now() - storage.lastUpdateCheckTimestamp >= storage.updateCheckInterval.millis
}
