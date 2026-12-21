package cash.p.terminal.ui_compose.components

import androidx.compose.runtime.staticCompositionLocalOf
import io.horizontalsystems.core.ExternalActivityGuard

val LocalExternalActivityGuard = staticCompositionLocalOf<ExternalActivityGuard?> { null }
