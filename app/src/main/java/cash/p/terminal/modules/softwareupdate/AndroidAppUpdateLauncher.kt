package cash.p.terminal.modules.softwareupdate

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.modules.softwareupdate.domain.InstallSourceProvider
import cash.p.terminal.network.github.domain.entity.AppRelease

class AndroidAppUpdateLauncher(
    private val installSourceProvider: InstallSourceProvider,
) : AppUpdateLauncher {

    @Composable
    override fun rememberUpdateAction(): (AppRelease?) -> Unit {
        val context = LocalContext.current

        return { release ->
            onUpdateNow(context, installSourceProvider, release)
        }
    }
}

private fun onUpdateNow(
    context: Context,
    installSourceProvider: InstallSourceProvider,
    release: AppRelease?,
) {
    installSourceProvider.updateDestinationUrl(release)?.let { destinationUrl ->
        openUrl(context, destinationUrl)
    }
}

private fun openUrl(context: Context, url: String) {
    tryOrNull { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}
