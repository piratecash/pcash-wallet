package cash.p.terminal.core

import cash.p.terminal.modules.softwareupdate.domain.UpdateCheckInterval

interface AppUpdateStorage {
    var updateCheckInterval: UpdateCheckInterval
    var lastUpdateCheckTimestamp: Long
    var latestKnownVersion: String?
}
