package cash.p.terminal.tangem.ui.importwallet

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Button_Continue
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_card
import cash.p.terminal.resources.ic_globe
import cash.p.terminal.resources.icon_warning_2_20
import cash.p.terminal.resources.img_tangem_import_card
import cash.p.terminal.resources.tangem_import_intro_req_cards
import cash.p.terminal.resources.tangem_import_intro_req_internet
import cash.p.terminal.resources.tangem_import_intro_req_nfc
import cash.p.terminal.resources.tangem_import_intro_requirements_header
import cash.p.terminal.resources.tangem_import_intro_subtitle
import cash.p.terminal.resources.tangem_import_intro_title
import cash.p.terminal.resources.tangem_import_intro_warning_body
import cash.p.terminal.resources.tangem_import_warning_title
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.TextImportant
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.headline1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TangemImportIntroScreen(
    onContinueClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            TangemIntroHeroIllustration(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 16.dp),
            )
            headline1_leah(
                text = stringResource(Res.string.tangem_import_intro_title),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            )
            VSpacer(10.dp)
            subhead2_grey(
                text = stringResource(Res.string.tangem_import_intro_subtitle),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            )
            VSpacer(24.dp)
            TangemIntroRequirementsSection()
            VSpacer(16.dp)
            TangemImportAttentionCallout(
                title = stringResource(Res.string.tangem_import_warning_title),
                text = stringResource(Res.string.tangem_import_intro_warning_body),
                isError = false,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            VSpacer(36.dp)
        }

        ButtonsGroupWithShade {
            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                title = stringResource(Res.string.Button_Continue),
                onClick = onContinueClick,
            )
        }
    }
}

@Composable
internal fun TangemImportAttentionCallout(
    title: String,
    text: String,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    val accentColor = if (isError) {
        ComposeAppTheme.colors.statusError
    } else {
        ComposeAppTheme.colors.statusWarning
    }
    val backgroundColor = if (isError) {
        ComposeAppTheme.colors.statusError20
    } else {
        ComposeAppTheme.colors.statusWarning20
    }
    TextImportant(
        modifier = modifier,
        borderColor = accentColor,
        backgroundColor = backgroundColor,
        textColor = ComposeAppTheme.colors.textPrimary,
        iconColor = accentColor,
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(Res.drawable.icon_warning_2_20),
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp),
                )
                HSpacer(6.dp)
                Text(
                    text = title,
                    color = ComposeAppTheme.colors.textPrimary,
                    style = ComposeAppTheme.typography.subhead2.copy(fontWeight = FontWeight.Bold),
                )
            }
            VSpacer(4.dp)
            subhead2_leah(text = text)
        }
    }
}

@Composable
private fun TangemIntroRequirementsSection() {
    HeaderText(text = stringResource(Res.string.tangem_import_intro_requirements_header))
    CellUniversalLawrenceSection(
        listOf(
            {
                RequirementRow(
                    iconRes = Res.drawable.ic_card,
                    title = stringResource(Res.string.tangem_import_intro_req_cards),
                )
            },
            {
                RequirementRow(
                    iconRes = Res.drawable.ic_globe,
                    title = stringResource(Res.string.tangem_import_intro_req_internet),
                )
            },
            {
                RequirementRow(
                    iconRes = Res.drawable.ic_card,
                    title = stringResource(Res.string.tangem_import_intro_req_nfc),
                )
            },
        ),
    )
}

@Composable
private fun TangemIntroHeroIllustration(modifier: Modifier = Modifier) {
    val cardShape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier.height(128.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(Res.drawable.img_tangem_import_card),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .offset(x = 26.dp, y = (-6).dp)
                .size(width = 145.dp, height = 91.dp)
                .graphicsLayer { rotationZ = 6f }
                .shadow(elevation = 6.dp, shape = cardShape, clip = false)
                .clip(cardShape)
                .border(1.dp, ComposeAppTheme.colors.borderDefault, cardShape),
        )
        Image(
            painter = painterResource(Res.drawable.img_tangem_import_card),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .offset(x = (-20).dp, y = 6.dp)
                .size(width = 145.dp, height = 91.dp)
                .graphicsLayer { rotationZ = -7f }
                .shadow(elevation = 10.dp, shape = cardShape, clip = false)
                .clip(cardShape)
                .border(1.dp, ComposeAppTheme.colors.borderDefault, cardShape),
        )
    }
}

@Composable
private fun RequirementRow(
    iconRes: DrawableResource,
    title: String,
) {
    RowUniversal(modifier = Modifier.padding(horizontal = 16.dp)) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
            modifier = Modifier.size(24.dp),
        )
        HSpacer(16.dp)
        body_leah(text = title)
    }
}

@Preview(showBackground = true)
@Composable
private fun TangemImportIntroScreenPreview() {
    ComposeAppTheme(darkTheme = true) {
        Box(modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            TangemImportIntroScreen(
                onContinueClick = {},
            )
        }
    }
}
