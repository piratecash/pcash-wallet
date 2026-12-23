package cash.p.terminal.ui_compose.components

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.horizontalsystems.core.ExternalActivityGuard

@Composable
actual fun rememberTextShare(): TextShare {
    val context = LocalContext.current
    val externalActivityGuard = LocalExternalActivityGuard.current
    return remember(context, externalActivityGuard) { IntentTextShare(context, externalActivityGuard) }
}

private class IntentTextShare(
    private val context: Context,
    private val externalActivityGuard: ExternalActivityGuard?,
) : TextShare {
    override val isAvailable = true

    override fun share(text: String) {
        val launch = {
            context.startActivity(Intent().apply {
                action = Intent.ACTION_SEND
                putExtra(Intent.EXTRA_TEXT, text)
                type = "text/plain"
            })
        }
        if (externalActivityGuard != null) {
            externalActivityGuard.runExternalActivity(launch)
        } else {
            launch()
        }
    }
}
