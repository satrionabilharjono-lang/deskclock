package com.example.aideskclock

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale

/**
 * days: bitmask hari, bit = 1 shl (Calendar.DAY_OF_WEEK - 1). 0 = sekali bunyi.
 * sound: path file di AlarmSounds, atau "" untuk suara default.
 */
data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val label: String,
    val days: Int,
    val enabled: Boolean,
    val sound: String
) {
    fun timeText(): String = String.format(Locale.US, "%02d:%02d", hour, minute)
}

object AlarmPrefs {
    private fun p(c: Context) =
        c.applicationContext.getSharedPreferences("alarm_prefs", Context.MODE_PRIVATE)

    fun snooze(c: Context) = p(c).getInt("snooze", 10)
    fun setSnooze(c: Context, minutes: Int) = p(c).edit().putInt("snooze", minutes).apply()

    /** 10..100, relatif terhadap volume alarm sistem. */
    fun volume(c: Context) = p(c).getInt("volume", 100)
    fun setVolume(c: Context, v: Int) = p(c).edit().putInt("volume", v).apply()
}

object AlarmRepository {
    private fun prefs(c: Context) =
        c.applicationContext.getSharedPreferences("alarms", Context.MODE_PRIVATE)

    private fun read(c: Context): MutableList<Alarm> {
        val s = prefs(c).getString("list", null) ?: return ArrayList()
        return try {
            val a = JSONArray(s)
            val out = ArrayList<Alarm>()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(
                    Alarm(
                        o.getInt("id"), o.getInt("h"), o.getInt("m"), o.optString("label"),
                        o.optInt("days"), o.optBoolean("on", true), o.optString("sound")
                    )
                )
            }
            out
        } catch (e: JSONException) {
            ArrayList()
        }
    }

    private fun write(c: Context, list: List<Alarm>) {
        val a = JSONArray()
        for (x in list) {
            a.put(
                JSONObject().put("id", x.id).put("h", x.hour).put("m", x.minute)
                    .put("label", x.label).put("days", x.days).put("on", x.enabled)
                    .put("sound", x.sound)
            )
        }
        prefs(c).edit().putString("list", a.toString()).commit()
    }

    @Synchronized fun all(c: Context): List<Alarm> = read(c)

    @Synchronized fun get(c: Context, id: Int): Alarm? = read(c).firstOrNull { it.id == id }

    @Synchronized fun save(c: Context, a: Alarm) {
        val l = read(c)
        val i = l.indexOfFirst { it.id == a.id }
        if (i >= 0) l[i] = a else l.add(a)
        write(c, l)
    }

    @Synchronized fun delete(c: Context, id: Int) {
        val l = read(c)
        l.removeAll { it.id == id }
        write(c, l)
    }

    @Synchronized fun newId(c: Context): Int {
        val n = prefs(c).getInt("next_id", 1)
        prefs(c).edit().putInt("next_id", n + 1).commit()
        return n
    }
}

object AlarmScheduler {
    const val ACTION_FIRE = "com.example.aideskclock.alarm.FIRE"
    const val EXTRA_SNOOZE = "snooze"
    private const val SNOOZE_OFFSET = 1_000_000

    private fun flags() = PendingIntent.FLAG_UPDATE_CURRENT or
        (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)

    private fun firePi(c: Context, id: Int, snooze: Boolean): PendingIntent {
        val i = Intent(c, AlarmReceiver::class.java)
            .setAction(ACTION_FIRE)
            .putExtra(AlarmService.EXTRA_ID, id)
            .putExtra(EXTRA_SNOOZE, snooze)
        return PendingIntent.getBroadcast(c, if (snooze) id + SNOOZE_OFFSET else id, i, flags())
    }

    private fun showPi(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), flags()
    )

    private fun am(c: Context) = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun setAt(c: Context, id: Int, at: Long, snooze: Boolean) {
        am(c).setAlarmClock(AlarmManager.AlarmClockInfo(at, showPi(c)), firePi(c, id, snooze))
    }

    fun nextTrigger(a: Alarm, now: Long = System.currentTimeMillis()): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = now
        c.set(Calendar.HOUR_OF_DAY, a.hour)
        c.set(Calendar.MINUTE, a.minute)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        for (i in 0..7) {
            val bit = 1 shl (c.get(Calendar.DAY_OF_WEEK) - 1)
            val dayOk = a.days == 0 || (a.days and bit) != 0
            if (dayOk && c.timeInMillis > now) return c.timeInMillis
            c.add(Calendar.DAY_OF_YEAR, 1)
        }
        return c.timeInMillis
    }

    /** Menjadwalkan (menimpa jadwal lama dengan id yang sama, jadi tidak terduplikasi). */
    fun schedule(c: Context, a: Alarm): Long {
        val t = nextTrigger(a)
        setAt(c, a.id, t, false)
        return t
    }

    fun cancelAll(c: Context, id: Int) {
        am(c).cancel(firePi(c, id, false))
        am(c).cancel(firePi(c, id, true))
    }

    fun apply(c: Context, a: Alarm) {
        cancelAll(c, a.id)
        if (a.enabled) schedule(c, a)
    }

    fun snooze(c: Context, id: Int, minutes: Int) {
        setAt(c, id, System.currentTimeMillis() + minutes * 60_000L, true)
    }

    fun rescheduleAll(c: Context) {
        for (a in AlarmRepository.all(c)) if (a.enabled) schedule(c, a)
    }
}

/** Memutar file suara alarm; jatuh ke suara default sistem jika file hilang/rusak. */
class SoundPlayer(private val ctx: Context) {
    enum class Result { CUSTOM, DEFAULT, FALLBACK, FAILED }

    private var mp: MediaPlayer? = null

    fun play(path: String, loop: Boolean, volume: Float): Result {
        stop()
        if (path.isNotBlank()) {
            val f = File(path)
            if (f.isFile && f.canRead() && start({ it.setDataSource(f.absolutePath) }, loop, volume)) {
                return Result.CUSTOM
            }
            return if (startDefault(loop, volume)) Result.FALLBACK else Result.FAILED
        }
        return if (startDefault(loop, volume)) Result.DEFAULT else Result.FAILED
    }

    private fun startDefault(loop: Boolean, volume: Float): Boolean {
        val uri = RingtoneManager.getActualDefaultRingtoneUri(ctx, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        return uri != null && start({ it.setDataSource(ctx, uri) }, loop, volume)
    }

    private fun start(source: (MediaPlayer) -> Unit, loop: Boolean, volume: Float): Boolean {
        val p = MediaPlayer()
        return try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            source(p)
            p.isLooping = loop
            p.setVolume(volume, volume)
            p.prepare() // file lokal pendek; sinkron agar fallback bisa langsung dicoba
            p.start()
            mp = p
            true
        } catch (e: Exception) {
            try {
                p.release()
            } catch (e2: Exception) {
                // abaikan
            }
            false
        }
    }

    fun stop() {
        mp?.let {
            try {
                it.stop()
            } catch (e: Exception) {
                // abaikan
            }
            try {
                it.release()
            } catch (e: Exception) {
                // abaikan
            }
        }
        mp = null
    }
}