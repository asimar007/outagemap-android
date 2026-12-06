package com.outagemap.app

import android.content.Context
import android.content.SharedPreferences

/**
 * Everything the app keeps on the phone, in one SharedPreferences file.
 * The keys are the ones the previous (WebView) version used, so an update keeps
 * the user's settings, alert history and last check.
 */
object Store {
    private const val PREFS = "outagemap"
    private const val KEY_SETTINGS = "settings"
    private const val KEY_STATE = "state"
    private const val KEY_SNAPSHOT = "snapshot"
    private const val KEY_SNAPSHOT_AT = "snapshotAt"
    private const val KEY_PERMISSION_ASKED = "notificationPermissionAsked"
    private const val KEY_THEME = "theme"
    private const val KEY_VIEW = "overviewView"

    const val THEME_SYSTEM = "system"
    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"

    const val VIEW_GRID = "grid"
    const val VIEW_LIST = "list"

    private fun prefs(c: Context): SharedPreferences =
        (c.applicationContext ?: c).getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun settings(c: Context): NotifySettings = NotifySettings.fromJson(prefs(c).getString(KEY_SETTINGS, null))

    fun saveSettings(c: Context, s: NotifySettings) {
        prefs(c).edit().putString(KEY_SETTINGS, s.toJson()).commit()
    }

    fun state(c: Context): AlertRules.State = AlertRules.State.fromJson(prefs(c).getString(KEY_STATE, null))

    /** The last completed check (see Snapshot), or "" before the first one. */
    fun snapshot(c: Context): String = prefs(c).getString(KEY_SNAPSHOT, "") ?: ""

    fun snapshotAt(c: Context): Long = prefs(c).getLong(KEY_SNAPSHOT_AT, 0)

    /** State and snapshot are written together so a check is recorded completely or not at all. */
    fun saveCheck(c: Context, state: AlertRules.State, snapshot: String, at: Long) {
        prefs(c).edit()
                .putString(KEY_STATE, state.toJson())
                .putString(KEY_SNAPSHOT, snapshot)
                .putLong(KEY_SNAPSHOT_AT, at)
                .commit()
    }

    fun permissionAsked(c: Context): Boolean = prefs(c).getBoolean(KEY_PERMISSION_ASKED, false)

    fun markPermissionAsked(c: Context) {
        prefs(c).edit().putBoolean(KEY_PERMISSION_ASKED, true).commit()
    }

    /** How the overview shows the services without incidents: "grid" (the default) or "list". */
    fun viewMode(c: Context): String = if (prefs(c).getString(KEY_VIEW, VIEW_GRID) == VIEW_LIST) VIEW_LIST else VIEW_GRID

    fun saveViewMode(c: Context, mode: String) {
        prefs(c).edit().putString(KEY_VIEW, mode).apply()
    }

    /**
     * "system", "light" or "dark": the theme switch of versions before 3.0. The app is now always
     * dark; the key is kept so nothing a user saved is lost.
     */
    fun theme(c: Context): String = when (val t = prefs(c).getString(KEY_THEME, THEME_SYSTEM)) {
        THEME_LIGHT, THEME_DARK -> t
        else -> THEME_SYSTEM
    }

    fun saveTheme(c: Context, theme: String) {
        prefs(c).edit().putString(KEY_THEME, theme).commit()
    }
}
