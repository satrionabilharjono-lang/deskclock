package com.example.aideskclock

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import javax.net.ssl.SSLException
import kotlin.math.abs
import kotlin.math.roundToInt

data class WeatherPlace(val code: String, val label: String)

data class Forecast(
    val atMs: Long, val temp: Double, val hum: Int, val code: Int,
    val desc: String, val ws: Double, val wd: String
)

data class Current(val f: Forecast, val outdated: Boolean, val fetchedAt: Long)

object WeatherRepository {
    private const val PREFS = "weather_bmkg"
    private const val FRESH_MS = 5 * 60 * 60 * 1000L     // data < 5 jam: tidak diunduh ulang otomatis
    private const val RETRY_GAP_MS = 10 * 60 * 1000L     // jeda minimal setelah percobaan otomatis
    private const val SLOT_TOLERANCE_MS = 3 * 60 * 60 * 1000L + 30 * 60 * 1000L
    const val AUTO_INTERVAL_MS = 6 * 60 * 60 * 1000L

    val DEFAULT_PLACE = WeatherPlace("36.74.05.1003", "Pisangan, Ciputat Timur, Kota Tangerang Selatan")

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var fetching = false
    private var lastAttempt = 0L
    private val waiting = ArrayList<(Boolean) -> Unit>()

    @Volatile var lastFailed = false
        private set
    @Volatile var lastError = ""
        private set

