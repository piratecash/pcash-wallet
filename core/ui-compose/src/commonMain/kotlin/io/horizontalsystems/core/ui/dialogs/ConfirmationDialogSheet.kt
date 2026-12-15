package io.horizontalsystems.core.ui.dialogs

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp
import cash.p.terminal.navigation.BottomSheetDismissHandler
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_attention_24
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.SheetButtons
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

class ConfirmationDialogSheet(
    private val title: String,
    private val icon: DrawableResource?,
    private val warningTitle: String?,
    private val warningText: String?,
    private val actionButtonTitle: String?,
    private val transparentButtonTitle: String?,
    private val listener: Listener,
    private val iconTint: Color? = null,
) : HSBottomSheet(DesktopPresentation.Window(closeOnClickOutside = true)) {

    interface Listener {
        fun onActionButtonClick() {}
        fun onTransparentButtonClick() {}
        fun onCancelButtonClick() {}
    }

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        BottomSheetDismissHandler {
            listener.onCancelButtonClick()
            navigation.navigateUpSafely()
        }
        BottomSheetHeader(
            iconPainter = painterResource(icon ?: Res.drawable.ic_attention_24),
            iconTint = ColorFilter.tint(iconTint ?: ComposeAppTheme.colors.statusWarning),
            title = title,
            onCloseClick = {
                listener.onCancelButtonClick()
                navigation.navigateUpSafely()
            },
        ) {
            ConfirmationDialogBody(
                warningTitle = warningTitle,
                warningText = warningText,
                actionButtonTitle = actionButtonTitle,
                transparentButtonTitle = transparentButtonTitle,
                onActionButtonClick = {
                    listener.onActionButtonClick()
                    navigation.navigateUpSafely()
                },
                onTransparentButtonClick = {
                    listener.onTransparentButtonClick()
                    navigation.navigateUpSafely()
                },
            )
        }
    }
}

@Composable
fun ConfirmationDialog(
    title: String,
    iconPainter: Painter?,
    warningTitle: String?,
    warningText: String?,
    actionButtonTitle: String?,
    transparentButtonTitle: String?,
    onCloseClick: () -> Unit,
    onActionButtonClick: () -> Unit,
    onTransparentButtonClick: () -> Unit,
) {
    BottomSheetHeader(
        iconPainter = iconPainter ?: painterResource(Res.drawable.ic_attention_24),
        iconTint = ColorFilter.Companion.tint(ComposeAppTheme.colors.statusWarning),
        title = title,
        onCloseClick = onCloseClick
    ) {
        ConfirmationDialogBody(
            warningTitle = warningTitle,
            warningText = warningText,
            actionButtonTitle = actionButtonTitle,
            transparentButtonTitle = transparentButtonTitle,
            onActionButtonClick = onActionButtonClick,
            onTransparentButtonClick = onTransparentButtonClick,
        )
    }
}

@Composable
private fun ColumnScope.ConfirmationDialogBody(
    warningTitle: String?,
    warningText: String?,
    actionButtonTitle: String?,
    transparentButtonTitle: String?,
    onActionButtonClick: () -> Unit,
    onTransparentButtonClick: () -> Unit,
) {
    warningText?.let {
        TextImportantWarning(
            title = warningTitle,
            modifier = Modifier.Companion.padding(horizontal = 16.dp, vertical = 12.dp),
            text = it
        )
        Spacer(Modifier.Companion.height(8.dp))
    }
    val buttonModifier = Modifier.Companion
        .fillMaxWidth()
        .padding(start = 24.dp, top = 12.dp, end = 24.dp)
    val actionButton: (@Composable (Modifier) -> Unit)? = actionButtonTitle?.let { title ->
        { modifier -> ButtonPrimaryYellow(modifier = modifier, title = title, onClick = onActionButtonClick) }
    }
    val transparentButton: (@Composable (Modifier) -> Unit)? = transparentButtonTitle?.let { title ->
        { modifier ->
            ButtonPrimaryTransparent(modifier = modifier, title = title, onClick = onTransparentButtonClick)
        }
    }
    if (actionButton != null && transparentButton != null) {
        SheetButtons(
            primary = actionButton,
            secondary = transparentButton,
            primaryModifier = buttonModifier,
            secondaryModifier = buttonModifier,
        )
    } else {
        actionButton?.invoke(buttonModifier)
        transparentButton?.invoke(buttonModifier)
    }
    Spacer(Modifier.Companion.height(32.dp))
}
