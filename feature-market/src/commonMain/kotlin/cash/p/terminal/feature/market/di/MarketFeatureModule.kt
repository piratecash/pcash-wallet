package cash.p.terminal.feature.market.di

import cash.p.terminal.modules.basecurrency.BaseCurrencySettingsViewModel
import cash.p.terminal.modules.chart.ChartIndicatorManager
import cash.p.terminal.modules.coin.page.CoinPageLoader
import cash.p.terminal.modules.coin.page.CoinPageViewModel
import cash.p.terminal.modules.market.data.MarketExtrasRepository
import cash.p.terminal.modules.market.favorites.MarketFavoritesMenuService
import cash.p.terminal.modules.market.finance.FinanceViewModel
import cash.p.terminal.modules.market.home.FavoritesCatalogue
import cash.p.terminal.modules.market.home.MarketHomeViewModel
import cash.p.terminal.modules.market.home.MarketPickViewModel
import cash.p.terminal.modules.market.home.MarketPicksSource
import cash.p.terminal.modules.market.picker.CoinPickerViewModel
import cash.p.terminal.modules.market.settings.MarketHomeSettings
import cash.p.terminal.modules.market.settings.MarketMetricsViewModel
import cash.p.terminal.modules.market.settings.MarketSettingsViewModel
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val marketFeatureModule = module {
    // The clock keeps its default: viewModelOf would ask Koin for every parameter.
    viewModel { MarketHomeViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { params -> MarketPickViewModel(params.get(), params.get(), get(), get(), get(), get()) }
    viewModel { params -> CoinPickerViewModel(params.get(), get(), get(), get(), get()) }
    viewModel { params ->
        CoinPageViewModel(params.get(), get(), get(), get(), get(), get(), get(), get(), get())
    }
    viewModel { params -> FinanceViewModel(params.get(), get(), get(), get(), get(), get(), get()) }
    viewModelOf(::MarketSettingsViewModel)
    viewModelOf(::MarketMetricsViewModel)
    viewModelOf(::BaseCurrencySettingsViewModel)

    singleOf(::ChartIndicatorManager)
    singleOf(::MarketFavoritesMenuService)
    singleOf(::MarketExtrasRepository)
    singleOf(::MarketHomeSettings)
    singleOf(::MarketPicksSource)
    factoryOf(::FavoritesCatalogue)
    factoryOf(::CoinPageLoader)
}
