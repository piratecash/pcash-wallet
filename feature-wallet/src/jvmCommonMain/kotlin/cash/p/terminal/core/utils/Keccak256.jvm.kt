package cash.p.terminal.core.utils

import org.bouncycastle.jcajce.provider.digest.Keccak

internal actual fun keccak256(data: ByteArray): ByteArray = Keccak.Digest256().digest(data)
