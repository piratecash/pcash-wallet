package cash.p.terminal.feature.wallet.di

import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.modules.softwareupdate.AppUpdateChecker
import cash.p.terminal.modules.softwareupdate.SoftwareUpdateViewModel
import cash.p.terminal.modules.softwareupdate.changelog.VersionChangelogViewModel
import cash.p.terminal.modules.softwareupdate.domain.CheckAppUpdateUseCase
import cash.p.terminal.modules.softwareupdate.domain.GetReleaseChangelogUseCase
import cash.p.terminal.modules.softwareupdate.domain.GetVersionHistoryUseCase
import cash.p.terminal.modules.softwareupdate.domain.ShouldAutoCheckUseCase
import cash.p.terminal.modules.softwareupdate.domain.SystemTimeProvider
import cash.p.terminal.modules.softwareupdate.domain.TimeProvider
import cash.p.terminal.modules.softwareupdate.history.VersionHistoryViewModel
import cash.p.terminal.network.github.data.GithubApiConfig
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.bind
import org.koin.dsl.module

val softwareUpdateModule = module {
    single {
        GithubApiConfig(
            apiBaseUrl = SharedAppConfig.githubApiBaseUrl,
            rawBaseUrl = SharedAppConfig.githubRawBaseUrl,
            apiProxyBaseUrl = SharedAppConfig.githubApiProxyBaseUrl,
            rawProxyBaseUrl = SharedAppConfig.githubRawProxyBaseUrl,
        )
    }
    singleOf(::SystemTimeProvider) bind TimeProvider::class
    singleOf(::AppUpdateChecker)
    singleOf(::CheckAppUpdateUseCase)
    singleOf(::ShouldAutoCheckUseCase)
    singleOf(::GetVersionHistoryUseCase)
    singleOf(::GetReleaseChangelogUseCase)
    viewModelOf(::SoftwareUpdateViewModel)
    viewModelOf(::VersionHistoryViewModel)
    viewModel { params -> VersionChangelogViewModel(params.get(), get(), get()) }
}
