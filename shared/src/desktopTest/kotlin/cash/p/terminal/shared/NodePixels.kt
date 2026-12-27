package cash.p.terminal.shared

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage

internal fun SemanticsNodeInteraction.shows(color: Color): Boolean {
    val pixels = captureToImage().toPixelMap()
    return (0 until pixels.width).any { x -> (0 until pixels.height).any { y -> pixels[x, y] == color } }
}
