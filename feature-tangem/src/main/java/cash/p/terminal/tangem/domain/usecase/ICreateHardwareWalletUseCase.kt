package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.wallet.AccountType
import com.tangem.common.card.Card

interface ICreateHardwareWalletUseCase {
    suspend operator fun invoke(
        accountName: String,
        scanResponse: ScanResponse,
        backupStatus: Card.BackupStatus? = scanResponse.card.backupStatus,
    ): AccountType.HardwareCard
}
