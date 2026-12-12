package cash.p.terminal.ui.compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.body_grey
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.plateBackground
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.entities.Coin

/** [selected] is null when the row is not one of several choices. */
@Composable
fun CoinBadgeRow(
    coin: Coin,
    badge: String?,
    value: String,
    modifier: Modifier = Modifier,
    valueDimmed: Boolean = false,
    selected: Boolean? = null,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(12.dp)
    val colors = ComposeAppTheme.colors
    val borderColor = if (selected == true) colors.brandDefault else colors.borderDefault
    val clickModifier = if (onClick != null) {
        Modifier.clickable(onClick = onClick).semantics { selected?.let { this.selected = it } }
    } else {
        Modifier
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(plateBackground())
            .border(1.dp, borderColor, shape)
            .then(clickModifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoinImage(coin = coin, modifier = Modifier.size(24.dp))
        HSpacer(12.dp)
        body_leah(text = coin.code)
        badge?.let {
            Badge(modifier = Modifier.padding(start = 8.dp), text = it)
        }
        Spacer(Modifier.weight(1f))
        if (valueDimmed) body_grey(text = value) else body_leah(text = value)
    }
}

@Preview
@Composable
private fun CoinBadgeRowPreview() {
    val coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC")
    ComposeAppTheme {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CoinBadgeRow(coin = coin, badge = "TRANSPARENT", value = "≈ 5.7812")
            CoinBadgeRow(coin = coin, badge = "UNIFIED", value = "≈ 5.7812", selected = true, onClick = {})
            CoinBadgeRow(coin = coin, badge = "SHIELDED", value = "Unavailable", valueDimmed = true)
        }
    }
}
