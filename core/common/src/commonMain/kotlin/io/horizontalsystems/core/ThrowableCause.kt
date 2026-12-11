package io.horizontalsystems.core

inline fun <reified T : Throwable> Throwable.findCauseOfType(): T? {
    val visited = mutableSetOf<Throwable>()
    var current: Throwable? = this
    while (current != null && visited.add(current)) {
        if (current is T) return current
        current = current.cause
    }
    return null
}
