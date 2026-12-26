package com.example.aideskclock

import android.content.Context

enum class VisualizerTheme(val id: String, val title: String, val desc: String) {
    RETRO("retro", "Retro Cassette", "Kaset pita vintage dengan roda berputar"),
    WAVE("wave", "Neon Wave", "Gelombang sinusoal neon yang mengalir"),
    PIXEL("pixel", "8-Bit Pixel", "Equalizer piksel retro 8-bit"),
    ARCADE("arcade", "Arcade HUD", "Interface arcade retro & scoreboard"),
    FUTURISTIC("futuristic", "Holo Cyber", "Cincin holografik & energi futuristik"),
    EQUALIZER("equalizer", "Spectrum Bar", "Batang frekuensi spektrum tinggi"),
    LIQUID("liquid", "Fluid Liquid", "Bentuk cair organik yang mengalir"),
    SPACE("space", "Cosmic Galaxy", "Bintang, nebula & pulsar luar angkasa");

    companion object {
        fun byId(id: String): VisualizerTheme = values().firstOrNull { it.id == id } ?: RETRO
    }
}

enum class ColorMode(val id: String, val title: String) {
    PALETTE("palette", "Tema Aplikasi"),
    FIXED("fixed", "Warna Neon Tetap"),
    RANDOM("random", "Acak Warna Dinamis");

    companion object {
        fun byId(id: String): ColorMode = values().firstOrNull { it.id == id } ?: PALETTE
    }
}

class VisualizerOptions(
    var theme: VisualizerTheme = VisualizerTheme.RETRO,
    var speed: Int = 50,           // 1..100
    var sensitivity: Int = 70,     // 1..100
    var colorMode: ColorMode = ColorMode.PALETTE,
    var showOnClock: Boolean = true,
    var showSongInfoOnClock: Boolean = true,
    var batterySaver: Boolean = false
) {
    fun copy() = VisualizerOptions(theme, speed, sensitivity, colorMode, showOnClock, showSongInfoOnClock, batterySaver)
}

object VisualizerPrefs {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("visualizer_prefs", Context.MODE_PRIVATE)

    fun load(c: Context): VisualizerOptions {
        val s = p(c)
        return VisualizerOptions(
            theme = VisualizerTheme.byId(s.getString("theme", "retro") ?: "retro"),
            speed = s.getInt("speed", 50).coerceIn(1, 100),
            sensitivity = s.getInt("sensitivity", 70).coerceIn(1, 100),
            colorMode = ColorMode.byId(s.getString("color_mode", "palette") ?: "palette"),
            showOnClock = s.getBoolean("show_on_clock", true),
            showSongInfoOnClock = s.getBoolean("show_song_info_clock", true),
            batterySaver = s.getBoolean("battery_saver", false)
        )
    }

    fun save(c: Context, o: VisualizerOptions) {
        p(c).edit()
            .putString("theme", o.theme.id)
            .putInt("speed", o.speed)
            .putInt("sensitivity", o.sensitivity)
            .putString("color_mode", o.colorMode.id)
            .putBoolean("show_on_clock", o.showOnClock)
            .putBoolean("show_song_info_clock", o.showSongInfoOnClock)
            .putBoolean("battery_saver", o.batterySaver)
            .apply()
    }
}