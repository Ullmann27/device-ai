package at.heinz.deviceai.localmodel

import android.content.Context
import android.content.SharedPreferences

/** Android storage of the vision start guard ([LocalVisionStartGuard]); one guard per process. */
object LocalVisionStartHost {
    const val PREFERENCES = "continuum_local_vision_v1"
    private const val KEY_PENDING = "vision_start_pending_model"
    private const val KEY_DISABLED = "vision_disabled_models"

    @Volatile private var guard: LocalVisionStartGuard? = null

    fun guard(context: Context): LocalVisionStartGuard = guard ?: synchronized(this) {
        guard ?: LocalVisionStartGuard(PreferenceStore(context.applicationContext.getSharedPreferences(
            PREFERENCES, Context.MODE_PRIVATE))).also { guard = it }
    }

    private class PreferenceStore(private val preferences: SharedPreferences) : LocalVisionStartStore {
        override var pendingModel: String?
            get() = preferences.getString(KEY_PENDING, null)
            set(value) = durable { if (value == null) remove(KEY_PENDING) else putString(KEY_PENDING, value) }

        override var disabledModels: Set<String>
            get() = preferences.getStringSet(KEY_DISABLED, null)?.toSet().orEmpty()
            set(value) = durable { putStringSet(KEY_DISABLED, value.toSet()) }

        // commit(), not apply(): the marker must be on disk before the native start that may end the process.
        private fun durable(edit: SharedPreferences.Editor.() -> Unit) {
            check(preferences.edit().apply(edit).commit()) { "LOCAL_MODEL_VISION_STATE_NOT_STORED" }
        }
    }
}
