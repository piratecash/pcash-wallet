package cash.p.terminal.tangem.ui.importwallet

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.common_origin_card
import cash.p.terminal.resources.ic_card
import cash.p.terminal.resources.img_tangem_import_card
import cash.p.terminal.resources.scan_tangem_card
import cash.p.terminal.resources.tangem_import_primary_subtitle
import cash.p.terminal.resources.tangem_import_resume_primary_subtitle
import cash.p.terminal.resources.tangem_import_resume_primary_title
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.headline1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TangemImportPrimaryCardScreen(
    isResumeMode: Boolean,
    accountName: String,
    primaryCardLast4: String,
    isBusy: Boolean,
    onScanClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = if (isResumeMode) {
        stringResource(Res.string.tangem_import_resume_primary_title)
    } else {
        stringResource(Res.string.common_origin_card)
    }
    val subtitle = if (isResumeMode) {
        stringResource(Res.string.tangem_import_resume_primary_subtitle, primaryCardLast4)
    } else {
        stringResource(Res.string.tangem_import_primary_subtitle, accountName)
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.weight(0.6f))
            PrimaryTapHeroIllustration()
            VSpacer(28.dp)
            headline1_leah(
                text = title,
                textAlign = TextAlign.Center,
            )
            VSpacer(12.dp)
            subhead2_grey(
                text = subtitle,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.weight(1f))
            VSpacer(24.dp)
        }

        ButtonsGroupWithShade {
            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                title = stringResource(Res.string.scan_tangem_card),
                enabled = !isBusy,
                loadingIndicator = isBusy,
                onClick = onScanClick,
            )
        }
    }
}

@Composable
private fun PrimaryTapHeroIllustration(modifier: Modifier = Modifier) {
    val phoneShape = RoundedCornerShape(24.dp)
    val cardShape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(244.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 148.dp, height = 220.dp)
                .clip(phoneShape)
                .border(1.5.dp, ComposeAppTheme.colors.borderDefault, phoneShape),
            contentAlignment = Alignment.TopCenter,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_card),
                contentDescription = null,
                tint = ComposeAppTheme.colors.brandDefault,
                modifier = Modifier
                    .padding(top = 28.dp)
                    .size(width = 36.dp, height = 25.dp),
            )
        }
        Image(
            painter = painterResource(Res.drawable.img_tangem_import_card),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .offset(x = (-9).dp, y = 43.dp)
                .size(width = 176.dp, height = 111.dp)
                .graphicsLayer { rotationZ = -7f }
                .shadow(elevation = 8.dp, shape = cardShape, clip = false)
                .clip(cardShape)
                .border(1.dp, ComposeAppTheme.colors.borderDefault, cardShape),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun TangemImportPrimaryCardScreenPreview() {
    ComposeAppTheme(darkTheme = true) {
        Box(modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            TangemImportPrimaryCardScreen(
                isResumeMode = false,
                accountName = "Кошелёк 1",
                primaryCardLast4 = "4821",
                isBusy = false,
                onScanClick = {},
            )
        }
    }
}
