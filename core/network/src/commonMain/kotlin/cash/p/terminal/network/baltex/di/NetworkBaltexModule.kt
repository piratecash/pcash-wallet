package cash.p.terminal.network.baltex.di

import cash.p.terminal.network.baltex.api.BaltexApi
import cash.p.terminal.network.baltex.data.repository.BaltexRepository
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val networkBaltexModule = module {
    singleOf(::BaltexApi)
    singleOf(::BaltexRepository)
}
