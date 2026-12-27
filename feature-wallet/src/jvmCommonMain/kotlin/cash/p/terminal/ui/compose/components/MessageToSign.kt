package cash.p.terminal.ui.compose.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.resources.Hud_Text_Copied
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_SignMessageRequest_ShowMessageTitle
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.caption_leah
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
internal fun MessageToSign(message: String) {
    val hud = rememberHudMessenger()
    val clipboard = koinInject<IClipboardManager>()
    val copiedText = stringResource(Res.string.Hud_Text_Copied)
    val interactionSource = remember { MutableInteractionSource() }

    VSpacer(24.dp)
    HeaderText(text = stringResource(Res.string.WalletConnect_SignMessageRequest_ShowMessageTitle).uppercase())
    CellUniversalLawrenceSection(buildList {
        add {
            val formatted = formatJson(message)
            caption_leah(
                modifier = Modifier
                    .padding(16.dp)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null
                    ) {
                        clipboard.copyText(formatted)
                        hud.showSuccess(copiedText)
                    },
                text = formatted
            )
        }
    })
}

private fun formatJson(text: String): String {
    val json = StringBuilder()
    var indentString = ""
    for (element in text) {
        when (element) {
            '{', '[' -> {
                json.append("\n$indentString$element\n")
                indentString += "\t"
                json.append(indentString)
            }

            '}', ']' -> {
                indentString = indentString.replaceFirst("\t".toRegex(), "")
                json.append("\n$indentString$element")
            }

            ',' -> json.append("$element\n$indentString")
            else -> json.append(element)
        }
    }
    return json.toString()
}
