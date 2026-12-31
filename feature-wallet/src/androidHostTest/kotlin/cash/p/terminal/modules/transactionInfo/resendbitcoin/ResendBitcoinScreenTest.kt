package cash.p.terminal.modules.transactionInfo.resendbitcoin

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.providers.FeeSpeed
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.modules.fee.FeeSpeedOption
import cash.p.terminal.modules.fee.FeeSpeedUiState
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.TransactionInfoOptions_SpeedUp_Button
import cash.p.terminal.resources.TransactionInfoOptions_SpeedUp_Title
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.WalletFactory
import io.horizontalsystems.bitcoincore.models.FeeRate
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w320dp-h640dp")
class ResendBitcoinScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val token = WalletFactory.previewWallet().token

    private var state by mutableStateOf(state())

    @Test
    fun reducedAmount_speedChosenInExpandedList_scrollsToWarning() {
        state = state(expanded = true)
        setContent()
        composeTestRule.onNodeWithText("+$SURCHARGE").assertIsNotDisplayed()

        state = state.copy(reducedAmount = reducedAmount)

        assertWarningAboveButton()
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    fun reducedAmount_screenOpens_scrollsToWarning() {
        state = state().copy(reducedAmount = reducedAmount)

        setContent()

        assertWarningAboveButton()
    }

    private fun setContent() = composeTestRule.setContent {
        ComposeAppTheme {
            ResendBitcoinScreen(state, HSNavigation(NavBackStack()), {}, {}, {}, {})
        }
    }

    private fun assertWarningAboveButton() {
        val warning = composeTestRule.onNodeWithText(reducedAmount.amount, substring = true)
        val button = composeTestRule.onNodeWithText(BUTTON)
        assertTrue(warning.getUnclippedBoundsInRoot().bottom < button.getUnclippedBoundsInRoot().top - SHADE)
    }

    private fun state(expanded: Boolean = false) = ResendBitcoinUiState(
        titleResId = Res.string.TransactionInfoOptions_SpeedUp_Title,
        sendButtonTitleResId = Res.string.TransactionInfoOptions_SpeedUp_Button,
        blockchainType = token.blockchainType,
        coinValue = TransactionValue.CoinValue(token, BigDecimal("0.05")),
        amount = "0.05 BTC",
        fiatAmount = null,
        address = null,
        contact = null,
        lockTimeInterval = null,
        replacedTransactionsCount = 1,
        currentFee = "0.00000564 BTC",
        currentFeeRate = null,
        feeSpeed = FeeSpeedUiState(
            selectedSpeed = FeeSpeed.Fast,
            feeRate = "24",
            fee = "0.00003384 BTC",
            options = FeeSpeed.entries.map { FeeSpeedOption(it, "24", "0.00003384 BTC") },
            choiceEnabled = true,
            expanded = expanded,
        ),
        surcharge = "+$SURCHARGE",
        reducedAmount = null,
        feeRate = FeeRate.perVByte(24),
        feeCaution = null,
        ledgerTaprootCaution = null,
        canResend = true,
        sendResult = null,
    )

    private companion object {
        val reducedAmount = ReducedAmount("0.04998872 BTC", "0.05 BTC")
        val SHADE = 24.dp
        const val BUTTON = "Resend"
        const val SURCHARGE = "0.0000282 BTC"
    }
}
