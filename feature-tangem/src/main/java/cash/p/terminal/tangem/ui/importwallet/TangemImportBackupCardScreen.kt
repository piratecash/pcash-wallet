package cash.p.terminal.tangem.ui.importwallet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.add_backup_card
import cash.p.terminal.resources.add_more_backup_cards
import cash.p.terminal.resources.common_backup_card
import cash.p.terminal.resources.common_origin_card
import cash.p.terminal.resources.finalize_backup
import cash.p.terminal.resources.ic_check_24
import cash.p.terminal.resources.ic_checkmark_24
import cash.p.terminal.resources.ic_plus_20
import cash.p.terminal.resources.img_tangem_import_card
import cash.p.terminal.resources.more_backup_devices
import cash.p.terminal.resources.onboarding_subtitle_more_backup_cards
import cash.p.terminal.resources.tangem_import_backup_card_last4
import cash.p.terminal.resources.tangem_import_backup_not_added
import cash.p.terminal.resources.tangem_import_backup_subtitle
import cash.p.terminal.resources.tangem_import_backup_warning
import cash.p.terminal.ui_compose.components.ButtonPrimary
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefaults
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsButtonColors
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.headline1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TangemImportBackupCardScreen(
    isMoreBackupMode: Boolean,
    primaryCardLast4: String,
    isBusy: Boolean,
    onAddBackupClick: () -> Unit,
    onFinishBackupAddingClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (isMoreBackupMode) {
        MoreBackupContent(
            isBusy = isBusy,
            onAddMoreClick = onAddBackupClick,
            onFinalizeBackupClick = onFinishBackupAddingClick,
            modifier = modifier,
        )
    } else {
        FirstBackupContent(
            primaryCardLast4 = primaryCardLast4,
            isBusy = isBusy,
            onAddBackupClick = onAddBackupClick,
            modifier = modifier,
        )
    }
}

@Composable
private fun FirstBackupContent(
    primaryCardLast4: String,
    isBusy: Boolean,
    onAddBackupClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            BackupPairHeroIllustration(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp, bottom = 24.dp),
            )
            headline1_leah(
                text = stringResource(Res.string.common_backup_card),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            )
            VSpacer(10.dp)
            subhead2_grey(
                text = stringResource(Res.string.tangem_import_backup_subtitle),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            )
            VSpacer(20.dp)
            BackupStatusSection(primaryCardLast4 = primaryCardLast4)
            VSpacer(12.dp)
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(Res.string.tangem_import_backup_warning),
            )
            VSpacer(36.dp)
        }

        ButtonsGroupWithShade {
            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                title = stringResource(Res.string.add_backup_card),
                enabled = !isBusy,
                loadingIndicator = isBusy,
                onClick = onAddBackupClick,
            )
        }
    }
}

@Composable
private fun BackupStatusSection(primaryCardLast4: String) {
    CellUniversalLawrenceSection(
        listOf(
            {
                RowUniversal(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_check_24),
                        contentDescription = null,
                        tint = ComposeAppTheme.colors.statusSuccess,
                        modifier = Modifier.size(24.dp),
                    )
                    HSpacer(16.dp)
                    Column {
                        body_leah(text = stringResource(Res.string.common_origin_card))
                        subhead2_grey(
                            text = stringResource(
                                Res.string.tangem_import_backup_card_last4,
                                primaryCardLast4,
                            ),
                        )
                    }
                }
            },
            {
                RowUniversal(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Box(
                        modifier = Modifier.size(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .border(1.5.dp, ComposeAppTheme.colors.iconSecondary, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_plus_20),
                                contentDescription = null,
                                tint = ComposeAppTheme.colors.iconSecondary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    HSpacer(16.dp)
                    Column {
                        body_leah(text = stringResource(Res.string.common_backup_card))
                        subhead2_grey(text = stringResource(Res.string.tangem_import_backup_not_added))
                    }
                }
            },
        ),
    )
}

