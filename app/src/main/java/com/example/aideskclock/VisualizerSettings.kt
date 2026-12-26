package com.example.aideskclock

import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment

/** Kartu Pengaturan Visualizer Musik di Settings -> Appearance. */
class VisualizerSettings(private val fragment: Fragment, private val box: LinearLayout) {

    private val act: AppCompatActivity get() = fragment.requireActivity() as AppCompatActivity
    private val d get() = act.resources.displayMetrics.density
    private lateinit var preview: VisualizerView
    private lateinit var tvTheme: TextView
    private lateinit var btnPalette: TextView
    private lateinit var btnFixed: TextView
    private lateinit var btnRandom: TextView
    private lateinit var opts: VisualizerOptions

    fun bind() {
        opts = VisualizerPrefs.load(act)
        box.removeAllViews()
        val pal = ThemeManager.palette(act)

        // Live preview
        val frame = FrameLayout(act)
        frame.setBackgroundResource(R.drawable.bg_art)
        preview = VisualizerView(act)
        preview.fixedPreview = true
        frame.addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        box.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (120 * d).toInt()))

        // Visualizer theme button
        val themeRow = LinearLayout(act)
        themeRow.orientation = LinearLayout.HORIZONTAL
        themeRow.gravity = Gravity.CENTER_VERTICAL
        tvTheme = TextView(act)
        tvTheme.setTextColor(pal.textPrimary)
        tvTheme.textSize = 15f
        themeRow.addView(tvTheme, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val btn = pill("Ganti Tema Visualizer")
        btn.setOnClickListener {
            VisualizerThemeGallery.show(act) {
                opts = VisualizerPrefs.load(act)
                refresh()
            }
        }
        themeRow.addView(btn)
        box.addView(themeRow, topMargin(12))

        // Sliders
        box.addView(sliderRow("Kecepatan animasi", 1, 100, opts.speed) { opts.speed = it; save() }, topMargin(8))
        box.addView(sliderRow("Sensitivitas audio", 1, 100, opts.sensitivity) { opts.sensitivity = it; save() }, topMargin(4))

        // Color Mode Pills
        val colorLabel = TextView(act)
        colorLabel.text = "Skema Warna Visualizer"
        colorLabel.setTextColor(pal.textSecondary)
        colorLabel.textSize = 13f
        box.addView(colorLabel, topMargin(8))

        val colorRow = LinearLayout(act)
        colorRow.orientation = LinearLayout.HORIZONTAL
        btnPalette = colorPill(ColorMode.PALETTE.title) { opts.colorMode = ColorMode.PALETTE; save() }
        btnFixed = colorPill(ColorMode.FIXED.title) { opts.colorMode = ColorMode.FIXED; save() }
        btnRandom = colorPill(ColorMode.RANDOM.title) { opts.colorMode = ColorMode.RANDOM; save() }

        val lp1 = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.marginEnd = (3 * d).toInt() }
        val lp2 = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.marginEnd = (3 * d).toInt() }
        val lp3 = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        colorRow.addView(btnPalette, lp1)
        colorRow.addView(btnFixed, lp2)
        colorRow.addView(btnRandom, lp3)
        box.addView(colorRow, topMargin(4))

        // Toggles
        box.addView(switchRow("Tampilkan Visualizer di Clock", opts.showOnClock) { opts.showOnClock = it; save() }, topMargin(10))
        box.addView(switchRow("Tampilkan Judul Lagu di Clock", opts.showSongInfoOnClock) { opts.showSongInfoOnClock = it; save() }, topMargin(2))
        box.addView(switchRow("Penghemat Baterai (30 FPS)", opts.batterySaver) { opts.batterySaver = it; save() }, topMargin(2))

        refresh()
    }

    fun refresh() {
        val pal = ThemeManager.palette(act)
        tvTheme.text = "Visualizer: " + opts.theme.title
        preview.options = opts.copy()
        preview.setColors(pal.textPrimary, pal.accent, pal.accentDeep, pal.textMuted, pal.surface, pal.bgBottom)

        stylePill(btnPalette, opts.colorMode == ColorMode.PALETTE)
        stylePill(btnFixed, opts.colorMode == ColorMode.FIXED)
        stylePill(btnRandom, opts.colorMode == ColorMode.RANDOM)
    }

    private fun save() {
        VisualizerPrefs.save(act, opts)
        refresh()
    }

    private fun topMargin(dp: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = (dp * d).toInt()
        return lp
    }

    private fun pill(text: String): TextView {
        val t = TextView(act)
        t.text = text
        t.textSize = 12f
        t.isClickable = true
        t.isFocusable = true
        t.setBackgroundResource(R.drawable.bg_pill_button)
        t.setTextColor(0xFFFFFFFF.toInt())
        t.setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
        return t
    }

    private fun colorPill(text: String, onClick: () -> Unit): TextView {
        val t = TextView(act)
        t.text = text
        t.textSize = 11f
        t.gravity = Gravity.CENTER
        t.isClickable = true
        t.isFocusable = true
        t.setPadding(0, (7 * d).toInt(), 0, (7 * d).toInt())
        t.setOnClickListener { onClick() }
        return t
    }

    private fun switchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val pal = ThemeManager.palette(act)
        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val tv = TextView(act)
        tv.text = title
        tv.setTextColor(pal.textSecondary)
        tv.textSize = 13f
        row.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = SwitchCompat(act)
        sw.isChecked = checked
        sw.setOnCheckedChangeListener { _, v -> onChange(v) }
        row.addView(sw)
        return row
    }

    private fun sliderRow(title: String, min: Int, max: Int, value: Int, onChange: (Int) -> Unit): LinearLayout {
        val pal = ThemeManager.palette(act)
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        val tv = TextView(act)
        tv.text = title
        tv.setTextColor(pal.textSecondary)
        tv.textSize = 13f
        col.addView(tv)
        val sb = SeekBar(act)
        sb.max = max - min
        sb.progress = value - min
        sb.setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
        sb.progressTintList = android.content.res.ColorStateList.valueOf(pal.accent)
        sb.thumbTintList = android.content.res.ColorStateList.valueOf(pal.accent)
        sb.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x33FFFFFF)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) onChange(min + p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        col.addView(sb)
        return col
    }
}