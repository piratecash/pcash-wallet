package cash.p.terminal.feature.logging.detail

import cash.p.terminal.feature.logging.history.LoginRecordViewItem
import org.jetbrains.compose.resources.StringResource

data class LoggingDetailUiState(
    val saveLabel: StringResource,
    val records: List<LoginRecordViewItem> = emptyList(),
    val selectedId: Long = 0L,
    val closeScreen: Boolean = false
) {
    val currentRecord: LoginRecordViewItem?
        get() = records.find { it.id == selectedId }
}
