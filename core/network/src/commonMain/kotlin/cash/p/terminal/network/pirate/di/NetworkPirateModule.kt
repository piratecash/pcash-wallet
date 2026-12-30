package cash.p.terminal.network.pirate.di

import cash.p.terminal.network.pirate.api.CoinsListApi
import cash.p.terminal.network.pirate.api.FeatureFlagsApi
import cash.p.terminal.network.pirate.api.PirateApi
import cash.p.terminal.network.pirate.api.PlaceApi
import cash.p.terminal.network.pirate.api.PlaceMarketsApi
import cash.p.terminal.network.pirate.domain.repository.CoinsListRepository
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import cash.p.terminal.network.pirate.data.mapper.CoinsListMapper
import cash.p.terminal.network.pirate.data.mapper.MasterNodesMapper
import cash.p.terminal.network.pirate.data.mapper.PiratePlaceMapper
import cash.p.terminal.network.pirate.data.mapper.PlaceMarketsMapper
import cash.p.terminal.network.pirate.data.repository.CoinsListRepositoryImpl
import cash.p.terminal.network.pirate.data.repository.MasterNodesRepositoryImpl
import cash.p.terminal.network.pirate.data.repository.PiratePlaceRepositoryImpl
import cash.p.terminal.network.pirate.data.repository.PlaceMarketsRepositoryImpl
import cash.p.terminal.network.pirate.domain.repository.MasterNodesRepository
import cash.p.terminal.network.pirate.domain.useCase.FiatCurrencyRateService
import cash.p.terminal.network.pirate.domain.useCase.GetChangeNowAssociatedCoinTickerUseCase
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

const val PREMIUM_API_BASE_URL_QUALIFIER = "premiumApiBaseUrl"

val networkPirateModule = module {
    factoryOf(::PirateApi)
    single {
        PlaceApi(
            httpClient = get(),
            appHeadersProvider = get(),
            premiumApiBaseUrl = get(named(PREMIUM_API_BASE_URL_QUALIFIER)),
        )
    }
    single {
        FeatureFlagsApi(
            httpClient = get(),
            appHeadersProvider = get(),
            premiumApiBaseUrl = get(named(PREMIUM_API_BASE_URL_QUALIFIER)),
        )
    }
    singleOf(::PlaceMarketsApi)
    factoryOf(::MasterNodesRepositoryImpl) bind MasterNodesRepository::class
    factoryOf(::PiratePlaceRepositoryImpl) bind PiratePlaceRepository::class
    singleOf(::PlaceMarketsRepositoryImpl) bind PlaceMarketsRepository::class
    factoryOf(::CoinsListApi)
    factoryOf(::CoinsListRepositoryImpl) bind CoinsListRepository::class
    factoryOf(::MasterNodesMapper)
    factoryOf(::PiratePlaceMapper)
    factoryOf(::PlaceMarketsMapper)
    factoryOf(::CoinsListMapper)
    factoryOf(::GetChangeNowAssociatedCoinTickerUseCase)
    single { FiatCurrencyRateService(piratePlaceRepository = get()) }
}
