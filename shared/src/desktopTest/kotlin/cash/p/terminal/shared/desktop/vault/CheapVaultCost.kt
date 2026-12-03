package cash.p.terminal.shared.desktop.vault

import cash.p.terminal.vault.Argon2Params
import io.mockk.every
import io.mockk.mockk
import java.util.Random

/** Argon2 at its floor: the production parameters cost seconds on every create and unlock. */
internal val TEST_ARGON2: Argon2Params = mockk {
    every { memoryKib } returns 8
    every { iterations } returns 1
    every { parallelism } returns 1
}

/** The smallest decoys a real vault can have, from a fast generator: a vault would otherwise write hundreds of MB. */
internal val TEST_NOISE = VaultNoise(object : Random(0) {
    override fun nextDouble() = 0.0
})
