package com.example.aideskclock

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class AlarmActivity : AppCompatActivity() {

    private var alarmId = -1
    private val ender: () -> Unit = { if (!isFinishing) finish() }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        )
        setContentView(R.layout.activity_alarm)

        alarmId = intent.getIntExtra(AlarmService.EXTRA_ID, -1)
        if (!AlarmService.ringing) { // alarm sudah selesai sebelum layar ini muncul
            finish()
            return
        }
        val a = AlarmRepository.get(this, alarmId)
        findViewById<TextView>(R.id.tvAlarmTimeBig).text = a?.timeText() ?: ""
        findViewById<TextView>(R.id.tvAlarmLabelBig).text =
            a?.label?.takeIf { it.isNotBlank() } ?: getString(R.string.alarm_ringing)

        val snooze = findViewById<TextView>(R.id.btnAlarmSnooze)
        snooze.text = getString(R.string.alarm_snooze_action, AlarmPrefs.snooze(this))
        snooze.setOnClickListener { send(AlarmService.ACTION_SNOOZE) }
        findViewById<TextView>(R.id.btnAlarmStop).setOnClickListener { send(AlarmService.ACTION_STOP) }

        AlarmService.onEnded = ender
    }

    private fun send(action: String) {
        ContextCompat.startForegroundService(
            this,
            Intent(this, AlarmService::class.java).setAction(action)
                .putExtra(AlarmService.EXTRA_ID, alarmId)
        )
    }

    override fun onDestroy() {
        if (AlarmService.onEnded === ender) AlarmService.onEnded = null
        super.onDestroy()
    }
}