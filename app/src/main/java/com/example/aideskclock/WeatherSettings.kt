package com.example.aideskclock

import android.app.Activity
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WeatherSettings(private val fragment: Fragment, root: View) {

    private val act: Activity get() = fragment.requireActivity()
    private val sw: SwitchCompat = root.findViewById(R.id.swWeather)
    private val btnArea: TextView = root.findViewById(R.id.btnWeatherCity)
    private val btnReset: TextView = root.findViewById(R.id.btnWeatherSearch) // dipakai sebagai "Kembali ke default"
    private val btnC: TextView = root.findViewById(R.id.btnUnitC)
    private val btnF: TextView = root.findViewById(R.id.btnUnitF)
    private val btnRefresh: TextView = root.findViewById(R.id.btnWeatherRefresh)
    private val tvStatus: TextView = root.findViewById(R.id.tvWeatherStatus)
    private val timeFmt = SimpleDateFormat("d MMM, HH:mm", Locale("id", "ID"))
    private val hmFmt = SimpleDateFormat("EEE HH:mm", Locale("id", "ID"))
    private var refreshing = false

    fun bind() {
        sw.isChecked = WeatherRepository.enabled(act)
        sw.setOnCheckedChangeListener { _, on ->
            WeatherRepository.setEnabled(act, on)
            if (on) doRefresh(false)
        }
        btnArea.setOnClickListener { openWheel() }
        btnReset.setOnClickListener {
            WeatherRepository.resetPlace(act)
            Toast.makeText(
                act, act.getString(R.string.wx_area_set, WeatherRepository.DEFAULT_PLACE.label),
                Toast.LENGTH_SHORT
            ).show()
            doRefresh(true)
        }
        btnC.setOnClickListener { WeatherRepository.setFahrenheit(act, false); render() }
        btnF.setOnClickListener { WeatherRepository.setFahrenheit(act, true); render() }
        btnRefresh.setOnClickListener { doRefresh(true) }
        render()
    }

    fun render() {
        val pl = WeatherRepository.place(act)
        btnArea.text = pl.label
        val fh = WeatherRepository.fahrenheit(act)
        stylePill(btnC, !fh)
        stylePill(btnF, fh)

        val cur = WeatherRepository.current(act)
        val sb = StringBuilder()
        when {
            refreshing -> sb.append(act.getString(R.string.weather_updating))
            cur == null -> sb.append(act.getString(R.string.weather_no_data))
            else -> {
                val f = cur.f
                sb.append(act.getString(R.string.weather_last, timeFmt.format(Date(cur.fetchedAt))))
                sb.append('\n').append(act.getString(R.string.wx_forecast_for, hmFmt.format(Date(f.atMs))))
                sb.append('\n').append(
                    WeatherText.temp(act, f) + " · " + WeatherText.label(f) +
                        (if (f.hum >= 0) " · " + act.getString(R.string.weather_humidity, f.hum) else "") +
                        (if (f.ws > 0) " · " + act.getString(R.string.wx_wind, f.ws, f.wd) else "")
                )
                if (cur.outdated) sb.append('\n').append(act.getString(R.string.weather_stale_suffix))
            }
        }
        if (!refreshing && WeatherRepository.lastFailed) {
            sb.append('\n').append(act.getString(R.string.wx_error, WeatherRepository.lastError))
        }
        sb.append('\n').append(act.getString(R.string.wx_source))
        tvStatus.text = sb.toString()
    }

    private fun doRefresh(force: Boolean) {
        refreshing = true
        render()
        WeatherRepository.refresh(act, force) {
            refreshing = false
            if (fragment.isAdded && fragment.view != null) render()
        }
    }

    private fun choose(code: String, label: String) {
        WeatherRepository.setPlace(act, WeatherPlace(code, label))
        Toast.makeText(act, act.getString(R.string.wx_area_set, label), Toast.LENGTH_SHORT).show()
        doRefresh(true)
    }

    // ------------------------------------------------------------ roda geser

    private fun openWheel() {
        Toast.makeText(act, R.string.weather_updating, Toast.LENGTH_SHORT).show()
        RegionDb.io.execute {
            val tree = try { RegionDb.loadTree(act) } catch (e: Exception) { null }
            act.runOnUiThread {
                if (!fragment.isAdded) return@runOnUiThread
                if (tree == null) {
                    Toast.makeText(act, R.string.wx_db_missing, Toast.LENGTH_LONG).show()
                } else {
                    showWheel(tree)
                }
            }
        }
    }

    private fun showWheel(tree: RegionDb.Tree) {
        val d = act.resources.displayMetrics.density
        val titles = intArrayOf(
            R.string.wx_col_province, R.string.wx_col_city, R.string.wx_col_district, R.string.wx_col_village
        )
        val pickers = Array(4) { NumberPicker(act) }
        val lists = Array<List<Region>>(4) { emptyList() }

        fun fill(level: Int, parent: String) {
            val l = tree.children(parent)
            lists[level] = l
            val p = pickers[level]
            p.displayedValues = null
            p.minValue = 0
            p.maxValue = if (l.isEmpty()) 0 else l.size - 1
            p.displayedValues = if (l.isEmpty()) arrayOf("-") else l.map { it.name }.toTypedArray()
            p.value = 0
            p.wrapSelectorWheel = false
        }

        fun selected(level: Int): Region? = lists[level].getOrNull(pickers[level].value)

        val summary = TextView(act)
        summary.setTextColor(ContextCompat.getColor(act, R.color.purple_accent))
        summary.textSize = 13f
        summary.gravity = Gravity.CENTER
        summary.setPadding(0, (6 * d).toInt(), 0, 0)

        fun updateSummary() {
            val v = selected(3)
            summary.text = if (v == null) "" else
                "${v.name}, ${selected(2)?.name ?: ""}, ${selected(1)?.name ?: ""}"
        }

        fun cascade(from: Int) {
            for (l in from..3) {
                fill(l, selected(l - 1)?.code ?: "")
            }
            updateSummary()
        }

        fill(0, "")
        // posisi awal = wilayah yang sedang dipakai
        val cur = WeatherRepository.place(act).code
        val parts = cur.split('.')
        if (parts.size == 4) {
            val p1 = parts[0]
            val p2 = "${parts[0]}.${parts[1]}"
            val p3 = "$p2.${parts[2]}"
            pickers[0].value = lists[0].indexOfFirst { it.code == p1 }.coerceAtLeast(0)
            fill(1, p1)
            pickers[1].value = lists[1].indexOfFirst { it.code == p2 }.coerceAtLeast(0)
            fill(2, p2)
            pickers[2].value = lists[2].indexOfFirst { it.code == p3 }.coerceAtLeast(0)
            fill(3, p3)
            pickers[3].value = lists[3].indexOfFirst { it.code == cur }.coerceAtLeast(0)
            updateSummary()
        } else {
            cascade(1)
        }

        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        for (i in 0..3) {
            val col = LinearLayout(act)
            col.orientation = LinearLayout.VERTICAL
            col.gravity = Gravity.CENTER_HORIZONTAL
            val label = TextView(act)
            label.setText(titles[i])
            label.setTextColor(ContextCompat.getColor(act, R.color.text_muted))
            label.textSize = 11f
            label.gravity = Gravity.CENTER
            col.addView(label)
            stylePicker(pickers[i])
            col.addView(pickers[i], LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (170 * d).toInt()))
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            pickers[i].setOnValueChangedListener { _, _, _ ->
                if (i < 3) cascade(i + 1) else updateSummary()
            }
        }

        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), 0)
        box.addView(row)
        box.addView(summary)

        val dialog = AlertDialog.Builder(act, R.style.MusicDialog)
            .setTitle(R.string.wx_wheel_title)
            .setView(box)
            .setPositiveButton(R.string.choose) { _, _ ->
                val v = selected(3)
                if (v == null) {
                    Toast.makeText(act, R.string.wx_empty_level, Toast.LENGTH_SHORT).show()
                } else {
                    choose(v.code, "${v.name}, ${selected(2)?.name ?: ""}, ${selected(1)?.name ?: ""}")
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.show()
        val w = (act.resources.displayMetrics.widthPixels * 0.94f).toInt()
        dialog.window?.setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** Teks roda dibuat terang dan besar agar terlihat di dialog gelap. */
    private fun stylePicker(p: NumberPicker) {
        p.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        val color = ContextCompat.getColor(act, R.color.text_primary)
        for (i in 0 until p.childCount) {
            val v = p.getChildAt(i)
            if (v is EditText) {
                v.setTextColor(color)
                v.textSize = 15f
            }
        }
        try {
            val f = NumberPicker::class.java.getDeclaredField("mSelectorWheelPaint")
            f.isAccessible = true
            val paint = f.get(p) as Paint
            paint.color = color
            paint.textSize = 15f * act.resources.displayMetrics.scaledDensity
        } catch (e: Exception) {
            // Android versi baru membatasi refleksi; teks tetap tampil dengan warna tema
        }
        p.invalidate()
    }
}