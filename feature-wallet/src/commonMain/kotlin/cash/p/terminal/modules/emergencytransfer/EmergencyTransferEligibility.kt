package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.wallet.Account

/** The app holds the keys and can sign: watch-only and hardware accounts are left out. */
internal val Account.canTakePartInEmergencyTransfer: Boolean
    get() = !isWatchAccount && !isHardwareWalletAccount
