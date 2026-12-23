package cash.p.terminal.feature.wallet

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.modules.activatetoken.ActivateTokenPage
import cash.p.terminal.modules.manageaccounts.ManageAccountsModule
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_rescan_24
import cash.p.terminal.resources.rescan_action
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.components.showNotSupportedOnPlatform
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.ui.dialogs.ConfirmationDialogSheet
import kotlin.reflect.KClass
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** Tangem import entry point and recovery host provided by platforms with NFC hardware. */
interface TangemImportPlatformPages {
    fun transferToTangem(account: Account): HSPage? = null

    @Composable
    fun PendingTangemImportHost(navigation: HSNavigation) = Unit
}

private object NoOpTangemImportPlatformPages : TangemImportPlatformPages

/**
 * Pages and hardware-card flows of the wallet screens that only a platform provides.
 * A `null` page hides its entry, so this is the single place that decides availability.
 */
interface WalletPlatformPages {
    fun hardwareWallet(input: ManageAccountsModule.Input?): HSPage?

    /** The hardware-card option of the add-hardware-wallet screen; nothing where cards are not supported. */
    @Composable
    fun HardwareCardConnect(navigation: HSNavigation, accountName: () -> String, onCreate: () -> Unit)

    /** The Ledger option of the add-hardware-wallet screen; [onSetupFinish] tells whether an account was created. */
    @Composable
    fun LedgerConnect(navigation: HSNavigation, accountName: () -> String, onSetupFinish: (Boolean) -> Unit)

    /** Reports [ResetToFactoryResult]. */
    fun resetToFactory(account: Account): HSPage?

    val tangemImport: TangemImportPlatformPages
        get() = NoOpTangemImportPlatformPages

    fun faq(topic: FaqTopic): HSPage?

    /** The app-icon picker; `null` hides its row in Appearance. */
    fun appIcon(): HSPage?

    /** Hides every Blockchain Status entry when `false`. */
    val isBlockchainStatusAvailable: Boolean
    fun blockchainStatus(blockchain: Blockchain): HSPage?

    fun privacy(): HSPage

    fun openMarkdownOrWeblink(navigation: HSNavigation, url: String)

    /** Scans the card; its access-code recovery page, or `null` when the scan did not succeed. */
    suspend fun accessCodeRecovery(): HSPage?
    suspend fun changeAccessCode()
    suspend fun forgotAccessCode(cardId: String)

    /** Owns the view models the wallet tabs share with their child pages. */
    val mainPage: KClass<out HSPage>

    /** Reports [ActivateTokenResult]. */
    fun activateToken(wallet: Wallet): HSPage? = ActivateTokenPage(wallet)

    /** A warning sheet; [onConfirm] runs when its action button is tapped. */
    fun confirmation(
        title: String,
        warningText: String,
        actionButtonTitle: String,
        transparentButtonTitle: String,
        onConfirm: () -> Unit,
        icon: DrawableResource? = null,
        iconTint: Color? = null,
    ): HSPage? = ConfirmationDialogSheet(
        title = title,
        icon = icon,
        warningTitle = null,
        warningText = warningText,
        actionButtonTitle = actionButtonTitle,
        transparentButtonTitle = transparentButtonTitle,
        listener = object : ConfirmationDialogSheet.Listener {
            override fun onActionButtonClick() = onConfirm()
        },
        iconTint = iconTint,
    )
}

data class ActivateTokenResult(val activated: Boolean)

fun HSNavigation.openFaq(topic: FaqTopic) {
    getKoinInstance<WalletPlatformPages>().faq(topic)?.let { slideFromBottom(it) }
}

/** Click action that asks before a rescan; [onConfirm] runs when the user agrees. */
@Composable
internal fun rescanConfirmation(
    title: String,
    warningText: String,
    navigation: HSNavigation,
    onConfirm: () -> Unit,
): () -> Unit {
    val platformPages = koinInject<WalletPlatformPages>()
    val hud = rememberHudMessenger()
    val actionTitle = stringResource(Res.string.rescan_action)
    val cancelTitle = stringResource(Res.string.Button_Cancel)
    val iconTint = ComposeAppTheme.colors.iconSecondary
    return {
        val confirmation = platformPages.confirmation(
            title = title,
            warningText = warningText,
            actionButtonTitle = actionTitle,
            transparentButtonTitle = cancelTitle,
            onConfirm = onConfirm,
            icon = Res.drawable.ic_rescan_24,
            iconTint = iconTint,
        )
        confirmation?.let(navigation::slideFromBottom) ?: hud.showNotSupportedOnPlatform()
    }
}

data class ResetToFactoryResult(val success: Boolean)

/** Markdown files read by [LocalizedAssetReader] as `<assetPrefix><language>.md`. */
enum class FaqTopic(val assetPrefix: String) {
    MigrationRequired("faq_migration_required_"),
    MigrationRecommended("faq_migration_recommended_"),
    PrivateKeys("faq_private_keys_"),
}
