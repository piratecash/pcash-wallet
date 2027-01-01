package cash.p.terminal.modules.markdown

import com.halilibo.richtext.markdown.node.AstImage
import com.halilibo.richtext.markdown.node.AstLink
import com.halilibo.richtext.markdown.node.AstNode
import com.halilibo.richtext.markdown.node.AstNodeLinks
import com.halilibo.richtext.markdown.node.AstNodeType

/** Copies the tree with image and link destinations resolved against [baseUrl]; the AST itself is immutable. */
internal fun AstNode.withUrlsResolvedAgainst(baseUrl: String): AstNode {
    val (origin, path) = OriginAndPath.find(baseUrl)?.destructured ?: return this
    return copyResolving(MarkdownBase(baseUrl, origin, path), parent = null, previous = null)
}

private fun AstNode.copyResolving(base: MarkdownBase, parent: AstNode?, previous: AstNode?): AstNode {
    val copy = AstNode(type.resolving(base), AstNodeLinks(parent = parent, previous = previous))
    var child = links.firstChild
    var lastCopied: AstNode? = null
    while (child != null) {
        val childCopy = child.copyResolving(base, parent = copy, previous = lastCopied)
        if (lastCopied == null) copy.links.firstChild = childCopy else lastCopied.links.next = childCopy
        lastCopied = childCopy
        child = child.links.next
    }
    copy.links.lastChild = lastCopied
    return copy
}

private fun AstNodeType.resolving(base: MarkdownBase): AstNodeType = when (this) {
    is AstImage -> copy(destination = base.resolve(destination))
    is AstLink -> copy(destination = base.resolve(destination))
    else -> this
}

private val AnyScheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

private val OriginAndPath = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*://[^/?#]+)([^?#]*)")

private class MarkdownBase(private val url: String, private val origin: String, private val path: String) {

    fun resolve(destination: String): String = when {
        AnyScheme.containsMatchIn(destination) -> destination
        destination.startsWith("//") -> origin.substringBefore("//") + destination
        destination.startsWith("#") || destination.isEmpty() -> url.substringBefore('#') + destination
        else -> {
            val relativePath = destination.takeWhile { it != '?' && it != '#' }
            origin + fullPath(relativePath).withoutDotSegments() + destination.removePrefix(relativePath)
        }
    }

    private fun fullPath(relativePath: String) = when {
        relativePath.startsWith("/") -> relativePath
        relativePath.isEmpty() -> path
        else -> path.substringBeforeLast('/') + "/" + relativePath
    }
}

private fun String.withoutDotSegments(): String {
    val segments = split('/').fold(emptyList<String>()) { path, segment ->
        when (segment) {
            "." -> path
            ".." -> if (path.size > 1) path.dropLast(1) else path
            else -> path + segment
        }
    }
    val isFolder = endsWith("/.") || endsWith("/..")
    return segments.joinToString("/", postfix = if (isFolder) "/" else "")
}
