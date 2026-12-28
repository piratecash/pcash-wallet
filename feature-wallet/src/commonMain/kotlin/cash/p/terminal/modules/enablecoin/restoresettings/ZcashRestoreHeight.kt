package cash.p.terminal.modules.enablecoin.restoresettings

import cash.p.terminal.core.managers.ZcashBirthdayProvider

/** A hardware wallet added as new may hold a seed with older payments, so it never starts from today's height. */
fun TokenConfig.zcashBirthdayHeight(
    zcashBirthdayProvider: ZcashBirthdayProvider,
    hardwareWallet: Boolean = false,
): Long? = birthdayHeight?.toLongOrNull() ?: when {
    !restoreAsNew -> null
    hardwareWallet -> zcashBirthdayProvider.heightForUnknownCreationDate
    else -> zcashBirthdayProvider.getLatestCheckpointBlockHeight()
}
