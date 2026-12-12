package cash.p.terminal.core

/** A singleton that caches stored preferences: it reads them again after the store under it was cleared. */
interface PreferencesReloadable {
    fun reload()
}
