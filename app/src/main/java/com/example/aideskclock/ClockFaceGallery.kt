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
import java.util.Calendar

/** Galeri desain jam: kartu preview + preview besar + tombol Terapkan. */
object ClockFaceGallery {

    private fun previewTime(): Long {
        val c = Calendar.getInstance()
        c.set(2026, Calendar.DECEMBER, 21, 10, 8, 42)
        return c.timeInMillis
    }

    fun show(act: AppCompatActivity, onApplied: () -> Unit) {
        val d = act.resources.displayMetrics.density
        val pal = ThemeManager.palette(act)
        val base = ClockPrefs.load(act)
        var selected = base.face
        val time = previewTime()

        fun makeView(face: ClockFace): ClockFaceView {
            val v = ClockFaceView(act)
            val o = base.copy()
            o.face = face
            v.options = o
            v.fixedTime = time
            v.setColors(pal.textPrimary, pal.accent, pal.textMuted, pal.surface, pal.bgBottom)
            return v
        }

        fun cardBg(sel: Boolean): GradientDrawable {
            val g = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(pal.bgTop, pal.bgBottom))
            g.cornerRadius = 12 * d
            g.setStroke(((if (sel) 3 else 1) * d).toInt(), if (sel) pal.accent else pal.stroke)
            return g
        }

        // ---- panel kiri: preview besar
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
        left.addView(big, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (170 * d).toInt()))
        left.addView(bigName)
        val hint = TextView(act)
        hint.setTextColor(pal.textMuted)
        hint.textSize = 12f
        hint.gravity = Gravity.CENTER
        hint.text = "Pilih desain di kanan, lalu ketuk Terapkan.\nFormat jam, detik, dan tanggal diatur di Settings."
        hint.setPadding(0, (8 * d).toInt(), 0, 0)
        left.addView(hint)

        // ---- panel kanan: grid kartu
        val cards = HashMap<ClockFace, FrameLayout>()
        val grid = LinearLayout(act)
        grid.orientation = LinearLayout.VERTICAL

        fun refreshMarks() {
            for ((f, card) in cards) card.background = cardBg(f == selected)
            big.removeView(bigView)
            bigView.pause()
            bigView = makeView(selected)
            big.addView(bigView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            bigName.text = selected.title
        }

        for (rowFaces in ClockFace.values().toList().chunked(2)) {
            val row = LinearLayout(act)
            row.orientation = LinearLayout.HORIZONTAL
            for (f in rowFaces) {
                val card = FrameLayout(act)
                card.background = cardBg(f == selected)
                card.isClickable = true
                card.isFocusable = true
                card.addView(makeView(f), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                val name = TextView(act)
                name.text = (if (f == base.face) "\u2713 " else "") + f.title
                name.setTextColor(pal.textSecondary)
                name.textSize = 11f
                name.gravity = Gravity.CENTER
                card.addView(name, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
                    .also { it.bottomMargin = (4 * d).toInt() })
                card.setOnClickListener {
                    selected = f
                    refreshMarks()
                }
                cards[f] = card
                val lp = LinearLayout.LayoutParams(0, (96 * d).toInt(), 1f)
                lp.setMargins((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
                row.addView(card, lp)
            }
            if (rowFaces.size == 1) row.addView(android.view.View(act), LinearLayout.LayoutParams(0, 1, 1f))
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
            .setTitle("Pilih desain jam")
            .setView(root)
            .setPositiveButton("Terapkan") { _, _ ->
                val o = ClockPrefs.load(act)
                o.face = selected
                ClockPrefs.save(act, o)
                onApplied()
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.show()
        dialog.window?.setLayout((act.resources.displayMetrics.widthPixels * 0.96f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}