    private fun p(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(c: Context) = p(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("enabled", v).apply()
    fun fahrenheit(c: Context) = p(c).getBoolean("fahrenheit", false)
    fun setFahrenheit(c: Context, v: Boolean) = p(c).edit().putBoolean("fahrenheit", v).apply()

    fun place(c: Context): WeatherPlace {
        val s = p(c)
        val code = s.getString("place_code", null) ?: return DEFAULT_PLACE
        return WeatherPlace(code, s.getString("place_label", code) ?: code)
    }

    fun setPlace(c: Context, pl: WeatherPlace) {
        p(c).edit().putString("place_code", pl.code).putString("place_label", pl.label)
            .remove("fc").remove("fetched_at").apply()
        lastFailed = false
        lastAttempt = 0L
    }

    fun resetPlace(c: Context) {
        p(c).edit().remove("place_code").remove("place_label").remove("fc").remove("fetched_at").apply()
        lastFailed = false
        lastAttempt = 0L
    }

    // ------------------------------------------------------------ cache

    fun fetchedAt(c: Context) = p(c).getLong("fetched_at", 0L)

    private fun readForecasts(c: Context): List<Forecast> {
        val s = p(c).getString("fc", null) ?: return emptyList()
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                Forecast(
                    o.getLong("at"), o.getDouble("t"), o.getInt("hu"), o.getInt("w"),
                    o.optString("d"), o.optDouble("ws", 0.0), o.optString("wd")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(c: Context, list: List<Forecast>) {
        val a = JSONArray()
        for (f in list) {
            a.put(
                JSONObject().put("at", f.atMs).put("t", f.temp).put("hu", f.hum).put("w", f.code)
                    .put("d", f.desc).put("ws", f.ws).put("wd", f.wd)
            )
        }
        p(c).edit().putString("fc", a.toString()).putLong("fetched_at", System.currentTimeMillis()).apply()
    }

    /** Prakiraan yang paling dekat dengan waktu sekarang. outdated = tidak ada slot dalam ±3,5 jam. */
    fun current(c: Context): Current? {
        val list = readForecasts(c)
        if (list.isEmpty()) return null
        val now = System.currentTimeMillis()
        val best = list.minByOrNull { abs(it.atMs - now) } ?: return null
        return Current(best, abs(best.atMs - now) > SLOT_TOLERANCE_MS, fetchedAt(c))
    }

    // ------------------------------------------------------------ jaringan

    /** Panggil dari main thread. [onDone] dipanggil di main thread. */
    fun refresh(c: Context, force: Boolean, onDone: (Boolean) -> Unit) {
        val app = c.applicationContext
        val pl = place(app)
        val now = System.currentTimeMillis()
        if (!force) {
            if (fetchedAt(app) != 0L && now - fetchedAt(app) < FRESH_MS) {
                onDone(true)
                return
            }
            if (now - lastAttempt < RETRY_GAP_MS) {
                onDone(!lastFailed)
                return
            }
        }
        waiting.add(onDone)
        if (fetching) return
        fetching = true
        lastAttempt = now
        io.execute {
            var err = ""
            val ok = try {
                save(app, download(pl.code))
                true
            } catch (e: UnknownHostException) {
                err = "Tidak ada koneksi internet"; false
            } catch (e: SSLException) {
                err = "Kesalahan SSL/sertifikat (${e.message})"; false
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName; false
            }
            main.post {
                fetching = false
                lastFailed = !ok
                lastError = err
                val cbs = ArrayList(waiting)
                waiting.clear()
                cbs.forEach { it(ok) }
            }
        }
    }

    private fun download(code: String): List<Forecast> {
        if (!Regex("""\d{2}\.\d{2}\.\d{2}\.\d{4}""").matches(code)) throw IOException("Kode wilayah tidak valid: $code")
        val conn = URL("https://www.bmkg.go.id/publik/cuaca/$code").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) AIDeskClock")
            val status = conn.responseCode
            if (status != 200) throw IOException("BMKG membalas HTTP $status")
            val type = conn.contentType ?: ""
            if (!type.contains("json", ignoreCase = true)) throw IOException("Respons bukan JSON ($type)")
            return parse(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    private fun parseTime(o: JSONObject): Long? {
        val utc = o.optString("utc_datetime", "")
        val tryList = listOf(
            utc to "yyyy-MM-dd HH:mm:ss",
            o.optString("datetime", "") to "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for ((s, pat) in tryList) {
            if (s.isBlank() || s == "null") continue
            try {
                val f = SimpleDateFormat(pat, Locale.US)
                f.timeZone = TimeZone.getTimeZone("UTC")
                return f.parse(s)?.time
            } catch (e: Exception) {
                // coba format berikutnya
            }
        }
        return null
    }

    fun parse(body: String): List<Forecast> {
        val data = JSONObject(body).optJSONArray("data") ?: throw IOException("Respons tanpa field data")
        val out = ArrayList<Forecast>()
        for (i in 0 until data.length()) {
            val groups = data.optJSONObject(i)?.optJSONArray("cuaca") ?: continue
            for (g in 0 until groups.length()) {
                val arr = groups.optJSONArray(g) ?: continue
                for (k in 0 until arr.length()) {
                    val o = arr.optJSONObject(k) ?: continue
                    val at = parseTime(o) ?: continue
                    if (o.isNull("t")) continue
                    out.add(
                        Forecast(
                            at, o.getDouble("t"),
                            if (o.isNull("hu")) -1 else o.optInt("hu", -1),
                            if (o.isNull("weather")) -1 else o.optInt("weather", -1),
                            if (o.isNull("weather_desc")) "" else o.optString("weather_desc", ""),
                            if (o.isNull("ws")) 0.0 else o.optDouble("ws", 0.0),
                            if (o.isNull("wd")) "" else o.optString("wd", "")
                        )
                    )
                }
            }
        }
        if (out.isEmpty()) throw IOException("Tidak ada data prakiraan di respons")
        out.sortBy { it.atMs }
        return out
    }
}

object WeatherText {
    fun label(f: Forecast): String {
        if (f.desc.isNotBlank()) return f.desc
        return when (f.code) {
            0, 1 -> "Cerah"; 2 -> "Cerah Berawan"; 3 -> "Berawan"; 4 -> "Berawan Tebal"
            10 -> "Udara Kabur"; 17 -> "Petir"; 45 -> "Kabut/Asap"
            60, 61 -> "Hujan Ringan"; 63 -> "Hujan Sedang"; 65 -> "Hujan Lebat"
            95, 96, 99 -> "Hujan Petir"
            else -> "Tidak diketahui"
        }
    }

    fun icon(f: Forecast): String {
        val hour = Calendar.getInstance().apply { timeInMillis = f.atMs }.get(Calendar.HOUR_OF_DAY)
        val day = hour in 6..17
        return when (f.code) {
            0, 1 -> if (day) "☀️" else "🌙"
            2 -> if (day) "⛅" else "☁️"
            3, 4 -> "☁️"
            10, 45 -> "🌫️"
            17, 95, 96, 99 -> "⛈️"
            60, 61 -> "🌦️"
            63, 65 -> "🌧️"
            else -> "☁️"
        }
    }

    fun temp(c: Context, f: Forecast): String {
        val fh = WeatherRepository.fahrenheit(c)
        val v = if (fh) f.temp * 9.0 / 5.0 + 32.0 else f.temp
        return "${v.roundToInt()}°${if (fh) "F" else "C"}"
    }
}