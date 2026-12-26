package cash.p.terminal.modules.softwareupdate

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.settings.main.SettingsCell
import cash.p.terminal.modules.softwareupdate.domain.ChangelogRequest
import cash.p.terminal.modules.softwareupdate.domain.ChangelogSnippet
import cash.p.terminal.modules.softwareupdate.domain.InstallSource
import cash.p.terminal.modules.softwareupdate.domain.UpdateCheckInterval
import cash.p.terminal.modules.softwareupdate.domain.UpdateStatus
import cash.p.terminal.network.github.domain.entity.AppRelease
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.auto_check_updates
import cash.p.terminal.resources.ic_checkmark_24
import cash.p.terminal.resources.ic_down_24
import cash.p.terminal.resources.update_available_title
import cash.p.terminal.resources.update_check_failed
import cash.p.terminal.resources.update_checking
import cash.p.terminal.resources.update_details
import cash.p.terminal.resources.update_details_ellipsis
import cash.p.terminal.resources.update_improvements_fixes
import cash.p.terminal.resources.update_interval_day
import cash.p.terminal.resources.update_interval_day_full
import cash.p.terminal.resources.update_interval_month
import cash.p.terminal.resources.update_interval_month_full
import cash.p.terminal.resources.update_interval_week
import cash.p.terminal.resources.update_interval_week_full
import cash.p.terminal.resources.update_last_check_date
import cash.p.terminal.resources.update_now
import cash.p.terminal.resources.update_screen_title
import cash.p.terminal.resources.update_source
import cash.p.terminal.resources.update_source_fdroid
import cash.p.terminal.resources.update_source_github
import cash.p.terminal.resources.update_source_google_play
import cash.p.terminal.resources.update_up_to_date
import cash.p.terminal.resources.update_version_label
import cash.p.terminal.resources.version_history_title
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.AppSelectorDialog
import cash.p.terminal.ui_compose.components.AppSelectorItem
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.headline2_leah
import cash.p.terminal.ui_compose.components.micro_disabled
import cash.p.terminal.ui_compose.components.subhead1_grey
import cash.p.terminal.ui_compose.components.subhead2_brand
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.time.Instant
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SoftwareUpdateScreen(
    uiState: SoftwareUpdateUiState,
    onBack: () -> Unit,
    onIntervalChange: (UpdateCheckInterval) -> Unit,
    onRetry: () -> Unit,
    onHistoryClick: () -> Unit,
    onDetailsClick: (ChangelogRequest) -> Unit,
    onUpdateNowClick: (AppRelease?) -> Unit,
) {
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.update_screen_title),
                navigationIcon = { HsBackButton(onClick = onBack) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(top = padding.calculateTopPadding())
                .verticalScroll(rememberScrollState()),
        ) {
            VSpacer(12.dp)
            CellUniversalLawrenceSection(
                listOf {
                    SettingsCell(
                        title = Res.string.version_history_title,
                        value = uiState.currentVersion,
                        onClick = onHistoryClick,
                    )
                },
            )
            VSpacer(12.dp)
            IntervalCell(uiState.interval, onIntervalChange)
            uiState.lastCheckTimestamp?.let { timestamp ->
                subhead2_grey(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    text = stringResource(Res.string.update_last_check_date, lastCheckDateText(timestamp)),
                )
            }

            VSpacer(32.dp)
            UpdateStatusBlock(uiState, onRetry, onDetailsClick, onUpdateNowClick)
            VSpacer(32.dp)
        }
    }
}

@Composable
private fun UpdateStatusBlock(
    uiState: SoftwareUpdateUiState,
    onRetry: () -> Unit,
    onDetailsClick: (ChangelogRequest) -> Unit,
    onUpdateNowClick: (AppRelease?) -> Unit,
) {
    when (val status = uiState.updateStatus) {
        UpdateStatus.Unknown -> CheckingBlock()
        is UpdateStatus.UpToDate -> {
            val detailsClick = if (
                uiState.installSource != InstallSource.GOOGLE_PLAY || status.release != null
            ) {
                { onDetailsClick(status.changelogRequest(uiState.currentVersion)) }
            } else {
                null
            }
            UpToDateBlock(version = uiState.currentVersion, onDetailsClick = detailsClick)
        }

        is UpdateStatus.Available -> AvailableSection(
            status = status,
            installSource = uiState.installSource,
            updateSizeBytes = uiState.updateSizeBytes,
            onDetailsClick = status.release?.let { release ->
                { onDetailsClick(ChangelogRequest.active(release.minor, release.tagName)) }
            },
            onUpdateNowClick = { onUpdateNowClick(status.release) },
        )

        UpdateStatus.Error -> ErrorBlock(onRetry)
    }
}

