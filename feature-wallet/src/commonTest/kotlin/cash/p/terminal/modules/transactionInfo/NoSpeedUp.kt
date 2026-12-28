package cash.p.terminal.modules.transactionInfo

import io.mockk.every
import io.mockk.mockk

fun noSpeedUp(): SpeedUpAvailability = mockk { every { walletFor(any(), any()) } returns null }
