package cash.p.terminal.core.managers

import com.m2049r.xmrwallet.model.Wallet
import com.piratecash.monero.MoneroNative
import io.mockk.every
import io.mockk.just
import io.mockk.mockkClass
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkStatic
import net.bytebuddy.ByteBuddy
import net.bytebuddy.description.method.MethodDescription
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy
import net.bytebuddy.dynamic.scaffold.subclass.ConstructorStrategy
import net.bytebuddy.implementation.StubMethod
import net.bytebuddy.matcher.ElementMatchers.isNative
import net.bytebuddy.matcher.ElementMatchers.isPublic
import net.bytebuddy.matcher.ElementMatchers.isStatic
import net.bytebuddy.matcher.ElementMatchers.not

/** JNI classes load libmonerujo in their static initializers; host tests do not have it. Do not nest. */
internal inline fun <T> withStubbedMoneroNative(block: () -> T): T {
    mockkStatic(MoneroNative::class)
    try {
        every { MoneroNative.load() } just runs
        return block()
    } finally {
        unmockkStatic(MoneroNative::class)
    }
}

// MockK cannot stub native methods, so it mocks a subclass that overrides them with plain ones.
internal fun nativeWallet(): Wallet = withStubbedMoneroNative {
    val overridable = ByteBuddy()
        .subclass(Wallet::class.java, ConstructorStrategy.Default.NO_CONSTRUCTORS)
        .method(isNative<MethodDescription>().and(isPublic()).and(not(isStatic())))
        .intercept(StubMethod.INSTANCE)
        .make()
        .load(Wallet::class.java.classLoader, ClassLoadingStrategy.Default.WRAPPER)
        .loaded
    mockkClass(overridable.kotlin, relaxed = true)
}