@Composable
private fun IntervalCell(
    interval: UpdateCheckInterval,
    onIntervalChange: (UpdateCheckInterval) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }

    if (showDialog) {
        AppSelectorDialog(
            title = stringResource(Res.string.auto_check_updates),
            items = UpdateCheckInterval.entries.map { option ->
                AppSelectorItem(
                    title = stringResource(option.fullLabelRes()),
                    selected = option == interval,
                    item = option,
                )
            },
            onDismiss = { showDialog = false },
            onSelect = { selected ->
                onIntervalChange(selected)
                showDialog = false
            },
        )
    }

    CellUniversalLawrenceSection(
        listOf {
            RowUniversal(
                modifier = Modifier.padding(horizontal = 16.dp),
                onClick = { showDialog = true },
            ) {
                body_leah(text = stringResource(Res.string.auto_check_updates), modifier = Modifier.weight(1f))
                subhead1_grey(text = stringResource(interval.labelRes()))
                Icon(
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .size(20.dp),
                    painter = painterResource(Res.drawable.ic_down_24),
                    contentDescription = null,
                    tint = ComposeAppTheme.colors.iconSecondary,
                )
            }
        },
    )
}

@Composable
private fun CheckingBlock() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(40.dp),
            color = ComposeAppTheme.colors.textSecondary,
        )
        VSpacer(16.dp)
        subhead2_grey(text = stringResource(Res.string.update_checking))
    }
}

@Composable
private fun UpToDateBlock(version: String, onDetailsClick: (() -> Unit)?) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(150.dp)
                .clip(CircleShape)
                .background(ComposeAppTheme.colors.surfacePlaceholder),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                modifier = Modifier.size(72.dp),
                painter = painterResource(Res.drawable.ic_checkmark_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.iconSecondary,
            )
        }
        VSpacer(24.dp)
        headline2_leah(text = stringResource(Res.string.update_up_to_date))
        VSpacer(4.dp)
        subhead2_grey(text = stringResource(Res.string.update_version_label, version))
        onDetailsClick?.let {
            VSpacer(12.dp)
            subhead2_brand(
                modifier = Modifier
                    .clickable(onClick = it)
                    .padding(8.dp),
                text = stringResource(Res.string.update_details),
            )
        }
    }
}

@Composable
private fun AvailableSection(
    status: UpdateStatus.Available,
    installSource: InstallSource,
    updateSizeBytes: Long?,
    onDetailsClick: (() -> Unit)?,
    onUpdateNowClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        subhead2_grey(
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
            text = stringResource(Res.string.update_available_title),
        )
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, ComposeAppTheme.colors.borderDefault, RoundedCornerShape(12.dp)),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                AvailableCardHeader(status.release, updateSizeBytes)
                onDetailsClick?.let {
                    VSpacer(20.dp)
                    val snippet = status.changelogSnippet
                    subhead2_grey(
                        text = if (snippet != null) {
                            stringResource(
                                Res.string.update_improvements_fixes,
                                snippet.improvements,
                                snippet.fixes,
                            )
                        } else {
                            stringResource(Res.string.update_available_title)
                        },
                    )
                    VSpacer(4.dp)
                    subhead2_brand(
                        modifier = Modifier
                            .clickable(onClick = it)
                            .padding(vertical = 8.dp),
                        text = stringResource(Res.string.update_details_ellipsis),
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ComposeAppTheme.colors.borderDivider)
            Column(modifier = Modifier.padding(16.dp)) {
                ButtonPrimaryYellow(
                    modifier = Modifier.fillMaxWidth(),
                    title = stringResource(Res.string.update_now),
                    onClick = onUpdateNowClick,
                )
                VSpacer(8.dp)
                micro_disabled(
                    modifier = Modifier.fillMaxWidth(),
                    text = stringResource(Res.string.update_source, stringResource(installSource.labelRes())),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun AvailableCardHeader(release: AppRelease?, updateSizeBytes: Long?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp)),
            painter = rememberAppIconPainter(),
            contentDescription = null,
        )
        Column(modifier = Modifier.padding(start = 16.dp)) {
            val title = if (release != null) {
                stringResource(Res.string.update_version_label, release.version)
            } else {
                stringResource(Res.string.update_available_title)
            }
            body_leah(text = title)
            updateSizeBytes?.let { subhead2_grey(text = shortFileSizeText(it)) }
        }
    }
}

