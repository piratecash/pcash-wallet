package cash.p.terminal.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.jetbrains.kotlin.psi.KtCallExpression

class DirectModalBottomSheet(config: Config = Config.empty) :
    MessageRule(config, "Shared code shows sheets through the adapters that become windows on desktop.") {

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        val name = expression.calleeName()
        if (name in FORBIDDEN) {
            flag(expression, "`$name` draws a bottom sheet on desktop; $USE_ADAPTERS")
        }
    }

    private companion object {
        val FORBIDDEN = setOf("ModalBottomSheet", "ModalBottomSheetLayout")
        const val USE_ADAPTERS = "use `TransparentModalBottomSheet` or `AppModalBottomSheetLayout`."
    }
}
