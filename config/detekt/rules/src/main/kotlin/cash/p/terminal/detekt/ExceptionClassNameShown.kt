package cash.p.terminal.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCatchClause
import org.jetbrains.kotlin.psi.KtClassLiteralExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.psiUtil.anyDescendantOfType
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.isAncestor
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * Without type resolution an exception is recognised as a `catch` parameter, by the declared type of a
 * function or lambda parameter, or by sitting behind `message ?:`. String templates are left to logging.
 */
class ExceptionClassNameShown(config: Config = Config.empty) :
    MessageRule(config, "An exception's class name is not user-facing text: R8 renames it.") {

    override fun visitQualifiedExpression(expression: KtQualifiedExpression) {
        super.visitQualifiedExpression(expression)
        val property = (expression.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
        if (property !in CLASS_NAME_PROPERTIES) return
        val subject = expression.receiverExpression.classSubject() ?: return
        if (expression.getStrictParentOfType<KtStringTemplateExpression>() != null) return
        if (subject.isDeclaredThrowable() || expression.isFallbackOfMessage()) {
            flag(expression, "Show `userMessage` instead of the exception's class name.")
        }
    }

    /** `x.javaClass`, `x::class`, `x::class.java` → `x`. */
    private fun KtExpression.classSubject(): KtExpression? = when {
        this is KtClassLiteralExpression -> receiverExpression
        this is KtQualifiedExpression && selectorName() == "javaClass" -> receiverExpression
        this is KtQualifiedExpression && selectorName() == "java" ->
            (receiverExpression as? KtClassLiteralExpression)?.receiverExpression
        else -> null
    }

    private fun KtQualifiedExpression.selectorName() =
        (selectorExpression as? KtNameReferenceExpression)?.getReferencedName()

    private fun KtExpression.isDeclaredThrowable(): Boolean {
        val name = (this as? KtNameReferenceExpression)?.getReferencedName() ?: return false
        for (parent in parents) {
            when (parent) {
                is KtCatchClause -> if (parent.catchParameter?.name == name) return true
                is KtFunction -> parent.valueParameters.firstOrNull { it.name == name }
                    ?.let { return it.isThrowableType() }
            }
        }
        return false
    }

    private fun KtParameter.isThrowableType(): Boolean {
        val type = typeReference?.shortName() ?: return false
        return THROWABLE_SUFFIXES.any(type::endsWith)
    }

    private fun KtExpression.isFallbackOfMessage(): Boolean = parents
        .filterIsInstance<KtBinaryExpression>()
        .any { elvis ->
            elvis.operationToken == KtTokens.ELVIS &&
                elvis.right?.isAncestor(this) == true &&
                elvis.left?.mentionsMessage() == true
        }

    private fun KtExpression.mentionsMessage(): Boolean =
        (this is KtNameReferenceExpression && getReferencedName() == "message") ||
            anyDescendantOfType<KtNameReferenceExpression> { it.getReferencedName() == "message" }

    private companion object {
        val CLASS_NAME_PROPERTIES = setOf("simpleName", "qualifiedName", "name")
        val THROWABLE_SUFFIXES = listOf("Throwable", "Exception", "Error")
    }
}
