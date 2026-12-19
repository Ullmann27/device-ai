package at.heinz.deviceai.localmodel

import android.content.Context
import android.content.SharedPreferences

/**
 * Android storage for the owner switch „Schneller schreiben“ and its crash-loop markers (see
 * [LocalSpeculativeDecoding]). One controller per process, shared by the runtime and the model centre.
 */
object LocalSpeculativeDecodingHost {
    @Volatile private var controller: LocalSpeculativeDecodingController? = null

    fun controller(context: Context): LocalSpeculativeDecodingController = controller ?: synchronized(this) {
        controller ?: LocalSpeculativeDecodingController(store(context.applicationContext.getSharedPreferences(
            LocalSpeculativeDecoding.PREFERENCES, Context.MODE_PRIVATE))).also { controller = it }
    }

    internal fun store(preferences: SharedPreferences): LocalSpeculativeDecodingStore = PreferenceStore(preferences)

    private class PreferenceStore(private val preferences: SharedPreferences) : LocalSpeculativeDecodingStore {
        override var enabled: Boolean
            get() = preferences.getBoolean(LocalSpeculativeDecoding.KEY_ENABLED, LocalSpeculativeDecoding.DEFAULT_ENABLED)
            set(value) = durable { putBoolean(LocalSpeculativeDecoding.KEY_ENABLED, value) }

        override var loadPending: Boolean
            get() = preferences.getBoolean(LocalSpeculativeDecoding.KEY_LOAD_PENDING, false)
            set(value) = durable { putBoolean(LocalSpeculativeDecoding.KEY_LOAD_PENDING, value) }

        override var generationPending: Boolean
            get() = preferences.getBoolean(LocalSpeculativeDecoding.KEY_GENERATION_PENDING, false)
            set(value) = durable { putBoolean(LocalSpeculativeDecoding.KEY_GENERATION_PENDING, value) }

        override var provenModel: String?
            get() = preferences.getString(LocalSpeculativeDecoding.KEY_PROVEN_MODEL, null)
            set(value) = durable { putString(LocalSpeculativeDecoding.KEY_PROVEN_MODEL, value) }

        override var notice: LocalSpeculativeDecoding.Notice?
            get() = LocalSpeculativeDecoding.parseNotice(preferences.getString(LocalSpeculativeDecoding.KEY_NOTICE, null))
            set(value) = durable { putString(LocalSpeculativeDecoding.KEY_NOTICE, value?.name) }

        // commit(), not apply(): a marker must be on disk before the native call that may end the process.
        private fun durable(edit: SharedPreferences.Editor.() -> Unit) {
            check(preferences.edit().apply(edit).commit()) { "LOCAL_MODEL_SPECULATIVE_STATE_NOT_STORED" }
        }
    }
}
