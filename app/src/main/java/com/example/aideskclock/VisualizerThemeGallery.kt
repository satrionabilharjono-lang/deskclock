package com.example.aideskclock

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Galeri tema visualizer: kartu preview 8 tema + preview besar + tombol Terapkan. */
object VisualizerThemeGallery {

    fun show(act: AppCompatActivity, onApplied: () -> Unit) {
        val d = act.resources.displayMetrics.density
        val pal = ThemeManager.palette(act)
        val base = VisualizerPrefs.load(act)
        var selected = base.theme

        fun makeView(theme: VisualizerTheme): VisualizerView {
            val v = VisualizerView(act)
            val o = base.copy()
            o.theme = theme
            v.options = o
            v.fixedPreview = true
            v.setColors(pal.textPrimary, pal.accent, pal.accentDeep, pal.textMuted, pal.surface, pal.bgBottom)
            return v
        }

        fun cardBg(sel: Boolean): GradientDrawable {
            val g = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(pal.bgTop, pal.bgBottom))
            g.cornerRadius = 12 * d
            g.setStroke(((if (sel) 3 else 1) * d).toInt(), if (sel) pal.accent else pal.stroke)
            return g
        }

        // Panel kiri: preview besar
        val big = FrameLayout(act)
        var bigView = makeView(selected)
        big.addView(bigView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        big.background = cardBg(false)

        val bigName = TextView(act)
        bigName.setTextColor(pal.accent)
        bigName.textSize = 15f
        bigName.gravity = Gravity.CENTER
        bigName.setPadding(0, (8 * d).toInt(), 0, 0)
        bigName.text = selected.title

        val left = LinearLayout(act)
        left.orientation = LinearLayout.VERTICAL
        left.addView(big, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (160 * d).toInt()))
        left.addView(bigName)

        val hint = TextView(act)
        hint.setTextColor(pal.textMuted)
        hint.textSize = 12f
        hint.gravity = Gravity.CENTER
        hint.text = selected.desc + "\nKetuk Terapkan untuk menggunakan tema ini."
        hint.setPadding(0, (6 * d).toInt(), 0, 0)
        left.addView(hint)

        // Panel kanan: grid kartu (8 tema)
        val cards = HashMap<VisualizerTheme, FrameLayout>()
        val grid = LinearLayout(act)
        grid.orientation = LinearLayout.VERTICAL

        fun refreshMarks() {
            for ((t, card) in cards) card.background = cardBg(t == selected)
            big.removeView(bigView)
            bigView = makeView(selected)
            big.addView(bigView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            bigName.text = selected.title
            hint.text = selected.desc + "\nKetuk Terapkan untuk menggunakan tema ini."
        }

        for (rowThemes in VisualizerTheme.values().toList().chunked(2)) {
            val row = LinearLayout(act)
            row.orientation = LinearLayout.HORIZONTAL
            for (t in rowThemes) {
                val card = FrameLayout(act)
                card.background = cardBg(t == selected)
                card.isClickable = true
                card.isFocusable = true
                card.addView(makeView(t), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                val name = TextView(act)
                name.text = (if (t == base.theme) "\u2713 " else "") + t.title
                name.setTextColor(pal.textSecondary)
                name.textSize = 11f
                name.gravity = Gravity.CENTER
                card.addView(
                    name,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
                        .also { it.bottomMargin = (4 * d).toInt() }
                )
                card.setOnClickListener {
                    selected = t
                    refreshMarks()
                }
                cards[t] = card
                val lp = LinearLayout.LayoutParams(0, (92 * d).toInt(), 1f)
                lp.setMargins((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
                row.addView(card, lp)
            }
            if (rowThemes.size == 1) row.addView(android.view.View(act), LinearLayout.LayoutParams(0, 1, 1f))
            grid.addView(row)
        }

        val scroll = ScrollView(act)
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(grid)

        val root = LinearLayout(act)
        root.orientation = LinearLayout.HORIZONTAL
        root.setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), 0)
        root.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 5f))
        val rlp = LinearLayout.LayoutParams(0, (act.resources.displayMetrics.heightPixels * 0.62f).toInt(), 6f)
        rlp.marginStart = (10 * d).toInt()
        root.addView(scroll, rlp)

        val dialog = AlertDialog.Builder(act, R.style.MusicDialog)
            .setTitle("Pilih Tema Visualizer")
            .setView(root)
            .setPositiveButton("Terapkan") { _, _ ->
                val o = VisualizerPrefs.load(act)
                o.theme = selected
                VisualizerPrefs.save(act, o)
                onApplied()
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.show()
        dialog.window?.setLayout((act.resources.displayMetrics.widthPixels * 0.96f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}