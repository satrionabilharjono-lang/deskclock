package com.example.aideskclock

import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment

/** Kartu pengaturan jam di Settings → Appearance. Dibangun lewat kode, tersimpan otomatis. */
class ClockSettings(private val fragment: Fragment, private val box: LinearLayout) {

    private val act: AppCompatActivity get() = fragment.requireActivity() as AppCompatActivity
    private val d get() = act.resources.displayMetrics.density
    private lateinit var preview: ClockFaceView
    private lateinit var tvFace: TextView
    private lateinit var btnZone: TextView
    private lateinit var opts: ClockOptions

    fun bind() {
        opts = ClockPrefs.load(act)
        box.removeAllViews()
        val pal = ThemeManager.palette(act)

        // preview langsung
        val frame = FrameLayout(act)
        frame.setBackgroundResource(R.drawable.bg_art)
        preview = ClockFaceView(act)
        preview.fixedTime = null
        frame.addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        box.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (120 * d).toInt()))

        // desain jam
        val faceRow = LinearLayout(act)
        faceRow.orientation = LinearLayout.HORIZONTAL
        faceRow.gravity = Gravity.CENTER_VERTICAL
        tvFace = TextView(act)
        tvFace.setTextColor(pal.textPrimary)
        tvFace.textSize = 15f
        faceRow.addView(tvFace, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val btn = pill("Ganti desain jam")
        btn.setOnClickListener {
            ClockFaceGallery.show(act) {
                opts = ClockPrefs.load(act)
                refresh()
            }
        }
        faceRow.addView(btn)
        box.addView(faceRow, topMargin(12))

        box.addView(switchRow("Format 24 jam", opts.use24h) { opts.use24h = it; save() }, topMargin(8))
        box.addView(switchRow("Tampilkan detik", opts.showSeconds) { opts.showSeconds = it; save() }, topMargin(2))
        box.addView(switchRow("Tampilkan tanggal", opts.showDate) { opts.showDate = it; save() }, topMargin(2))
        box.addView(switchRow("Tampilkan hari", opts.showDay) { opts.showDay = it; save() }, topMargin(2))
        box.addView(sliderRow("Ukuran jam", 60, 100, opts.size) { opts.size = it; save() }, topMargin(8))
        box.addView(sliderRow("Posisi horizontal", 0, 100, opts.posX) { opts.posX = it; save() }, topMargin(4))
        box.addView(sliderRow("Posisi vertikal", 0, 100, opts.posY) { opts.posY = it; save() }, topMargin(4))

        val zoneRow = LinearLayout(act)
        zoneRow.orientation = LinearLayout.HORIZONTAL
        zoneRow.gravity = Gravity.CENTER_VERTICAL
        val zl = TextView(act)
        zl.text = "Zona waktu kedua (desain Dual Time)"
        zl.setTextColor(pal.textSecondary)
        zl.textSize = 13f
        zoneRow.addView(zl, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btnZone = pill(ClockPrefs.zoneLabel(opts.zone2))
        btnZone.setOnClickListener { pickZone() }
        zoneRow.addView(btnZone)
        box.addView(zoneRow, topMargin(10))

        refresh()
    }

    private fun refresh() {
        val pal = ThemeManager.palette(act)
        tvFace.text = "Desain: " + opts.face.title
        btnZone.text = ClockPrefs.zoneLabel(opts.zone2)
        preview.options = opts.copy()
        preview.setColors(pal.textPrimary, pal.accent, pal.textMuted, pal.surface, pal.bgBottom)
        preview.setTime(System.currentTimeMillis())
    }

    private fun save() {
        ClockPrefs.save(act, opts)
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

    private fun pickZone() {
        val names = ClockPrefs.ZONES.map { it.second + "  (" + it.first + ")" }.toTypedArray()
        val cur = ClockPrefs.ZONES.indexOfFirst { it.first == opts.zone2 }.coerceAtLeast(0)
        AlertDialog.Builder(act, R.style.MusicDialog)
            .setTitle("Zona waktu kedua")
            .setSingleChoiceItems(names, cur) { dlg, which ->
                opts.zone2 = ClockPrefs.ZONES[which].first
                save()
                dlg.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}