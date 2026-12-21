package com.example.aideskclock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AlarmService.EXTRA_ID, -1)
        val snoozed = intent.getBooleanExtra(AlarmScheduler.EXTRA_SNOOZE, false)
        val alarm = AlarmRepository.get(context, id) ?: return

        if (!snoozed) {
            if (!alarm.enabled) return
            if (alarm.days == 0) {
                AlarmRepository.save(context, alarm.copy(enabled = false)) // sekali bunyi
            } else {
                AlarmScheduler.schedule(context, alarm) // jadwalkan kemunculan berikutnya
            }
        }

        ContextCompat.startForegroundService(
            context,
            Intent(context, AlarmService::class.java)
                .setAction(AlarmService.ACTION_RING)
                .putExtra(AlarmService.EXTRA_ID, id)
        )
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AlarmScheduler.rescheduleAll(context)
    }
}