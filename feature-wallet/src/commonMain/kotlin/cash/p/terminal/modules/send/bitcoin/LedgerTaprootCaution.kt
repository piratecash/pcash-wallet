package cash.p.terminal.modules.send.bitcoin

import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.ledger.bitcoin.LedgerTaprootSafety
import cash.p.terminal.ledger.bitcoin.isBitcoinTaproot
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ledger_taproot_description
import cash.p.terminal.resources.ledger_taproot_title
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.Wallet
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class LedgerTaprootCaution(val minVersion: String) : HSCaution(
    TranslatableString.ResString(Res.string.ledger_taproot_title),
    Type.Warning,
    TranslatableString.ResString(Res.string.ledger_taproot_description, minVersion),
) {
    override fun equals(other: Any?): Boolean =
        other is LedgerTaprootCaution && minVersion == other.minVersion

    override fun hashCode(): Int = minVersion.hashCode()
}

/** Warns until the Ledger has been seen with a fixed Bitcoin app. Empty when there is no risk. */
fun Wallet.ledgerTaprootCaution(): Flow<HSCaution?> {
    val device = account.type as? AccountType.LedgerDevice ?: return emptyFlow()
    if (!token.tokenQuery.isBitcoinTaproot) return emptyFlow()
    val safety = getKoinInstance<LedgerTaprootSafety>()
    val accountKey = hardwarePublicKey?.key?.value
        ?: return flowOf(LedgerTaprootCaution(safety.minFixedVersion(device.model)))
    return safety.requiredVersion(accountKey, device.model)
        .map { version -> version?.let(::LedgerTaprootCaution) }
}
