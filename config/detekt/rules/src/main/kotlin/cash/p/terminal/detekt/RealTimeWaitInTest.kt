package cash.p.terminal.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtWhileExpressionBase
import org.jetbrains.kotlin.psi.psiUtil.getParentOfType

/** The source sets are limited to tests by `includes` in detekt.yml. */
class RealTimeWaitInTest(config: Config = Config.empty) :
    MessageRule(config, "Tests that wait in real time are slow and flaky.") {

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        val waits = when (expression.calleeName()) {
            "sleep" -> expression.isCalledOnThread()
            "delay" -> expression.isPolling()
            "verify", "coVerify" -> expression.hasTimeout()
            else -> false
        }
        if (waits) flag(expression, MESSAGE)
    }

    private fun KtCallExpression.isCalledOnThread() =
        (parent as? KtQualifiedExpression)?.receiverExpression?.text?.substringAfterLast('.') == "Thread"

    /** `while (true) { emit(); delay(x) }` is a fake producer, not a wait for a condition. */
    private fun KtCallExpression.isPolling(): Boolean {
        val loop = getParentOfType<KtLoopExpression>(strict = true) as? KtWhileExpressionBase ?: return false
        return loop.condition?.text != "true"
    }

    private fun KtCallExpression.hasTimeout() =
        valueArguments.any { it.getArgumentName()?.asName?.asString() == "timeout" }

    private companion object {
        const val MESSAGE = "Do not wait in real time: inject `DispatcherProvider`, run on `runTest` with " +
            "`TestDispatcherProvider` and use `advanceUntilIdle()`, or await a `CompletableDeferred`."
    }
}
