package cash.p.terminal.premium.di

import cash.p.terminal.premium.data.price.PremiumDailyPriceProvider
import cash.p.terminal.premium.data.repository.PremiumUserRepository
import cash.p.terminal.premium.domain.reserve.PremiumReserveService
import cash.p.terminal.premium.domain.reserve.PremiumReserveServiceImpl
import cash.p.terminal.premium.domain.rule.DailyPriceSource
import cash.p.terminal.premium.domain.status.PremiumChain
import cash.p.terminal.premium.domain.status.PremiumStatusEvaluator
import cash.p.terminal.premium.domain.status.PremiumStatusEvaluatorImpl
import cash.p.terminal.premium.domain.status.TokenPremiumSource
import cash.p.terminal.premium.domain.usecase.ActivateTrialPremiumUseCase
import cash.p.terminal.premium.domain.usecase.CheckAdapterPremiumBalanceUseCase
import cash.p.terminal.premium.domain.usecase.CheckAdapterPremiumBalanceUseCaseImpl
import cash.p.terminal.premium.domain.usecase.CheckTrialPremiumUseCase
import cash.p.terminal.premium.domain.usecase.GetBnbAddressUseCase
import cash.p.terminal.premium.domain.usecase.GetBnbAddressUseCaseImpl
import cash.p.terminal.premium.domain.usecase.GetPremiumOverviewUseCase
import cash.p.terminal.premium.domain.usecase.GetPremiumOverviewUseCaseImpl
import cash.p.terminal.premium.domain.usecase.SeedToEvmAddressUseCase
import org.koin.core.module.Module
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module
import kotlin.time.Clock

const val PREMIUM_IS_DEBUG_QUALIFIER = "premiumIsDebug"

val premiumReserveModule = module {
    singleOf(::PremiumChain)
    singleOf(::PremiumStatusEvaluatorImpl) bind PremiumStatusEvaluator::class
    singleOf(::GetBnbAddressUseCaseImpl) bind GetBnbAddressUseCase::class
    factoryOf(::SeedToEvmAddressUseCase)
    factory {
        CheckTrialPremiumUseCase(get(), get(), get(), get(named(PREMIUM_IS_DEBUG_QUALIFIER)))
    }
    factoryOf(::PremiumReserveServiceImpl) bind PremiumReserveService::class
}

val featurePremiumModule = module {
    includes(platformPremiumModule(), premiumReserveModule)

    // Repositories
    factoryOf(::PremiumUserRepository)
    single<DailyPriceSource> { PremiumDailyPriceProvider(get(), get(), get(), get(), Clock.System) }
    singleOf(::TokenPremiumSource)
    factoryOf(::GetPremiumOverviewUseCaseImpl) bind GetPremiumOverviewUseCase::class

    // Use Cases
    singleOf(::CheckAdapterPremiumBalanceUseCaseImpl) bind CheckAdapterPremiumBalanceUseCase::class
    factoryOf(::ActivateTrialPremiumUseCase)
}

/** Platform storage, settings, hardware seam and when the premium warm-up starts. */
internal expect fun platformPremiumModule(): Module