@Composable
private fun MoreBackupContent(
    isBusy: Boolean,
    onAddMoreClick: () -> Unit,
    onFinalizeBackupClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            headline1_leah(
                text = stringResource(Res.string.more_backup_devices),
                textAlign = TextAlign.Center,
            )
            VSpacer(12.dp)
            subhead2_grey(
                text = stringResource(Res.string.onboarding_subtitle_more_backup_cards),
                textAlign = TextAlign.Center,
            )
        }

        ButtonsGroupWithShade {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            ) {
                MoreBackupActionButton(
                    title = stringResource(Res.string.add_more_backup_cards),
                    buttonColors = ButtonPrimaryDefaults.filledColors(
                        background = ComposeAppTheme.colors.buttonPrimaryNeutralBackground,
                        content = ComposeAppTheme.colors.buttonPrimaryNeutralContent,
                    ),
                    enabled = !isBusy,
                    onClick = onAddMoreClick,
                )
                VSpacer(12.dp)
                MoreBackupActionButton(
                    title = stringResource(Res.string.finalize_backup),
                    buttonColors = ButtonPrimaryDefaults.filledColors(
                        background = ComposeAppTheme.colors.brandDefault,
                        content = ComposeAppTheme.colors.buttonPrimaryBrandContent,
                    ),
                    enabled = !isBusy,
                    loadingIndicator = isBusy,
                    onClick = onFinalizeBackupClick,
                )
            }
        }
    }
}

@Composable
private fun MoreBackupActionButton(
    title: String,
    buttonColors: HsButtonColors,
    enabled: Boolean,
    onClick: () -> Unit,
    loadingIndicator: Boolean = false,
) {
    ButtonPrimary(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        buttonColors = buttonColors,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
    ) {
        if (loadingIndicator) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = ComposeAppTheme.colors.textSecondary,
                strokeWidth = 2.dp,
            )
            HSpacer(8.dp)
        }
        Text(
            text = title,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BackupPairHeroIllustration(modifier: Modifier = Modifier) {
    val dashColor = ComposeAppTheme.colors.brandDefault

    Row(
        modifier = modifier.height(126.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrimaryCardVerifiedThumb()
        HSpacer(10.dp)
        Canvas(
            modifier = Modifier
                .offset(y = 8.dp)
                .size(width = 140.dp, height = 88.dp)
                .graphicsLayer { rotationZ = 6f },
        ) {
            val dash = 6.dp.toPx()
            val gap = 5.dp.toPx()
            drawRoundRect(
                color = dashColor,
                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, gap), 0f),
                ),
            )
        }
    }
}

@Composable
private fun PrimaryCardVerifiedThumb() {
    val cardShape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .offset(y = (-6).dp)
            .size(width = 140.dp, height = 88.dp),
    ) {
        Image(
            painter = painterResource(Res.drawable.img_tangem_import_card),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = -6f }
                .shadow(elevation = 6.dp, shape = cardShape, clip = false)
                .clip(cardShape)
                .border(1.dp, ComposeAppTheme.colors.borderDefault, cardShape),
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 4.dp, y = (-6).dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(ComposeAppTheme.colors.statusSuccess),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_checkmark_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.buttonPrimaryBrandContent,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TangemImportBackupCardFirstPreview() {
    ComposeAppTheme(darkTheme = true) {
        Box(modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            TangemImportBackupCardScreen(
                isMoreBackupMode = false,
                primaryCardLast4 = "4821",
                isBusy = false,
                onAddBackupClick = {},
                onFinishBackupAddingClick = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TangemImportBackupCardMorePreview() {
    ComposeAppTheme(darkTheme = true) {
        Box(modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            TangemImportBackupCardScreen(
                isMoreBackupMode = true,
                primaryCardLast4 = "4821",
                isBusy = false,
                onAddBackupClick = {},
                onFinishBackupAddingClick = {},
            )
        }
    }
}
