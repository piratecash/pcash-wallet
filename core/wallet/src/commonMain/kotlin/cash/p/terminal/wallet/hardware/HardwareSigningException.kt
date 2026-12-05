package cash.p.terminal.wallet.hardware

open class HardwareSigningException(message: String, cause: Throwable? = null) : Exception(message, cause)

open class HardwareCancelledException(message: String) : HardwareSigningException(message)
