package cash.p.terminal.feature.miniapp.ui.connect.screens

import cash.p.terminal.feature.miniapp.domain.model.CoinType
import cash.p.terminal.feature.miniapp.domain.model.SpecialProposalData
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpecialProposalUiStateTest {

    @Test
    fun buyCoin_statsTabOfCoinNotMissing_offersNothingToBuy() {
        assertNull(state(missing = emptyList(), selected = CoinType.COSA).buyCoin)
        assertNull(state(missing = listOf(CoinType.COSA), selected = CoinType.PIRATE).buyCoin)
        assertEquals(CoinType.COSA, state(missing = listOf(CoinType.COSA), selected = CoinType.COSA).buyCoin)
    }

    private fun state(missing: List<CoinType>, selected: CoinType) = SpecialProposalUiState(
        data = SpecialProposalData(
            guaranteedBonus = 1,
            guaranteedBonusFiat = "",
            pirateNotEnough = "",
            pirateNotEnoughFiat = "",
            pirateRoi = "",
            pirateMonthlyIncome = "",
            pirateMonthlyIncomeFiat = "",
            cosaNotEnough = "",
            cosaNotEnoughFiat = "",
            cosaRoi = "",
            cosaMonthlyIncome = "",
            cosaMonthlyIncomeFiat = "",
            missingCoins = missing,
            hasPremium = missing.isEmpty(),
        ),
        selectedTab = selected,
    )
}
