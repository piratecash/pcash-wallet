package cash.p.terminal.featureStacking.di

import cash.p.terminal.core.managers.StackingManager
import cash.p.terminal.featureStacking.ui.calculatorScreen.CalculatorViewModel
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StackingCoinViewModel
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StakingClock
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StakingDateFormatter
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StakingDisplayMapper
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StakingPriceProvider
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StakingWalletSource
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.SystemStakingClock
import cash.p.terminal.featureStacking.ui.staking.StackingViewModel
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.bind
import org.koin.dsl.module

val featureStackingModule = module {
    singleOf(::StackingManager)
    singleOf(::StakingPriceProvider)
    singleOf(::StakingDateFormatter)
    singleOf(::SystemStakingClock) bind StakingClock::class
    viewModel { params -> StackingViewModel(params.getOrNull()) }
    singleOf(::StakingWalletSource)
    singleOf(::StakingDisplayMapper)
    viewModel { params ->
        StackingCoinViewModel(
            type = params.get(),
            walletSource = get(),
            piratePlaceRepository = get(),
            priceProvider = get(),
            currencyManager = get(),
            balanceHiddenManager = get(),
            checkPremiumUseCase = get(),
            dispatcherProvider = get(),
            mapper = get(),
        )
    }
    viewModelOf(::CalculatorViewModel)
}
