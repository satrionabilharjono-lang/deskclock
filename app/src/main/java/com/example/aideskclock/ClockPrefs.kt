package com.example.aideskclock

import android.content.Context

object ClockPrefs {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("clock_face", Context.MODE_PRIVATE)

    val ZONES: List<Pair<String, String>> = listOf(
        "UTC" to "UTC",
        "Asia/Jakarta" to "WIB",
        "Asia/Makassar" to "WITA",
        "Asia/Jayapura" to "WIT",
        "Asia/Singapore" to "Singapura",
        "Asia/Tokyo" to "Tokyo",
        "Asia/Riyadh" to "Mekkah",
        "Asia/Dubai" to "Dubai",
        "Europe/London" to "London",
        "America/New_York" to "New York",
        "America/Los_Angeles" to "Los Angeles",
        "Australia/Sydney" to "Sydney"
    )

    fun zoneLabel(id: String): String = ZONES.firstOrNull { it.first == id }?.second ?: id

    fun load(c: Context): ClockOptions {
        val s = p(c)
        return ClockOptions(
            face = ClockFace.byId(s.getString("face", "minimal") ?: "minimal"),
            use24h = s.getBoolean("h24", true),
            showSeconds = s.getBoolean("sec", true),
            showDate = s.getBoolean("date", true),
            showDay = s.getBoolean("day", true),
            size = s.getInt("size", 90),
            posX = s.getInt("posx", 50),
            posY = s.getInt("posy", 50),
            zone2 = s.getString("zone2", "UTC") ?: "UTC"
        )
    }

    fun save(c: Context, o: ClockOptions) {
        p(c).edit()
            .putString("face", o.face.id).putBoolean("h24", o.use24h).putBoolean("sec", o.showSeconds)
            .putBoolean("date", o.showDate).putBoolean("day", o.showDay).putInt("size", o.size)
            .putInt("posx", o.posX).putInt("posy", o.posY).putString("zone2", o.zone2)
            .apply()
    }
}