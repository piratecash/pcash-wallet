package cash.p.terminal.modules.restoreaccount.restoremenu

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Restore_PrivateKey
import cash.p.terminal.resources.Restore_RecoveryPhrase
import cash.p.terminal.resources.restore_ledger_recovery_phrase
import cash.p.terminal.wallet.MnemonicScheme
import org.jetbrains.compose.resources.StringResource

object RestoreMenuModule {
    enum class RestoreOption(val titleRes: StringResource) {
        RecoveryPhrase(Res.string.Restore_RecoveryPhrase),
        LedgerRecoveryPhrase(Res.string.restore_ledger_recovery_phrase),
        PrivateKey(Res.string.Restore_PrivateKey)
    }

    fun optionFor(scheme: MnemonicScheme): RestoreOption = when (scheme) {
        MnemonicScheme.Standard -> RestoreOption.RecoveryPhrase
        MnemonicScheme.Ledger -> RestoreOption.LedgerRecoveryPhrase
    }
}