@Composable
private fun ErrorBlock(onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        subhead2_grey(
            text = stringResource(Res.string.update_check_failed),
            textAlign = TextAlign.Center,
        )
        VSpacer(12.dp)
        ButtonPrimaryYellow(
            title = stringResource(Res.string.Button_Retry),
            onClick = onRetry,
        )
    }
}

private fun UpdateCheckInterval.labelRes(): StringResource = when (this) {
    UpdateCheckInterval.DAY -> Res.string.update_interval_day
    UpdateCheckInterval.WEEK -> Res.string.update_interval_week
    UpdateCheckInterval.MONTH -> Res.string.update_interval_month
}

private fun UpdateCheckInterval.fullLabelRes(): StringResource = when (this) {
    UpdateCheckInterval.DAY -> Res.string.update_interval_day_full
    UpdateCheckInterval.WEEK -> Res.string.update_interval_week_full
    UpdateCheckInterval.MONTH -> Res.string.update_interval_month_full
}

private fun InstallSource.labelRes(): StringResource = when (this) {
    InstallSource.GOOGLE_PLAY -> Res.string.update_source_google_play
    InstallSource.FDROID -> Res.string.update_source_fdroid
    InstallSource.OTHER -> Res.string.update_source_github
}

private fun String.toMinor(): String = split('.').take(2).joinToString(".")

private fun UpdateStatus.UpToDate.changelogRequest(currentVersion: String) =
    ChangelogRequest.active(currentVersion.toMinor(), release?.tagName)

@Preview
@Composable
private fun SoftwareUpdateScreenPreview() {
    ComposeAppTheme {
        SoftwareUpdateScreen(
            uiState = SoftwareUpdateUiState(
                currentVersion = "0.58.0",
                interval = UpdateCheckInterval.DAY,
                lastCheckTimestamp = 0L,
                updateStatus = UpdateStatus.UpToDate(release = null),
                installSource = InstallSource.OTHER,
            ),
            onBack = {},
            onIntervalChange = {},
            onRetry = {},
            onHistoryClick = {},
            onDetailsClick = {},
            onUpdateNowClick = {},
        )
    }
}

@Preview
@Composable
private fun SoftwareUpdateScreenUpdatePreview() {
    ComposeAppTheme {
        SoftwareUpdateScreen(
            uiState = SoftwareUpdateUiState(
                currentVersion = "0.58.0",
                interval = UpdateCheckInterval.DAY,
                lastCheckTimestamp = 0L,
                updateStatus = UpdateStatus.Available(
                    release = AppRelease(
                        version = "0.58.0",
                        minor = "0.58",
                        tagName = "v0.58.0-fdroid",
                        publishedAt = Instant.fromEpochMilliseconds(0),
                        htmlUrl = "https://github.com/piratecash/pcash-wallet/releases",
                        assets = emptyList(),
                    ),
                    changelogSnippet = ChangelogSnippet(improvements = 5, fixes = 3)
                ),
                installSource = InstallSource.OTHER,
                updateSizeBytes = 172_337_195L,
            ),
            onBack = {},
            onIntervalChange = {},
            onRetry = {},
            onHistoryClick = {},
            onDetailsClick = {},
            onUpdateNowClick = {},
        )
    }
}
