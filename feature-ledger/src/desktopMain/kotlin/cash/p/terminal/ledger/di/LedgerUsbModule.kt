package cash.p.terminal.ledger.di

import cash.p.terminal.ledger.domain.LedgerAttachments
import cash.p.terminal.ledger.domain.LedgerConnector
import cash.p.terminal.ledger.usb.DesktopHidBus
import cash.p.terminal.ledger.usb.DesktopLedgerAttachments
import cash.p.terminal.ledger.usb.DesktopLedgerConnector
import cash.p.terminal.ledger.usb.NativeDesktopHidBus
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

val ledgerUsbModule = module {
    single<DesktopHidBus> { NativeDesktopHidBus }
    singleOf(::DesktopLedgerConnector) bind LedgerConnector::class
    singleOf(::DesktopLedgerAttachments) bind LedgerAttachments::class
}
