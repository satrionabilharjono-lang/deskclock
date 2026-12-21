package com.example.aideskclock

import android.graphics.Color

class ClockTheme(
    val id: String,
    val name: String,
    val bgTop: Int,
    val bgBottom: Int,
    val time: Int,
    val seconds: Int,
    val date: Int,
    val glow: Int,
    val glowRadius: Float,
    val family: String,
    val letterSpacing: Float
)

object ClockThemes {
    val all: List<ClockTheme> = listOf(
        ClockTheme(
            "midnight", "Midnight Purple",
            Color.parseColor("#0D1230"), Color.parseColor("#04050D"),
            Color.parseColor("#F4F1FF"), Color.parseColor("#9D7CFF"), Color.parseColor("#B8B3DC"),
            Color.parseColor("#997C4DFF"), 28f, "sans-serif-light", 0f
        ),
        ClockTheme(
            "violet", "Violet Glow",
            Color.parseColor("#2A1065"), Color.parseColor("#0A0620"),
            Color.parseColor("#FFFFFF"), Color.parseColor("#C7B3FF"), Color.parseColor("#D9CCFF"),
            Color.parseColor("#CC9D7CFF"), 52f, "sans-serif-thin", 0f
        ),
        ClockTheme(
            "white", "Minimal White",
            Color.parseColor("#000000"), Color.parseColor("#0A0A0A"),
            Color.parseColor("#FFFFFF"), Color.parseColor("#8A8A8A"), Color.parseColor("#A0A0A0"),
            Color.TRANSPARENT, 0f, "sans-serif-thin", 0.02f
        ),
        ClockTheme(
            "ocean", "Ocean Blue",
            Color.parseColor("#06203A"), Color.parseColor("#020913"),
            Color.parseColor("#E6F4FF"), Color.parseColor("#4FC3F7"), Color.parseColor("#8FB8D6"),
            Color.parseColor("#884FC3F7"), 30f, "sans-serif-light", 0f
        ),
        ClockTheme(
            "amber", "Warm Amber",
            Color.parseColor("#120A00"), Color.parseColor("#000000"),
            Color.parseColor("#FFC66B"), Color.parseColor("#FF9800"), Color.parseColor("#B58A4A"),
            Color.parseColor("#66FF9800"), 24f, "sans-serif-light", 0f
        ),
        ClockTheme(
            "neon", "Cyber Neon",
            Color.parseColor("#0A0020"), Color.parseColor("#02000A"),
            Color.parseColor("#E0FFFF"), Color.parseColor("#FF2BD6"), Color.parseColor("#00E5FF"),
            Color.parseColor("#AA00E5FF"), 36f, "monospace", 0.04f
        )
    )

    fun byId(id: String): ClockTheme = all.firstOrNull { it.id == id } ?: all[0]
}