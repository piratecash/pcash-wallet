package io.horizontalsystems.core.ui.dialogs

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource

@Composable
fun ConfirmationDialogBottomSheet(
    title: String,
    icon: Int?,
    warningTitle: String?,
    warningText: String?,
    actionButtonTitle: String?,
    transparentButtonTitle: String?,
    onCloseClick: () -> Unit,
    onActionButtonClick: () -> Unit,
    onTransparentButtonClick: () -> Unit,
) {
    ConfirmationDialogBottomSheet(
        title = title,
        iconPainter = icon?.let { painterResource(it) },
        warningTitle = warningTitle,
        warningText = warningText,
        actionButtonTitle = actionButtonTitle,
        transparentButtonTitle = transparentButtonTitle,
        onCloseClick = onCloseClick,
        onActionButtonClick = onActionButtonClick,
        onTransparentButtonClick = onTransparentButtonClick,
    )
}
