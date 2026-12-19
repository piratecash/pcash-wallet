package cash.p.terminal.modules.createaccount

import org.jetbrains.compose.resources.StringResource

internal expect object PlatformCreateWalletStrings {
    val autoExplanationBip39: StringResource
    val gateGeneratorTitle: StringResource
    val gateGeneratorDescription: StringResource
    val gateReturnToGeneratorButton: StringResource
}
