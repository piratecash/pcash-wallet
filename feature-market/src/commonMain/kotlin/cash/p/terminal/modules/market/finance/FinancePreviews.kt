package cash.p.terminal.modules.market.finance

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

private val samples = FinanceSamples

@Composable
private fun Themed(content: @Composable () -> Unit) = ComposeAppTheme(content = content)

@Preview(heightDp = 800)
@Composable
private fun PortfolioPreview() = Themed { FinanceScreen(samples.portfolioTab, FinanceActions()) }

@Preview(heightDp = 800)
@Composable
private fun PortfolioHiddenBalancePreview() = Themed { FinanceScreen(samples.hiddenBalance, FinanceActions()) }

@Preview
@Composable
private fun PortfolioEmptyPreview() = Themed { FinanceScreen(samples.noCoins, FinanceActions()) }

@Preview
@Composable
private fun PortfolioLoadingPreview() = Themed { FinanceScreen(samples.loadingPortfolio, FinanceActions()) }

@Preview(heightDp = 800)
@Composable
private fun PortfolioMarketErrorPreview() = Themed { FinanceScreen(samples.portfolioMarketError, FinanceActions()) }

@Preview(heightDp = 800)
@Composable
private fun EcosystemPreview() = Themed { FinanceScreen(samples.pcashTab, FinanceActions()) }

@Preview
@Composable
private fun EcosystemLoadingPreview() = Themed { FinanceScreen(samples.loadingEcosystem, FinanceActions()) }

@Preview
@Composable
private fun EcosystemErrorPreview() = Themed { FinanceScreen(samples.ecosystemError, FinanceActions()) }
