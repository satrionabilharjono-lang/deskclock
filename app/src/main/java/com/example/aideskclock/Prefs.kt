package com.example.aideskclock

import android.content.Context

object Prefs {
    private fun p(c: Context) =
        c.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun keepScreenOn(c: Context): Boolean = p(c).getBoolean("keep_screen_on", false)

    fun setKeepScreenOn(c: Context, value: Boolean) {
        p(c).edit().putBoolean("keep_screen_on", value).apply()
    }

    fun theme(c: Context): String = p(c).getString("theme", "midnight") ?: "midnight"

    fun setTheme(c: Context, id: String) {
        p(c).edit().putString("theme", id).apply()
    }
}