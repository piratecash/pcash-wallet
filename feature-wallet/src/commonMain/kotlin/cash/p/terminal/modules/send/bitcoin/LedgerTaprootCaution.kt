package cash.p.terminal.modules.send.bitcoin

import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.ledger.bitcoin.LedgerTaprootSafety
import cash.p.terminal.ledger.bitcoin.isBitcoinTaproot
import cash.p.terminal.ledgerkit.device.LedgerModel
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ledger_nano_s_taproot_description
import cash.p.terminal.resources.ledger_nano_s_taproot_title
import cash.p.terminal.resources.ledger_taproot_description
import cash.p.terminal.resources.ledger_taproot_title
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.Wallet
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

object LedgerTaprootCaution : HSCaution(
    TranslatableString.ResString(Res.string.ledger_taproot_title),
    Type.Warning,
    TranslatableString.ResString(Res.string.ledger_taproot_description)
)

/** Nano S never gets the fixed Bitcoin app. */
object LedgerNanoSTaprootCaution : HSCaution(
    TranslatableString.ResString(Res.string.ledger_nano_s_taproot_title),
    Type.Warning,
    TranslatableString.ResString(Res.string.ledger_nano_s_taproot_description)
)

/** Updatable models are warned until the Ledger has been seen with a fixed Bitcoin app. Empty when there is no risk. */
fun Wallet.ledgerTaprootCaution(): Flow<HSCaution?> {
    val device = account.type as? AccountType.LedgerDevice ?: return emptyFlow()
    if (!token.tokenQuery.isBitcoinTaproot) return emptyFlow()
    if (device.model == LedgerModel.NanoS.name) return flowOf(LedgerNanoSTaprootCaution)
    val accountKey = hardwarePublicKey?.key?.value ?: return flowOf(LedgerTaprootCaution)
    return getKoinInstance<LedgerTaprootSafety>().isSafe(accountKey)
        .map { isSafe -> if (isSafe == true) null else LedgerTaprootCaution }
}
