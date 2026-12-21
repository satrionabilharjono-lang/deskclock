package com.example.aideskclock

import android.content.Context
import androidx.core.content.ContextCompat

class Palette(
    val id: String, val name: String, val styleRes: Int,
    val bgTop: Int, val bgBottom: Int, val accent: Int, val accentDeep: Int,
    val textPrimary: Int, val textSecondary: Int, val textMuted: Int,
    val surface: Int, val stroke: Int
)

/** Pusat tema warna. Warna di XML memakai ?attr/cXxx dari style Palette.*, warna di Kotlin dari kelas Palette ini. */
object ThemeManager {
    val all: List<Palette> = listOf(
        Palette("midnight", "Midnight Purple", R.style.Palette_Midnight,
            0xFF0D1230.toInt(), 0xFF04050D.toInt(), 0xFF9D7CFF.toInt(), 0xFF6C3BFF.toInt(),
            0xFFF4F1FF.toInt(), 0xFFB8B3DC.toInt(), 0xFF6E6A99.toInt(), 0xFF1A1E45.toInt(), 0xFF2E3470.toInt()),
        Palette("ocean", "Ocean Blue", R.style.Palette_Ocean,
            0xFF06203A.toInt(), 0xFF020913.toInt(), 0xFF4FC3F7.toInt(), 0xFF0277BD.toInt(),
            0xFFE6F4FF.toInt(), 0xFF8FB8D6.toInt(), 0xFF56768F.toInt(), 0xFF0E2D4A.toInt(), 0xFF1D4A73.toInt()),
        Palette("arctic", "Arctic Cyan", R.style.Palette_Arctic,
            0xFF04242B.toInt(), 0xFF010B0E.toInt(), 0xFF22D3EE.toInt(), 0xFF0891B2.toInt(),
            0xFFE8FDFF.toInt(), 0xFF8CCFD9.toInt(), 0xFF4E8890.toInt(), 0xFF0B3039.toInt(), 0xFF14606E.toInt()),
        Palette("emerald", "Emerald Green", R.style.Palette_Emerald,
            0xFF04261C.toInt(), 0xFF010B08.toInt(), 0xFF34D399.toInt(), 0xFF059669.toInt(),
            0xFFEAFFF6.toInt(), 0xFF8FD3B8.toInt(), 0xFF4F8C74.toInt(), 0xFF0A3328.toInt(), 0xFF17614B.toInt()),
        Palette("forest", "Forest Green", R.style.Palette_Forest,
            0xFF0C1F0F.toInt(), 0xFF030802.toInt(), 0xFF7CB342.toInt(), 0xFF33691E.toInt(),
            0xFFF0F7E8.toInt(), 0xFFA7C48A.toInt(), 0xFF66805A.toInt(), 0xFF15301A.toInt(), 0xFF2A5530.toInt()),
        Palette("amber", "Amber Retro", R.style.Palette_Amber,
            0xFF1A1000.toInt(), 0xFF050300.toInt(), 0xFFFFB300.toInt(), 0xFFFF8F00.toInt(),
            0xFFFFE9B0.toInt(), 0xFFC9A25A.toInt(), 0xFF7F6830.toInt(), 0xFF2A1B04.toInt(), 0xFF5A3E0E.toInt()),
        Palette("sunset", "Sunset Orange", R.style.Palette_Sunset,
            0xFF2A0F05.toInt(), 0xFF0A0301.toInt(), 0xFFFF7043.toInt(), 0xFFE64A19.toInt(),
            0xFFFFEDE5.toInt(), 0xFFE0A58F.toInt(), 0xFF8F5E4D.toInt(), 0xFF3A1A0C.toInt(), 0xFF6E3418.toInt()),
        Palette("crimson", "Crimson Red", R.style.Palette_Crimson,
            0xFF2A0508.toInt(), 0xFF0A0103.toInt(), 0xFFEF4B5F.toInt(), 0xFFB71C2E.toInt(),
            0xFFFFE9EC.toInt(), 0xFFD69AA3.toInt(), 0xFF8A5058.toInt(), 0xFF3A0D14.toInt(), 0xFF6E1C28.toInt()),
        Palette("rose", "Rose Pink", R.style.Palette_Rose,
            0xFF2A0F1E.toInt(), 0xFF0A030A.toInt(), 0xFFF48FB1.toInt(), 0xFFC2185B.toInt(),
            0xFFFFEEF4.toInt(), 0xFFDDA9BD.toInt(), 0xFF8F6075.toInt(), 0xFF3A1530.toInt(), 0xFF6E2A55.toInt()),
        Palette("mono", "Monochrome", R.style.Palette_Mono,
            0xFF141414.toInt(), 0xFF000000.toInt(), 0xFFEDEDED.toInt(), 0xFF9E9E9E.toInt(),
            0xFFFFFFFF.toInt(), 0xFFBDBDBD.toInt(), 0xFF757575.toInt(), 0xFF222222.toInt(), 0xFF3C3C3C.toInt()),
        Palette("cream", "Warm Cream", R.style.Palette_Cream,
            0xFF2B2118.toInt(), 0xFF0F0A06.toInt(), 0xFFE6C79C.toInt(), 0xFFA9743A.toInt(),
            0xFFFFF3E0.toInt(), 0xFFD2BC9A.toInt(), 0xFF8A7658.toInt(), 0xFF3A2D20.toInt(), 0xFF5E4932.toInt()),
        Palette("slate", "Slate Gray", R.style.Palette_Slate,
            0xFF1B222B.toInt(), 0xFF080B0F.toInt(), 0xFF90A4AE.toInt(), 0xFF546E7A.toInt(),
            0xFFECEFF1.toInt(), 0xFFB0BEC5.toInt(), 0xFF6F7F88.toInt(), 0xFF26303A.toInt(), 0xFF3E4C58.toInt())
    )

    @Volatile private var cached: Palette? = null

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("app_theme", Context.MODE_PRIVATE)

    fun palette(c: Context): Palette {
        cached?.let { return it }
        val id = prefs(c).getString("id", "midnight")
        val p = all.firstOrNull { it.id == id } ?: all[0]
        cached = p
        return p
    }

    fun set(c: Context, id: String) {
        prefs(c).edit().putString("id", id).apply()
        cached = all.firstOrNull { it.id == id } ?: all[0]
    }

    fun styleRes(c: Context): Int = palette(c).styleRes
}

/** Pengganti ContextCompat.getColor untuk warna tema lama (R.color.purple_accent, dst). */
object ThemeColors {
    fun get(c: Context, resId: Int): Int {
        val p = ThemeManager.palette(c)
        return when (resId) {
            R.color.purple_accent -> p.accent
            R.color.purple_deep -> p.accentDeep
            R.color.text_primary -> p.textPrimary
            R.color.text_secondary -> p.textSecondary
            R.color.text_muted -> p.textMuted
            R.color.bg_navy_top -> p.bgTop
            R.color.bg_navy_bottom -> p.bgBottom
            R.color.surface -> p.surface
            R.color.surface_stroke -> p.stroke
            else -> ContextCompat.getColor(c, resId)
        }
    }
}