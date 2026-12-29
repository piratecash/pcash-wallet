package cash.p.terminal.core

import android.content.SharedPreferences
import cash.p.terminal.core.utils.delegate
import cash.p.terminal.core.utils.nullableString

class AndroidFeatureFlagsStorage(preferences: SharedPreferences) : FeatureFlagsStorage {
    override var featureFlags by preferences.nullableString("feature_flags")
    override var featureFlagsUpdatedAt by preferences.delegate("feature_flags_updated_at", 0L)
}
