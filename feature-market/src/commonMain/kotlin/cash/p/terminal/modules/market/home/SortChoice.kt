package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.SortingField

enum class SortKind { Cap, Price, Change, Volume }

/** What the sort sheet edits: the field and the direction. */
data class SortChoice(val kind: SortKind, val descending: Boolean = true) {
    fun toSortingField(): SortingField = when (kind) {
        SortKind.Cap -> if (descending) SortingField.HighestCap else SortingField.LowestCap
        SortKind.Price -> if (descending) SortingField.HighestPrice else SortingField.LowestPrice
        SortKind.Change -> if (descending) SortingField.TopGainers else SortingField.TopLosers
        SortKind.Volume -> if (descending) SortingField.HighestVolume else SortingField.LowestVolume
    }
}

fun SortingField.toChoice(): SortChoice = when (this) {
    SortingField.HighestCap -> SortChoice(SortKind.Cap, true)
    SortingField.LowestCap -> SortChoice(SortKind.Cap, false)
    SortingField.HighestVolume -> SortChoice(SortKind.Volume, true)
    SortingField.LowestVolume -> SortChoice(SortKind.Volume, false)
    SortingField.TopGainers -> SortChoice(SortKind.Change, true)
    SortingField.TopLosers -> SortChoice(SortKind.Change, false)
    SortingField.HighestPrice -> SortChoice(SortKind.Price, true)
    SortingField.LowestPrice -> SortChoice(SortKind.Price, false)
}
