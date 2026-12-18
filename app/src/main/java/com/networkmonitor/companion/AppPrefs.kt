package com.networkmonitor.companion

import android.content.Context

/**
 * How the app picks its colours. [SYSTEM] follows the phone until the person
 * taps the theme button, after which the choice is explicit and sticky - the
 * same "remember what I picked" behaviour the desktop app's theme toggle has.
 */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Dashboard host-list filter, chosen from the hamburger menu. */
enum class StatusFilter { ALL, UP, DOWN }

/** Does a host in this state survive the filter? */
fun StatusFilter.accepts(category: StatusCategory): Boolean = when (this) {
    StatusFilter.ALL -> true
    StatusFilter.UP -> category == StatusCategory.UP
    StatusFilter.DOWN -> category == StatusCategory.DOWN
}

/** Menu / subtitle wording for a filter. */
val StatusFilter.label: String
    get() = when (this) {
        StatusFilter.ALL -> "Show all"
        StatusFilter.UP -> "Up only"
        StatusFilter.DOWN -> "Down only"
    }

/**
 * The same three choices as pills on the History screen, where the log is of
 * *changes* rather than states - "Went down" reads better than "Down only"
 * next to a row that says "UP → DOWN", and it fits a pill.
 */
val StatusFilter.historyLabel: String
    get() = when (this) {
        StatusFilter.ALL -> "All"
        StatusFilter.UP -> "Came up"
        StatusFilter.DOWN -> "Went down"
    }

/**
 * Dashboard sort order. [DOWN_FIRST] is the one that matters on a bad day:
 * it floats every broken host to the top of its branch. [SLOWEST] and
 * [WORST_UPTIME] need the numeric fields on [HostStatus], and treat "unknown"
 * (-1) as the least interesting rather than the worst.
 */
enum class SortMode { NAME, DOWN_FIRST, SLOWEST, WORST_UPTIME }

/** Menu / subtitle wording for a sort order. */
val SortMode.label: String
    get() = when (this) {
        SortMode.NAME -> "Name (A-Z)"
        SortMode.DOWN_FIRST -> "Down first"
        SortMode.SLOWEST -> "Slowest first"
        SortMode.WORST_UPTIME -> "Worst uptime"
    }

/** How far back the History screen's change log reaches. */
enum class TimeRange { DAY, WEEK, ALL }

/**
 * Everything the UI remembers between launches. Held as one immutable value in
 * the ViewModel so a screen can read the whole thing from a single StateFlow
 * instead of collecting six separate ones.
 */
data class UiPrefs(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val statusFilter: StatusFilter = StatusFilter.ALL,
    val sortMode: SortMode = SortMode.NAME,
    val favourites: Set<String> = emptySet(),
    val collapsedBranches: Set<String> = emptySet(),
    val alertsEnabled: Boolean = true
)

/**
 * SharedPreferences-backed store for [UiPrefs]. Reads and writes are small and
 * synchronous-on-read / apply-on-write, which is fine for a handful of scalars
 * and two small string sets; nothing here is worth a database.
 */
class AppPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): UiPrefs = UiPrefs(
        themeMode = readEnum(KEY_THEME, ThemeMode.entries, ThemeMode.SYSTEM),
        statusFilter = readEnum(KEY_FILTER, StatusFilter.entries, StatusFilter.ALL),
        sortMode = readEnum(KEY_SORT, SortMode.entries, SortMode.NAME),
        favourites = prefs.getStringSet(KEY_FAVOURITES, emptySet())?.toSet() ?: emptySet(),
        collapsedBranches = prefs.getStringSet(KEY_COLLAPSED, emptySet())?.toSet() ?: emptySet(),
        alertsEnabled = prefs.getBoolean(KEY_ALERTS, true)
    )

    fun save(value: UiPrefs) {
        prefs.edit()
            .putString(KEY_THEME, value.themeMode.name)
            .putString(KEY_FILTER, value.statusFilter.name)
            .putString(KEY_SORT, value.sortMode.name)
            .putStringSet(KEY_FAVOURITES, value.favourites)
            .putStringSet(KEY_COLLAPSED, value.collapsedBranches)
            .putBoolean(KEY_ALERTS, value.alertsEnabled)
            .apply()
    }

    /** Tolerant enum read: an unknown/renamed stored name falls back instead of
     *  throwing, so an app update can drop a value without wiping settings. */
    private fun <T : Enum<T>> readEnum(key: String, values: List<T>, fallback: T): T {
        val raw = prefs.getString(key, null) ?: return fallback
        return values.firstOrNull { it.name == raw } ?: fallback
    }

    companion object {
        private const val PREFS_NAME = "ui_prefs"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_FILTER = "status_filter"
        private const val KEY_SORT = "sort_mode"
        private const val KEY_FAVOURITES = "favourites"
        private const val KEY_COLLAPSED = "collapsed_branches"
        private const val KEY_ALERTS = "alerts_enabled"
    }
}
