package com.example.aideskclock

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.media.AudioManager
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
import java.io.File
import java.util.Calendar

private val DAY_ORDER = intArrayOf(
    Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY,
    Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY
)
private val DAY_LABELS = arrayOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")
private val SOUND_EXT = setOf("mp3", "wav", "ogg", "m4a", "aac", "flac")

class AlarmSettings(
    private val fragment: Fragment,
    root: View,
    private val requestStorage: () -> Unit,
    private val requestNotifications: () -> Unit
) {
    private val act: Activity get() = fragment.requireActivity()
    private val list: LinearLayout = root.findViewById(R.id.alarmList)
    private val tvEmpty: TextView = root.findViewById(R.id.tvAlarmEmpty)
    private val btnAdd: TextView = root.findViewById(R.id.btnAddAlarm)
    private val btn5: TextView = root.findViewById(R.id.btnSnooze5)
    private val btn10: TextView = root.findViewById(R.id.btnSnooze10)
    private val seekVol: SeekBar = root.findViewById(R.id.seekAlarmVolume)
    private val tvWarn: TextView = root.findViewById(R.id.tvAlarmWarn)

    fun bind() {
        btnAdd.setOnClickListener {
            requestNotifications()
            edit(null)
        }
        btn5.setOnClickListener { AlarmPrefs.setSnooze(act, 5); renderSnooze() }
        btn10.setOnClickListener { AlarmPrefs.setSnooze(act, 10); renderSnooze() }
        seekVol.progress = AlarmPrefs.volume(act)
        seekVol.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) AlarmPrefs.setVolume(act, p.coerceAtLeast(10))
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        render()
    }

    /** Dipanggil tiap halaman Settings tampil (alarm sekali-bunyi bisa sudah mati sendiri). */
    fun render() {
        renderList()
        renderSnooze()
        val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        tvWarn.visibility =
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) == 0) View.VISIBLE else View.GONE
    }

    private fun renderSnooze() {
        val m = AlarmPrefs.snooze(act)
        stylePill(btn5, m == 5)
        stylePill(btn10, m == 10)
    }

    private fun daysSummary(days: Int): String {
        if (days == 0) return act.getString(R.string.alarm_once)
        if (days == 127) return act.getString(R.string.alarm_everyday)
        return DAY_ORDER.indices
            .filter { (days and (1 shl (DAY_ORDER[it] - 1))) != 0 }
            .joinToString(", ") { DAY_LABELS[it] }
    }

    private fun soundLabel(path: String): String {
        if (path.isBlank()) return act.getString(R.string.alarm_sound_default)
        if (AppFolders.hasStorage(act) && !File(path).isFile) {
            return act.getString(R.string.alarm_sound_missing)
        }
        return File(path).name
    }

    private fun renderList() {
        val alarms = AlarmRepository.all(act).sortedWith(compareBy({ it.hour }, { it.minute }))
        list.removeAllViews()
        tvEmpty.visibility = if (alarms.isEmpty()) View.VISIBLE else View.GONE
        val inflater = LayoutInflater.from(act)
        for (a in alarms) {
            val row = inflater.inflate(R.layout.item_alarm, list, false)
            row.findViewById<TextView>(R.id.tvAlarmTime).text = a.timeText()
            val name = a.label.ifBlank { act.getString(R.string.alarm_title_default) }
            row.findViewById<TextView>(R.id.tvAlarmInfo).text = name + " · " + daysSummary(a.days)
            row.findViewById<TextView>(R.id.tvAlarmSound).text = soundLabel(a.sound)
            val sw = row.findViewById<SwitchCompat>(R.id.swAlarm)
            sw.isChecked = a.enabled
            sw.setOnCheckedChangeListener { _, on ->
                val cur = AlarmRepository.get(act, a.id) ?: return@setOnCheckedChangeListener
                val updated = cur.copy(enabled = on)
                AlarmRepository.save(act, updated)
                AlarmScheduler.apply(act, updated)
                if (on) toastIn(AlarmScheduler.nextTrigger(updated))
            }
            row.setOnClickListener { edit(AlarmRepository.get(act, a.id)) }
            list.addView(row)
        }
    }

    private fun toastIn(at: Long) {
        val mins = ((at - System.currentTimeMillis()) / 60_000L).toInt() + 1
        Toast.makeText(act, act.getString(R.string.alarm_set_in, mins / 60, mins % 60), Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------ editor

    private fun edit(existing: Alarm?) {
        val builder = AlertDialog.Builder(act, R.style.MusicDialog)
        val v = LayoutInflater.from(builder.context).inflate(R.layout.dialog_alarm, null)
        val npH = v.findViewById<NumberPicker>(R.id.npHour)
        val npM = v.findViewById<NumberPicker>(R.id.npMinute)
        val etLabel = v.findViewById<EditText>(R.id.etAlarmLabel)
        val daysRow = v.findViewById<LinearLayout>(R.id.daysRow)
        val btnSound = v.findViewById<TextView>(R.id.btnAlarmSound)

        val now = Calendar.getInstance()
        npH.minValue = 0
        npH.maxValue = 23
        npH.displayedValues = Array(24) { String.format("%02d", it) }
        npH.value = existing?.hour ?: now.get(Calendar.HOUR_OF_DAY)
        npM.minValue = 0
        npM.maxValue = 59
        npM.displayedValues = Array(60) { String.format("%02d", it) }
        npM.value = existing?.minute ?: now.get(Calendar.MINUTE)
        npH.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        npM.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS

        etLabel.setText(existing?.label ?: "")
        var days = existing?.days ?: 0
        var sound = existing?.sound ?: ""
        btnSound.text = soundLabel(sound)

        val d = act.resources.displayMetrics.density
        for (i in DAY_ORDER.indices) {
            val tv = TextView(builder.context)
            tv.text = DAY_LABELS[i]
            tv.gravity = Gravity.CENTER
            tv.textSize = 12f
            tv.setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
            val bit = 1 shl (DAY_ORDER[i] - 1)
            stylePill(tv, (days and bit) != 0)
            tv.setOnClickListener {
                days = days xor bit
                stylePill(tv, (days and bit) != 0)
            }
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            lp.setMargins((2 * d).toInt(), 0, (2 * d).toInt(), 0)
            daysRow.addView(tv, lp)
        }

        btnSound.setOnClickListener {
            pickSound(sound) { picked ->
                sound = picked
                btnSound.text = soundLabel(sound)
            }
        }

        builder.setTitle(if (existing == null) R.string.alarm_new_title else R.string.alarm_edit_title)
            .setView(v)
            .setPositiveButton(R.string.save) { _, _ ->
                val a = Alarm(
                    id = existing?.id ?: AlarmRepository.newId(act),
                    hour = npH.value,
                    minute = npM.value,
                    label = etLabel.text.toString().trim(),
                    days = days,
                    enabled = true,
                    sound = sound
                )
                AlarmRepository.save(act, a)
                AlarmScheduler.cancelAll(act, a.id)
                toastIn(AlarmScheduler.schedule(act, a))
                render()
            }
            .setNegativeButton(R.string.cancel, null)
        if (existing != null) {
            builder.setNeutralButton(R.string.alarm_delete) { _, _ ->
                AlarmScheduler.cancelAll(act, existing.id)
                AlarmRepository.delete(act, existing.id)
                render()
            }
        }
        val dialog = builder.create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
        dialog.show()
    }

    // ------------------------------------------------------------ pemilih suara

    private fun pickSound(current: String, onPicked: (String) -> Unit) {
        if (!AppFolders.hasStorage(act)) {
            Toast.makeText(act, R.string.alarm_need_perm, Toast.LENGTH_LONG).show()
            requestStorage()
            return
        }
        AppFolders.ensureAlarmSounds()
        val files: List<File> = (AppFolders.alarmSounds().listFiles()?.toList() ?: emptyList())
            .filter { it.isFile && it.extension.lowercase() in SOUND_EXT }
            .sortedBy { it.name.lowercase() }

        val names = ArrayList<String>()
        names.add(act.getString(R.string.alarm_sound_default))
        files.forEach { names.add(it.name) }

        var checked = files.indexOfFirst { it.absolutePath == current } + 1 // 0 = default
        val preview = SoundPlayer(act)
        val vol = AlarmPrefs.volume(act).coerceIn(10, 100) / 100f

        AlertDialog.Builder(act, R.style.MusicDialog)
            .setTitle(if (files.isEmpty()) R.string.alarm_sound_pick_empty else R.string.alarm_sound_pick_title)
            .setSingleChoiceItems(names.toTypedArray(), checked) { _, which ->
                checked = which
                val path = if (which == 0) "" else files[which - 1].absolutePath
                val r = preview.play(path, loop = false, volume = vol)
                if (r == SoundPlayer.Result.FALLBACK || r == SoundPlayer.Result.FAILED) {
                    Toast.makeText(act, R.string.alarm_fallback_note, Toast.LENGTH_SHORT).show()
                }
            }
            .setPositiveButton(R.string.choose) { _, _ ->
                onPicked(if (checked == 0) "" else files[checked - 1].absolutePath)
            }
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener { preview.stop() }
            .show()
    }
}