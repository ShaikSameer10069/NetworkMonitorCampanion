package com.networkmonitor.companion

import android.content.Context

/**
 * The subset of a Firebase project's settings this app needs to point itself
 * at a Realtime Database at runtime, instead of only at build time via
 * google-services.json. For a read-only, public-read database the one that
 * really matters is [databaseUrl]; [apiKey] and [appId] are still required to
 * build a valid FirebaseOptions, and [projectId] is good practice.
 */
data class FirebaseConfig(
    val apiKey: String,
    val appId: String,
    val projectId: String,
    val databaseUrl: String
) {
    /** FirebaseOptions.Builder rejects a blank apiKey/appId, and RTDB needs a
     *  URL to connect to - so all three must be present to apply this. */
    val isComplete: Boolean
        get() = apiKey.isNotBlank() && appId.isNotBlank() && databaseUrl.isNotBlank()

    companion object {
        val EMPTY = FirebaseConfig("", "", "", "")
    }
}

/**
 * Persists a user-entered [FirebaseConfig] across launches (SharedPreferences),
 * so the "change Firebase configuration" dialog sticks. When nothing has been
 * saved, the app falls back to the default project baked into
 * google-services.json.
 */
class FirebaseConfigStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): FirebaseConfig? {
        if (!prefs.getBoolean(KEY_SET, false)) return null
        return FirebaseConfig(
            apiKey = prefs.getString(KEY_API_KEY, "") ?: "",
            appId = prefs.getString(KEY_APP_ID, "") ?: "",
            projectId = prefs.getString(KEY_PROJECT_ID, "") ?: "",
            databaseUrl = prefs.getString(KEY_DB_URL, "") ?: ""
        )
    }

    fun save(config: FirebaseConfig) {
        prefs.edit()
            .putBoolean(KEY_SET, true)
            .putString(KEY_API_KEY, config.apiKey.trim())
            .putString(KEY_APP_ID, config.appId.trim())
            .putString(KEY_PROJECT_ID, config.projectId.trim())
            .putString(KEY_DB_URL, config.databaseUrl.trim().trimEnd('/'))
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "firebase_config"
        private const val KEY_SET = "is_set"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_APP_ID = "app_id"
        private const val KEY_PROJECT_ID = "project_id"
        private const val KEY_DB_URL = "database_url"
    }
}
