package cash.p.terminal.screenshots

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.text.TextLayoutResult
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put
import java.io.File

/** Writes the bounds (dp), the font and the color of every tagged node, for a numeric comparison with a design reference. */
internal fun ComposeTestRule.dumpTaggedLayout(file: File) {
    waitForIdle()
    val nodes = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag), useUnmergedTree = true)
        .fetchSemanticsNodes()
    val scale = density.density
    fun Rect.dp() = listOf(left, top, width, height).map { it / scale }
    val dump = buildJsonArray {
        nodes.forEach { node ->
            addJsonObject {
                put("tag", node.config[SemanticsProperties.TestTag])
                // Unclipped, so that an item half out of a scrolling row keeps its real width.
                val size = node.size
                val position = node.positionInRoot
                put("x", position.x / scale)
                put("y", position.y / scale)
                put("w", size.width / scale)
                put("h", size.height / scale)
                put("touchH", node.touchBoundsInRoot.dp()[3])
                node.firstTextLayout()?.let { layout ->
                    put("font", layout.layoutInput.style.fontSize.value)
                    put("weight", layout.layoutInput.style.fontWeight?.weight ?: 400)
                    put("color", "#%08X".format(layout.layoutInput.style.color.toArgb()))
                    put("lines", layout.lineCount)
                    // hasVisualOverflow is true for any wrap-width text under Robolectric, so only a real cut counts.
                    val ellipsized = (0 until layout.lineCount).any(layout::isLineEllipsized)
                    put("cut", layout.multiParagraph.didExceedMaxLines || ellipsized)
                }
            }
        }
    }
    file.parentFile?.mkdirs()
    file.writeText(dump.joinToString(",\n", "[", "]"))
}

private fun SemanticsNode.firstTextLayout(): TextLayoutResult? {
    val results = mutableListOf<TextLayoutResult>()
    config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
    return results.firstOrNull() ?: children.firstNotNullOfOrNull { it.firstTextLayout() }
}
