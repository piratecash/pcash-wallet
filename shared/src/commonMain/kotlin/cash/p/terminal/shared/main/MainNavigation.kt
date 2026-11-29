package cash.p.terminal.shared.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Balance_Title
import cash.p.terminal.resources.Market_Title
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Settings_Title
import cash.p.terminal.resources.Transactions_Title
import cash.p.terminal.resources.ic_market_24
import cash.p.terminal.resources.ic_settings
import cash.p.terminal.resources.ic_transactions
import cash.p.terminal.resources.ic_wallet_24
import cash.p.terminal.ui_compose.components.AlertDot
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val MainDestination.resources: MainDestinationResources
    get() = when (this) {
        MainDestination.Balance -> MainDestinationResources(
            Res.string.Balance_Title,
            Res.drawable.ic_wallet_24
        )

        MainDestination.Transactions -> MainDestinationResources(
            Res.string.Transactions_Title,
            Res.drawable.ic_transactions
        )

        MainDestination.Market -> MainDestinationResources(
            Res.string.Market_Title,
            Res.drawable.ic_market_24
        )

        MainDestination.Settings -> MainDestinationResources(
            Res.string.Settings_Title,
            Res.drawable.ic_settings
        )
    }

internal const val MAIN_DESTINATION_ALERT_TAG = "main_destination_alert"

/** On the icon's top-end corner as on Android; M3 BadgedBox takes an 8dp dot for a text badge. */
@Composable
private fun BoxScope.MainDestinationAlertDot() {
    AlertDot(
        Modifier
            .align(Alignment.TopEnd)
            .offset(x = ALERT_DOT_OVERHANG, y = -ALERT_DOT_OVERHANG)
            .testTag(MAIN_DESTINATION_ALERT_TAG)
    )
}

private val ALERT_DOT_OVERHANG = 4.dp

private data class MainDestinationResources(
    val title: StringResource,
    val icon: DrawableResource,
)

@Composable
fun MainDestinationTitle(destination: MainDestination): String =
    stringResource(destination.resources.title)

@Composable
fun MainDestinationIcon(
    destination: MainDestination,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    Icon(
        painter = painterResource(destination.resources.icon),
        contentDescription = contentDescription,
        modifier = modifier,
    )
}

@Composable
fun MainNavigation(
    destinations: List<MainDestination>,
    selectedDestination: MainDestination,
    onDestinationSelect: (MainDestination) -> Unit,
    modifier: Modifier = Modifier,
    alertDestinations: Set<MainDestination> = emptySet(),
    content: @Composable (MainDestination) -> Unit = {},
) {
    val colors = ComposeAppTheme.colors
    val itemColors = NavigationSuiteDefaults.itemColors(
        navigationBarItemColors = NavigationBarItemDefaults.colors(
            selectedIconColor = colors.brandDefault,
            unselectedIconColor = colors.iconSecondary,
        ),
        navigationRailItemColors = NavigationRailItemDefaults.colors(
            selectedIconColor = colors.brandDefault,
            unselectedIconColor = colors.iconSecondary,
        ),
    )
    NavigationSuiteScaffold(
        modifier = modifier,
        navigationSuiteColors = NavigationSuiteDefaults.colors(
            navigationBarContainerColor = colors.backgroundNavigation,
            navigationRailContainerColor = colors.backgroundNavigation,
        ),
        navigationSuiteItems = {
            destinations.forEach { destination ->
                item(
                    selected = destination == selectedDestination,
                    onClick = { onDestinationSelect(destination) },
                    icon = {
                        Box {
                            MainDestinationIcon(destination, MainDestinationTitle(destination))
                            if (destination in alertDestinations) MainDestinationAlertDot()
                        }
                    },
                    colors = itemColors,
                )
            }
        },
    ) {
        content(selectedDestination)
    }
}
