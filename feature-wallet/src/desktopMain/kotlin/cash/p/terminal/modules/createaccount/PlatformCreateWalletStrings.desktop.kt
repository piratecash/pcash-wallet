package cash.p.terminal.modules.createaccount

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.create_wallet_auto_explanation_bip39_desktop
import cash.p.terminal.resources.human_entropy_gate_generator_description_desktop
import cash.p.terminal.resources.human_entropy_gate_generator_title_desktop
import cash.p.terminal.resources.human_entropy_gate_return_generator_desktop
import org.jetbrains.compose.resources.StringResource

internal actual object PlatformCreateWalletStrings {
    actual val autoExplanationBip39: StringResource =
        Res.string.create_wallet_auto_explanation_bip39_desktop
    actual val gateGeneratorTitle: StringResource =
        Res.string.human_entropy_gate_generator_title_desktop
    actual val gateGeneratorDescription: StringResource =
        Res.string.human_entropy_gate_generator_description_desktop
    actual val gateReturnToGeneratorButton: StringResource =
        Res.string.human_entropy_gate_return_generator_desktop
}
