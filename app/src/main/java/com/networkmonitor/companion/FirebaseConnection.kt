package com.networkmonitor.companion

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.database.FirebaseDatabase

/**
 * Picks which Firebase database the app reads: the one saved in the config
 * dialog, or the default project from google-services.json. Shared by the UI
 * ViewModel and the background [MonitorService] so both always read the same
 * database.
 */
object FirebaseConnection {

    private const val APP_NAME = "userConfigured"

    /** Saved override if there is a complete one, else the default project. Throws on a bad config. */
    fun database(context: Context): FirebaseDatabase {
        val cfg = FirebaseConfigStore(context).load()
        return if (cfg != null && cfg.isComplete) {
            FirebaseDatabase.getInstance(secondaryApp(context, cfg))
        } else {
            FirebaseDatabase.getInstance()
        }
    }

    /** Same as [database], but falls back to the default project instead of throwing. */
    fun databaseOrDefault(context: Context): FirebaseDatabase =
        runCatching { database(context) }.getOrElse { defaultDatabase() }

    fun defaultDatabase(): FirebaseDatabase = FirebaseDatabase.getInstance()

    fun deleteSecondaryApp(context: Context) {
        FirebaseApp.getApps(context).firstOrNull { it.name == APP_NAME }?.delete()
    }

    private fun secondaryApp(context: Context, cfg: FirebaseConfig): FirebaseApp {
        FirebaseApp.getApps(context).firstOrNull { it.name == APP_NAME }?.let { return it }

        val options = FirebaseOptions.Builder()
            .setApiKey(cfg.apiKey)
            .setApplicationId(cfg.appId)
            .setDatabaseUrl(cfg.databaseUrl)
            .apply { if (cfg.projectId.isNotBlank()) setProjectId(cfg.projectId) }
            .build()
        return FirebaseApp.initializeApp(context, options, APP_NAME)
    }
}
