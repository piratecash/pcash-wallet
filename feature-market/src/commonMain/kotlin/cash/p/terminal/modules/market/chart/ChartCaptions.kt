package cash.p.terminal.modules.market.chart

enum class CaptionSlot { TopStart, TopEnd, BottomStart }

/** [line] is the index of the line whose colour the text takes, null for the muted one. */
data class ChartCaption(val slot: CaptionSlot, val text: String, val line: Int? = null)

data class ChartLabels(
    val highest: String,
    val lowest: String,
    val bestRank: String,
    val worstRank: String,
    val rankUnchanged: String,
)

/** A line with its values already turned into text; [atBottom] is where a ratio line is told among several. */
data class CaptionLine(
    val name: String,
    val showName: Boolean,
    val atBottom: Boolean,
    val showExtremes: Boolean,
    val plotted: PlottedSeries,
    val highest: String,
    val lowest: String,
    val current: String,
)

/** Texts over the drawing: extremes and the value of a single line, names with values of several. */
fun chartCaptions(lines: List<CaptionLine>, labels: ChartLabels, showCurrent: Boolean): List<ChartCaption> {
    val single = lines.singleOrNull()
    return when {
        single != null -> singleLineCaptions(single, labels, showCurrent)
        showCurrent -> lines.mapIndexed { index, line ->
            ChartCaption(slotOf(line, index), "${line.name} ${line.current}", index)
        }
        else -> emptyList()
    }
}

private fun slotOf(line: CaptionLine, index: Int) = when {
    line.atBottom -> CaptionSlot.BottomStart
    index == 0 -> CaptionSlot.TopStart
    else -> CaptionSlot.TopEnd
}

private fun singleLineCaptions(line: CaptionLine, labels: ChartLabels, showCurrent: Boolean) = buildList {
    val isFlat = line.plotted.isFlat
    if (line.plotted.isRank && isFlat) {
        add(ChartCaption(CaptionSlot.TopStart, labels.rankUnchanged))
    } else if (line.plotted.isRank && line.showExtremes) {
        add(ChartCaption(CaptionSlot.TopStart, "${labels.bestRank} ${line.lowest}"))
        add(ChartCaption(CaptionSlot.BottomStart, "${labels.worstRank} ${line.highest}"))
    } else if (!isFlat && line.showExtremes) {
        add(ChartCaption(CaptionSlot.TopStart, "${labels.highest} ${line.highest}"))
        add(ChartCaption(CaptionSlot.BottomStart, "${labels.lowest} ${line.lowest}"))
    }
    if (showCurrent || isFlat) {
        val name = if (line.showName) "${line.name} " else ""
        add(ChartCaption(CaptionSlot.TopEnd, name + line.current, 0))
    }
}
