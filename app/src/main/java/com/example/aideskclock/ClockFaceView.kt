package com.example.aideskclock

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class ClockFace(val id: String, val title: String) {
    MINIMAL("minimal", "Minimal Clock"),
    MODERN("modern", "Modern Digital"),
    FLIP("flip", "Flip Clock"),
    LED("led", "Retro LED"),
    SEVEN("seven", "Seven Segment"),
    LCD("lcd", "Retro LCD"),
    DOT("dot", "Dot Matrix"),
    PIXEL("pixel", "Pixel Clock"),
    TERMINAL("terminal", "Terminal Clock"),
    SPLIT("split", "Split Clock"),
    VERTICAL("vertical", "Vertical Clock"),
    NEON("neon", "Neon Outline"),
    ANALOG("analog", "Classic Analog"),
    COMPACT("compact", "Compact Clock"),
    DATEINT("dateint", "Date Integrated"),
    DUAL("dual", "Dual Time"),
    BINARY("binary", "Binary Clock"),
    EDITORIAL("editorial", "Editorial Clock");

    companion object {
        fun byId(id: String): ClockFace = values().firstOrNull { it.id == id } ?: MINIMAL
    }
}

class ClockOptions(
    var face: ClockFace = ClockFace.MINIMAL,
    var use24h: Boolean = true,
    var showSeconds: Boolean = true,
    var showDate: Boolean = true,
    var showDay: Boolean = true,
    var size: Int = 90,
    var posX: Int = 50,
    var posY: Int = 50,
    var zone2: String = "UTC"
) {
    fun copy() = ClockOptions(face, use24h, showSeconds, showDate, showDay, size, posX, posY, zone2)
}

private class Tm(
    val h24: Int, val mi: Int, val se: Int,
    val hh: String, val mm: String, val ss: String, val ampm: String,
    val day: String, val date: String, val dayNum: String, val month: String
)

/**
 * Satu View yang menggambar 18 desain jam dengan Canvas. Tidak ada animasi berjalan terus-menerus:
 * view hanya digambar ulang saat setTime() dipanggil (tiap detik atau tiap menit), dan Flip Clock
 * menganimasikan kartu selama ~0,5 detik hanya ketika angka berubah.
 */
class ClockFaceView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var options: ClockOptions = ClockOptions()
        set(v) {
            field = v
            resetFlip()
            invalidate()
        }

    /** Jika diisi, view tampil statis pada waktu ini (dipakai untuk preview). */
    var fixedTime: Long? = null

    private var cPrimary = Color.WHITE
    private var cAccent = Color.CYAN
    private var cMuted = Color.GRAY
    private var cSurface = Color.DKGRAY
    private var cBg = Color.BLACK

    fun setColors(primary: Int, accent: Int, muted: Int, surface: Int, bg: Int) {
        cPrimary = primary; cAccent = accent; cMuted = muted; cSurface = surface; cBg = bg
        invalidate()
    }

    private val density = ctx.resources.displayMetrics.density
    private val locale = Locale("id", "ID")
    private val dayFmt = SimpleDateFormat("EEEE", locale)
    private val dateFmt = SimpleDateFormat("d MMMM yyyy", locale)
    private val monthFmt = SimpleDateFormat("MMMM", locale)
    private val cal = Calendar.getInstance()
    private var now = System.currentTimeMillis()

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val tb = Rect()

    private val tfThin = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val tfLight = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val tfMed = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val tfBold = Typeface.create("sans-serif", Typeface.BOLD)
    private val tfMono = Typeface.MONOSPACE
    private val tfMonoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    private val tfSerif = Typeface.create("serif", Typeface.BOLD)
    private val tfSerifIt = Typeface.create("serif", Typeface.BOLD_ITALIC)

    // ------------------------------------------------------------ flip state

    private val flipPrev = CharArray(4) { ' ' }
    private val flipCur = CharArray(4) { ' ' }
    private val flipChanged = BooleanArray(4)
    private var flipP = 1f
    private val flipAnim: ValueAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 520
        addUpdateListener {
            flipP = it.animatedValue as Float
            invalidate()
        }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                flipChanged.fill(false)
                flipP = 1f
                invalidate()
            }
        })
    }

    private fun resetFlip() {
        if (flipAnim.isRunning) flipAnim.cancel()
        flipCur.fill(' ')
        flipChanged.fill(false)
        flipP = 1f
    }

    fun pause() {
        if (flipAnim.isRunning) flipAnim.cancel()
    }

    override fun onDetachedFromWindow() {
        pause()
        super.onDetachedFromWindow()
    }

    fun setTime(ms: Long) {
        now = ms
        if (options.face == ClockFace.FLIP && fixedTime == null) updateFlip(ms)
        invalidate()
    }

    private fun updateFlip(ms: Long) {
        cal.timeInMillis = ms
        val t = makeTm(cal)
        val s = t.hh + t.mm
        if (flipAnim.isRunning) flipAnim.cancel()
        var any = false
        for (i in 0..3) {
            if (flipCur[i] == ' ') {
                flipCur[i] = s[i]; flipPrev[i] = s[i]
            } else if (flipCur[i] != s[i]) {
                flipPrev[i] = flipCur[i]
                flipCur[i] = s[i]
                flipChanged[i] = true
                any = true
            }
        }
        if (any) {
            if (isAttachedToWindow && windowVisibility == VISIBLE) flipAnim.start() else flipChanged.fill(false)
        }
    }

    // ------------------------------------------------------------ util

    private fun two(n: Int) = if (n < 10) "0$n" else n.toString()

    private fun makeTm(c: Calendar): Tm {
        val h24 = c.get(Calendar.HOUR_OF_DAY)
        val h = if (options.use24h) h24 else (if (h24 % 12 == 0) 12 else h24 % 12)
        val d = Date(c.timeInMillis)
        return Tm(
            h24, c.get(Calendar.MINUTE), c.get(Calendar.SECOND),
            two(h), two(c.get(Calendar.MINUTE)), two(c.get(Calendar.SECOND)),
            if (options.use24h) "" else if (h24 < 12) "AM" else "PM",
            dayFmt.format(d), dateFmt.format(d), c.get(Calendar.DAY_OF_MONTH).toString(), monthFmt.format(d)
        )
    }

    private val hasMeta: Boolean get() = options.showDay || options.showDate

    private fun metaOf(t: Tm): String {
        val o = options
        return if (o.showDay && o.showDate) "${t.day}, ${t.date}" else if (o.showDay) t.day else if (o.showDate) t.date else ""
    }

    private fun al(color: Int, alpha: Int) = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    private fun blend(c1: Int, c2: Int, f: Float): Int {
        val r = (Color.red(c1) * (1 - f) + Color.red(c2) * f).toInt()
        val g = (Color.green(c1) * (1 - f) + Color.green(c2) * f).toInt()
        val b = (Color.blue(c1) * (1 - f) + Color.blue(c2) * f).toInt()
        return Color.rgb(r, g, b)
    }

    private fun P(color: Int, tf: Typeface? = null, style: Paint.Style = Paint.Style.FILL, sw: Float = 0f): Paint {
        p.reset()
        p.isAntiAlias = true
        p.color = color
        p.style = style
        p.strokeWidth = sw
        if (tf != null) p.typeface = tf
        return p
    }

    private fun fitSize(pt: Paint, ref: String, w: Float, h: Float): Float {
        pt.textSize = 100f
        val tw = pt.measureText(ref).coerceAtLeast(1f)
        pt.getTextBounds(ref, 0, ref.length, tb)
        val th = tb.height().toFloat().coerceAtLeast(1f)
        val s = min(w / tw, h / th) * 100f
        pt.textSize = s.coerceAtLeast(1f)
        return pt.textSize
    }

    /** Menggambar teks yang diperkecil agar muat di r. Mengembalikan kotak teks yang tergambar. */
    private fun text(
        c: Canvas, s: String, pt: Paint, r: RectF,
        align: Paint.Align = Paint.Align.CENTER, ref: String = s
    ): RectF {
        if (r.width() < 2f || r.height() < 2f || s.isEmpty()) return RectF(r.left, r.top, r.left, r.top)
        fitSize(pt, ref, r.width(), r.height())
        pt.getTextBounds(ref, 0, ref.length, tb)
        pt.textAlign = align
        val tw = pt.measureText(s)
        val x = when (align) {
            Paint.Align.CENTER -> r.centerX()
            Paint.Align.LEFT -> r.left
            else -> r.right
        }
        val base = r.centerY() - (tb.top + tb.bottom) / 2f
        c.drawText(s, x, base, pt)
        val left = when (align) {
            Paint.Align.CENTER -> x - tw / 2f
            Paint.Align.LEFT -> x
            else -> x - tw
        }
        return RectF(left, base + tb.top, left + tw, base + tb.bottom)
    }

    private fun splitMeta(a: RectF): Pair<RectF, RectF?> {
        if (!hasMeta) return Pair(a, null)
        val mh = a.height() * 0.14f
        val gap = a.height() * 0.04f
        return Pair(
            RectF(a.left, a.top, a.right, a.bottom - mh - gap),
            RectF(a.left, a.bottom - mh, a.right, a.bottom)
        )
    }

    private fun drawMeta(c: Canvas, r: RectF?, t: Tm, color: Int, tf: Typeface, align: Paint.Align = Paint.Align.CENTER) {
        if (r == null) return
        val s = metaOf(t)
        if (s.isEmpty()) return
        val pt = P(color, tf)
        pt.letterSpacing = 0.05f
        text(c, s, pt, r, align)
    }

    private fun sideFrac(t: Tm) = if (options.showSeconds || t.ampm.isNotEmpty()) 0.19f else 0f

    /** Detik (dan AM/PM) kecil di kanan teks jam b. */
    private fun tag(c: Canvas, b: RectF, t: Tm, color: Int, tf: Typeface) {
        val o = options
        val th = b.height()
        if (th <= 2f) return
        val x = b.right + th * 0.07f
        val tw = th * 0.42f
        if (o.showSeconds) {
            text(c, t.ss, P(color, tf), RectF(x, b.bottom - th * 0.30f, x + tw, b.bottom), Paint.Align.LEFT, "88")
        }
        if (t.ampm.isNotEmpty()) {
            val top = b.bottom - th * (if (o.showSeconds) 0.52f else 0.30f)
            val bot = b.bottom - th * (if (o.showSeconds) 0.36f else 0f)
            text(c, t.ampm, P(cMuted, tfMed), RectF(x, top, x + tw, bot), Paint.Align.LEFT, "AM")
        }
    }

    // ------------------------------------------------------------ draw

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w < 10f || h < 10f) return
        val o = options
        cal.timeInMillis = fixedTime ?: now
        val t = makeTm(cal)
        val pad = min(w, h) * 0.04f
        val sw = w - 2 * pad
        val sh = h - 2 * pad
        val s = o.size.coerceIn(60, 100) / 100f
        val aw = sw * s
        val ah = sh * s
        val cx = w / 2f + (o.posX - 50) / 50f * (sw - aw) / 2f
        val cy = h / 2f + (o.posY - 50) / 50f * (sh - ah) / 2f
        val area = RectF(cx - aw / 2f, cy - ah / 2f, cx + aw / 2f, cy + ah / 2f)
        when (o.face) {
            ClockFace.MINIMAL -> minimal(c, area, t)
            ClockFace.MODERN -> modern(c, area, t)
            ClockFace.FLIP -> flip(c, area, t)
            ClockFace.LED -> grid(c, area, t, 1)
            ClockFace.SEVEN -> grid(c, area, t, 0)
            ClockFace.LCD -> grid(c, area, t, 2)
            ClockFace.DOT -> grid(c, area, t, 3)
            ClockFace.PIXEL -> grid(c, area, t, 4)
            ClockFace.TERMINAL -> terminal(c, area, t)
            ClockFace.SPLIT -> split(c, area, t)
            ClockFace.VERTICAL -> vertical(c, area, t)
            ClockFace.NEON -> neon(c, area, t)
            ClockFace.ANALOG -> analog(c, area, t)
            ClockFace.COMPACT -> compact(c, area, t)
            ClockFace.DATEINT -> dateInt(c, area, t)
            ClockFace.DUAL -> dual(c, area, t)
            ClockFace.BINARY -> binary(c, area, t)
            ClockFace.EDITORIAL -> editorial(c, area, t)
        }
    }

    // ------------------------------------------------------------ 1-2: Minimal, Modern

    private fun minimal(c: Canvas, a: RectF, t: Tm) {
        val (m, meta) = splitMeta(a)
        val tr = RectF(m.left, m.top, m.right - m.width() * sideFrac(t), m.bottom)
        val b = text(c, "${t.hh}:${t.mm}", P(cPrimary, tfThin), tr, ref = "88:88")
        tag(c, b, t, cAccent, tfLight)
        drawMeta(c, meta, t, cMuted, tfLight)
    }

    private fun modern(c: Canvas, a: RectF, t: Tm) {
        val o = options
        val topH = if (o.showDay) a.height() * 0.13f else 0f
        val botH = if (o.showDate) a.height() * 0.13f else 0f
        val gap = a.height() * 0.035f
        val mid = RectF(
            a.left, a.top + topH + (if (topH > 0f) gap else 0f),
            a.right, a.bottom - botH - (if (botH > 0f) gap else 0f)
        )
        if (o.showDay) {
            val d = t.day.uppercase()
            val pt = P(cAccent, tfMed)
            pt.letterSpacing = 0.35f
            text(c, d, pt, RectF(a.left, a.top, a.right, a.top + topH))
        }
        val lineH = mid.height() * 0.05f
        val tr = RectF(mid.left, mid.top, mid.right - mid.width() * sideFrac(t), mid.bottom - lineH * 2f)
        val b = text(c, "${t.hh}:${t.mm}", P(cPrimary, tfLight), tr, ref = "88:88")
        tag(c, b, t, cAccent, tfMed)
        val lw = b.width() * 0.25f
        c.drawRoundRect(
            tr.centerX() - lw / 2f, mid.bottom - lineH, tr.centerX() + lw / 2f, mid.bottom,
            lineH, lineH, P(al(cAccent, 200))
        )
        if (o.showDate) {
            val pt = P(cMuted, tfLight)
            pt.letterSpacing = 0.08f
            text(c, t.date, pt, RectF(a.left, a.bottom - botH, a.right, a.bottom))
        }
    }

    // ------------------------------------------------------------ 3: Flip

    private fun cardHalf(c: Canvas, r: RectF, ch: Char, top: Boolean) {
        c.save()
        val mid = r.centerY()
        if (top) c.clipRect(r.left, r.top, r.right, mid) else c.clipRect(r.left, mid, r.right, r.bottom)
        val rad = r.width() * 0.1f
        c.drawRoundRect(r, rad, rad, P(al(cSurface, 140)))
        val pt = P(cPrimary, tfBold)
        text(
            c, ch.toString(), pt,
            RectF(r.left + r.width() * 0.1f, r.top + r.height() * 0.14f, r.right - r.width() * 0.1f, r.bottom - r.height() * 0.14f),
            ref = "8"
        )
        c.restore()
    }

    private fun flip(c: Canvas, a: RectF, t: Tm) {
        val (m, meta) = splitMeta(a)
        val digits = t.hh + t.mm
        val strip = options.showSeconds || t.ampm.isNotEmpty()
        val cwR = 0.78f
        val gIn = 0.06f
        val gC = 0.16f
        val colonW = 0.10f
        val stripU = if (strip) 0.55f else 0f
        val total = 4 * cwR + 2 * gIn + 2 * gC + colonW + stripU
        val ch = min(m.height(), m.width() / total)
        val cw = ch * cwR
        val x0 = m.centerX() - total * ch / 2f
        val y0 = m.centerY() - ch / 2f
        var x = x0
        var last = RectF()
        for (i in 0..3) {
            val r = RectF(x, y0, x + cw, y0 + ch)
            last = r
            val live = fixedTime == null && flipCur[i] != ' '
            val cur = if (live) flipCur[i] else digits[i]
            if (live && flipChanged[i] && flipP < 1f) {
                cardHalf(c, r, cur, true)
                cardHalf(c, r, flipPrev[i], false)
                if (flipP < 0.5f) {
                    c.save(); c.scale(1f, 1f - 2f * flipP, r.centerX(), r.centerY())
                    cardHalf(c, r, flipPrev[i], true)
                    c.restore()
                } else {
                    c.save(); c.scale(1f, 2f * flipP - 1f, r.centerX(), r.centerY())
                    cardHalf(c, r, cur, false)
                    c.restore()
                }
            } else {
                cardHalf(c, r, cur, true)
                cardHalf(c, r, cur, false)
            }
            c.drawRect(r.left, r.centerY() - ch * 0.006f, r.right, r.centerY() + ch * 0.006f, P(cBg))
            x += cw
            x += if (i == 0 || i == 2) ch * gIn else if (i == 1) ch * gC else 0f
            if (i == 1) {
                val d = ch * colonW
                val cx = x + d / 2f
                c.drawRect(cx - d / 2f, y0 + ch * 0.33f - d / 2f, cx + d / 2f, y0 + ch * 0.33f + d / 2f, P(cAccent))
                c.drawRect(cx - d / 2f, y0 + ch * 0.67f - d / 2f, cx + d / 2f, y0 + ch * 0.67f + d / 2f, P(cAccent))
                x += d + ch * gC
            }
        }
        if (strip) tag(c, last, t, cAccent, tfMed)
        drawMeta(c, meta, t, cMuted, tfLight)
    }

    // ------------------------------------------------------------ 4-8: LED, 7-seg, LCD, Dot, Pixel

    private val SEG = intArrayOf(63, 6, 91, 79, 102, 109, 125, 7, 127, 111)
    private val FONT = arrayOf(
        arrayOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
        arrayOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        arrayOf("01110", "10001", "00001", "00010", "00100", "01000", "11111"),
        arrayOf("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
        arrayOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        arrayOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
        arrayOf("00110", "01000", "10000", "11110", "10001", "10001", "01110"),
        arrayOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
        arrayOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        arrayOf("01110", "10001", "10001", "01111", "00001", "00010", "01100")
    )

    private fun bar(c: Canvas, hz: Boolean, from: Float, to: Float, k: Float, t: Float, pt: Paint, round: Boolean) {
        val h = t / 2f
        if (round) {
            if (hz) c.drawRoundRect(from, k - h, to, k + h, h, h, pt) else c.drawRoundRect(k - h, from, k + h, to, h, h, pt)
            return
        }
        path.reset()
        if (hz) {
            path.moveTo(from, k); path.lineTo(from + h, k - h); path.lineTo(to - h, k - h)
            path.lineTo(to, k); path.lineTo(to - h, k + h); path.lineTo(from + h, k + h)
        } else {
            path.moveTo(k, from); path.lineTo(k + h, from + h); path.lineTo(k + h, to - h)
            path.lineTo(k, to); path.lineTo(k - h, to - h); path.lineTo(k - h, from + h)
        }
        path.close()
        c.drawPath(path, pt)
    }

    private fun segBar(c: Canvas, i: Int, xl: Float, xr: Float, yt: Float, ym: Float, yb: Float, gp: Float, t: Float, pt: Paint, round: Boolean) {
        when (i) {
            0 -> bar(c, true, xl + gp, xr - gp, yt, t, pt, round)
            1 -> bar(c, false, yt + gp, ym - gp, xr, t, pt, round)
            2 -> bar(c, false, ym + gp, yb - gp, xr, t, pt, round)
            3 -> bar(c, true, xl + gp, xr - gp, yb, t, pt, round)
            4 -> bar(c, false, ym + gp, yb - gp, xl, t, pt, round)
            5 -> bar(c, false, yt + gp, ym - gp, xl, t, pt, round)
            else -> bar(c, true, xl + gp, xr - gp, ym, t, pt, round)
        }
    }

    private fun seg7(c: Canvas, d: Int, x: Float, y: Float, w: Float, h: Float, on: Int, off: Int, round: Boolean, glow: Boolean) {
        val t = w * (if (round) 0.23f else 0.18f)
        val hh = t / 2f
        val gp = t * 0.14f
        val xl = x + hh
        val xr = x + w - hh
        val yt = y + hh
        val ym = y + h / 2f
        val yb = y + h - hh
        val mask = SEG[d.coerceIn(0, 9)]
        for (i in 0 until 7) {
            val lit = (mask and (1 shl i)) != 0
            if (!lit && off == 0) continue
            if (glow && lit) segBar(c, i, xl, xr, yt, ym, yb, gp, t * 1.8f, P(al(on, 55)), round)
            segBar(c, i, xl, xr, yt, ym, yb, gp, t, P(if (lit) on else off), round)
        }
    }

    private fun dotCell(c: Canvas, d: Int, x: Float, y: Float, w: Float, h: Float, square: Boolean, on: Int, off: Int) {
        val pw = w / 5f
        val ph = h / 7f
        val rows = FONT[d.coerceIn(0, 9)]
        for (r in 0 until 7) {
            for (col in 0 until 5) {
                val lit = rows[r][col] == '1'
                if (!lit && off == 0) continue
                val cx = x + (col + 0.5f) * pw
                val cy = y + (r + 0.5f) * ph
                val pt = P(if (lit) on else off)
                if (square) {
                    val s = min(pw, ph) * 0.45f
                    c.drawRect(cx - s, cy - s, cx + s, cy + s, pt)
                } else {
                    c.drawCircle(cx, cy, min(pw, ph) * 0.38f, pt)
                }
            }
        }
    }

    private fun gcell(c: Canvas, kind: Int, ch: Char, x: Float, y: Float, w: Float, h: Float, on: Int, off: Int) {
        if (ch == ':') {
            val d = if (kind >= 3) min(w, h / 7f) * 0.8f else w * 0.6f
            val cx = x + w / 2f
            for (f in floatArrayOf(0.33f, 0.67f)) {
                val cy = y + h * f
                val pt = P(on)
                if (kind == 3 || kind == 1) c.drawCircle(cx, cy, d / 2f, pt)
                else c.drawRect(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f, pt)
            }
            return
        }
        val d = ch - '0'
        when (kind) {
            0 -> seg7(c, d, x, y, w, h, on, off, false, false)
            1 -> seg7(c, d, x, y, w, h, on, off, true, true)
            2 -> seg7(c, d, x, y, w, h, on, off, false, false)
            3 -> dotCell(c, d, x, y, w, h, false, on, off)
            else -> {
                val sh = h * 0.025f
                dotCell(c, d, x + sh, y + sh, w, h, true, al(Color.BLACK, 140), 0)
                dotCell(c, d, x, y, w, h, true, on, 0)
            }
        }
    }

    /** kind: 0 Seven Segment, 1 Retro LED, 2 Retro LCD, 3 Dot Matrix, 4 Pixel. */
    private fun grid(c: Canvas, a0: RectF, t: Tm, kind: Int) {
        val (m, meta) = splitMeta(a0)
        val o = options
        val aspect = if (kind >= 3) 5f / 7f else 0.58f
        val g = aspect * 0.26f
        val colon = aspect * 0.30f
        val sS = 0.40f
        val sw = aspect * sS
        val strip = o.showSeconds || t.ampm.isNotEmpty()
        val stripW = if (strip) g * 1.5f + 2 * sw + g * 0.4f else 0f
        val total = 4 * aspect + colon + 4 * g + stripW
        val pad = if (kind == 2) 0.16f else 0f
        val s = min(m.width() / (total + 2 * pad), m.height() / (1f + 2 * pad))
        val x0 = m.centerX() - total * s / 2f
        val y0 = m.centerY() - s / 2f

        val ink = blend(cBg, Color.BLACK, 0.35f)
        val on: Int
        val off: Int
        val secOn: Int
        when (kind) {
            0 -> { on = cPrimary; off = al(cPrimary, 26); secOn = cAccent }
            1 -> { on = cAccent; off = al(cAccent, 30); secOn = cPrimary }
            2 -> { on = ink; off = al(ink, 30); secOn = ink }
            3 -> { on = cAccent; off = al(cPrimary, 24); secOn = cPrimary }
            else -> { on = cPrimary; off = 0; secOn = cAccent }
        }
        if (kind == 2) {
            val panel = blend(cAccent, Color.WHITE, 0.72f)
            c.drawRoundRect(
                x0 - pad * s, y0 - pad * s, x0 + (total + pad) * s, y0 + (1f + pad) * s,
                s * 0.1f, s * 0.1f, P(panel)
            )
        }
        val skew = kind == 0
        if (skew) {
            c.save()
            c.translate(0f, y0 + s / 2f)
            c.skew(-0.12f, 0f)
            c.translate(0f, -(y0 + s / 2f))
        }
        var x = x0
        val seq = charArrayOf(t.hh[0], t.hh[1], ':', t.mm[0], t.mm[1])
        for (i in seq.indices) {
            val wUnit = if (seq[i] == ':') colon else aspect
            gcell(c, kind, seq[i], x, y0, wUnit * s, s, on, off)
            x += (wUnit + g) * s
        }
        if (strip) {
            x += g * 0.5f * s
            val sy = y0 + s * (1f - sS)
            if (o.showSeconds) {
                gcell(c, kind, t.ss[0], x, sy, sw * s, sS * s, secOn, off)
                gcell(c, kind, t.ss[1], x + (sw + g * 0.4f) * s, sy, sw * s, sS * s, secOn, off)
            }
            if (t.ampm.isNotEmpty()) {
                val top = if (o.showSeconds) sy - 0.22f * s else y0 + s * 0.74f
                val bot = if (o.showSeconds) sy - 0.04f * s else y0 + s
                text(c, t.ampm, P(if (kind == 2) ink else cMuted, tfMed), RectF(x, top, x + (2 * sw + g * 0.4f) * s, bot), Paint.Align.LEFT, "AM")
            }
        }
        if (skew) c.restore()
        drawMeta(c, meta, t, if (kind == 2) cMuted else cMuted, if (kind >= 3) tfMono else tfLight)
    }

    // ------------------------------------------------------------ 9: Terminal

    private fun terminal(c: Canvas, a: RectF, t: Tm) {
        val rad = min(a.width(), a.height()) * 0.05f
        c.drawRoundRect(a, rad, rad, P(al(cSurface, 90)))
        c.drawRoundRect(a, rad, rad, P(al(cAccent, 130), null, Paint.Style.STROKE, 1.5f * density))
        val ip = RectF(
            a.left + a.width() * 0.04f, a.top + a.height() * 0.07f,
            a.right - a.width() * 0.04f, a.bottom - a.height() * 0.07f
        )
        val hg = ip.height()
        val l1 = RectF(ip.left, ip.top, ip.right, ip.top + hg * 0.12f)
        val l2 = RectF(ip.left, l1.bottom + hg * 0.03f, ip.right, l1.bottom + hg * 0.03f + hg * 0.46f)
        val l3 = RectF(ip.left, l2.bottom + hg * 0.03f, ip.right, l2.bottom + hg * 0.03f + hg * 0.12f)
        val l4 = RectF(ip.left, ip.bottom - hg * 0.12f, ip.right, ip.bottom)
        text(c, "guest@deskclock:~\$ date", P(cAccent, tfMono), l1, Paint.Align.LEFT)
        var ts = "${t.hh}:${t.mm}"
        if (options.showSeconds) ts += ":${t.ss}"
        if (t.ampm.isNotEmpty()) ts += " ${t.ampm}"
        text(c, ts, P(cPrimary, tfMonoBold), l2, Paint.Align.LEFT)
        val meta = metaOf(t)
        if (meta.isNotEmpty()) text(c, meta, P(cMuted, tfMono), l3, Paint.Align.LEFT)
        text(c, "guest@deskclock:~\$ \u2588", P(cAccent, tfMono), l4, Paint.Align.LEFT)
    }

    // ------------------------------------------------------------ 10: Split

    private fun split(c: Canvas, a: RectF, t: Tm) {
        val (m, meta) = splitMeta(a)
        val labelH = m.height() * 0.13f
        val gx = m.width() * 0.035f
        val left = RectF(m.left, m.top, m.centerX() - gx, m.bottom - labelH)
        val right = RectF(m.centerX() + gx, m.top, m.right, m.bottom - labelH)
        text(c, t.hh, P(cPrimary, tfBold), left, ref = "88")
        text(c, t.mm, P(cAccent, tfLight), right, ref = "88")
        val ly = P(al(cAccent, 170), null, Paint.Style.STROKE, 3f * density)
        c.drawLine(m.centerX(), m.top + m.height() * 0.1f, m.centerX(), m.bottom - labelH - m.height() * 0.05f, ly)
        val lp = P(cMuted, tfMed)
        lp.letterSpacing = 0.3f
        text(c, "JAM", lp, RectF(m.left, m.bottom - labelH, m.centerX() - m.width() * 0.07f, m.bottom))
        val lp2 = P(cMuted, tfMed)
        lp2.letterSpacing = 0.3f
        text(c, "MENIT", lp2, RectF(m.centerX() + m.width() * 0.07f, m.bottom - labelH, m.right, m.bottom))
        if (options.showSeconds) {
            text(c, t.ss, P(cAccent, tfMed), RectF(m.centerX() - m.width() * 0.05f, m.bottom - labelH, m.centerX() + m.width() * 0.05f, m.bottom), ref = "88")
        }
        drawMeta(c, meta, t, cMuted, tfLight)
    }

    // ------------------------------------------------------------ 11: Vertical

    private fun vertical(c: Canvas, a: RectF, t: Tm) {
        val o = options
        val lw = a.width() * 0.48f
        val gap = a.height() * 0.03f
        val half = (a.height() - gap) / 2f
        text(c, t.hh, P(cPrimary, tfBold), RectF(a.left, a.top, a.left + lw, a.top + half), ref = "88")
        text(c, t.mm, P(cAccent, tfLight), RectF(a.left, a.bottom - half, a.left + lw, a.bottom), ref = "88")
        val rx = a.left + lw + a.width() * 0.06f
        val col = RectF(rx, a.top, a.right, a.bottom)
        val h = col.height()
        var y = col.top + h * 0.05f
        if (o.showSeconds) {
            text(c, t.ss, P(cAccent, tfMed), RectF(col.left, y, col.right, y + h * 0.30f), Paint.Align.LEFT, "88")
            y += h * 0.34f
        }
        if (t.ampm.isNotEmpty()) {
            text(c, t.ampm, P(cMuted, tfMed), RectF(col.left, y, col.right, y + h * 0.09f), Paint.Align.LEFT, "AM")
            y += h * 0.12f
        }
        if (o.showDay) {
            val pt = P(cPrimary, tfMed)
            pt.letterSpacing = 0.1f
            text(c, t.day, pt, RectF(col.left, y, col.right, y + h * 0.10f), Paint.Align.LEFT)
            y += h * 0.13f
        }
        if (o.showDate) {
            text(c, t.date, P(cMuted, tfLight), RectF(col.left, y, col.right, y + h * 0.09f), Paint.Align.LEFT)
        }
    }

    // ------------------------------------------------------------ 12: Neon

    private fun neon(c: Canvas, a: RectF, t: Tm) {
        val (m, meta) = splitMeta(a)
        val tr = RectF(m.left, m.top, m.right - m.width() * sideFrac(t), m.bottom)
        val s = "${t.hh}:${t.mm}"
        val pt = P(al(cAccent, 70), tfBold, Paint.Style.STROKE, 1f)
        pt.strokeJoin = Paint.Join.ROUND
        val sz = fitSize(pt, "88:88", tr.width() * 0.96f, tr.height() * 0.96f)
        pt.strokeWidth = sz * 0.10f
        text(c, s, pt, tr, ref = "88:88")
        pt.strokeWidth = sz * 0.035f
        pt.color = cAccent
        val b = text(c, s, pt, tr, ref = "88:88")
        tag(c, b, t, cAccent, tfMed)
        val mp = P(cAccent, tfLight)
        mp.letterSpacing = 0.08f
        if (meta != null && metaOf(t).isNotEmpty()) text(c, metaOf(t), mp, meta)
    }

    // ------------------------------------------------------------ 13: Analog

    private fun hand(c: Canvas, cx: Float, cy: Float, deg: Float, len: Float, tail: Float, wd: Float, color: Int) {
        val rad = Math.toRadians((deg - 90f).toDouble())
        val dx = cos(rad).toFloat()
        val dy = sin(rad).toFloat()
        val pt = P(color, null, Paint.Style.STROKE, wd)
        pt.strokeCap = Paint.Cap.ROUND
        c.drawLine(cx - dx * tail, cy - dy * tail, cx + dx * len, cy + dy * len, pt)
    }

    private fun analog(c: Canvas, a: RectF, t: Tm) {
        val o = options
        val showText = hasMeta || t.ampm.isNotEmpty()
        val face = if (showText) RectF(a.left, a.top, a.left + a.width() * 0.55f, a.bottom) else a
        val r = min(face.width(), face.height()) / 2f * 0.96f
        val cx = face.centerX()
        val cy = face.centerY()
        c.drawCircle(cx, cy, r, P(al(cSurface, 90)))
        c.drawCircle(cx, cy, r, P(al(cAccent, 150), null, Paint.Style.STROKE, r * 0.03f))
        for (i in 0 until 60) {
            val rad = Math.toRadians(i * 6.0 - 90.0)
            val major = i % 5 == 0
            val r1 = r * (if (major) 0.80f else 0.89f)
            val r2 = r * 0.95f
            val pt = P(if (major) cPrimary else cMuted, null, Paint.Style.STROKE, r * (if (major) 0.03f else 0.012f))
            c.drawLine(
                cx + cos(rad).toFloat() * r1, cy + sin(rad).toFloat() * r1,
                cx + cos(rad).toFloat() * r2, cy + sin(rad).toFloat() * r2, pt
            )
        }
        val nr = r * 0.62f
        val ns = r * 0.17f
        val np = P(cMuted, tfMed)
        for ((i, s) in arrayOf("12", "3", "6", "9").withIndex()) {
            val ang = Math.toRadians(i * 90.0 - 90.0)
            text(c, s, np, RectF(
                cx + cos(ang).toFloat() * nr - ns, cy + sin(ang).toFloat() * nr - ns * 0.75f,
                cx + cos(ang).toFloat() * nr + ns, cy + sin(ang).toFloat() * nr + ns * 0.75f
            ), ref = "88")
        }
        val hDeg = ((t.h24 % 12) + t.mi / 60f) * 30f
        val mDeg = (t.mi + (if (o.showSeconds) t.se / 60f else 0f)) * 6f
        hand(c, cx, cy, hDeg, r * 0.50f, r * 0.08f, r * 0.065f, cPrimary)
        hand(c, cx, cy, mDeg, r * 0.75f, r * 0.10f, r * 0.04f, cPrimary)
        if (o.showSeconds) hand(c, cx, cy, t.se * 6f, r * 0.85f, r * 0.14f, r * 0.016f, cAccent)
        c.drawCircle(cx, cy, r * 0.045f, P(cAccent))
        if (showText) {
            val tc = RectF(face.right + a.width() * 0.04f, a.top, a.right, a.bottom)
            val h = a.height()
            val my = a.centerY()
            if (o.showDay) {
                val pt = P(cAccent, tfMed)
                pt.letterSpacing = 0.1f
                text(c, t.day, pt, RectF(tc.left, my - h * 0.22f, tc.right, my - h * 0.06f), Paint.Align.LEFT)
            }
            if (o.showDate) text(c, t.date, P(cPrimary, tfLight), RectF(tc.left, my + h * 0.04f, tc.right, my + h * 0.17f), Paint.Align.LEFT)
            if (t.ampm.isNotEmpty()) text(c, t.ampm, P(cMuted, tfMed), RectF(tc.left, my + h * 0.22f, tc.left + tc.width() * 0.3f, my + h * 0.32f), Paint.Align.LEFT, "AM")
        }
    }

    // ------------------------------------------------------------ 14: Compact

    private fun compact(c: Canvas, a: RectF, t: Tm) {
        val cw = a.width() * 0.62f
        val ch = a.height() * 0.58f
        val r = RectF(a.centerX() - cw / 2f, a.centerY() - ch / 2f, a.centerX() + cw / 2f, a.centerY() + ch / 2f)
        val rad = ch * 0.18f
        c.drawRoundRect(r, rad, rad, P(al(cSurface, 90)))
        c.drawRoundRect(r, rad, rad, P(al(cAccent, 140), null, Paint.Style.STROKE, 1.5f * density))
        val inner = RectF(r.left + cw * 0.06f, r.top + ch * 0.10f, r.right - cw * 0.06f, r.bottom - ch * 0.10f)
        val (m, meta) = splitMeta(inner)
        val tr = RectF(m.left, m.top, m.right - m.width() * sideFrac(t), m.bottom)
        val b = text(c, "${t.hh}:${t.mm}", P(cPrimary, tfMed), tr, ref = "88:88")
        tag(c, b, t, cAccent, tfMed)
        drawMeta(c, meta, t, cMuted, tfLight)
    }

    // ------------------------------------------------------------ 15: Date Integrated

    private fun dateInt(c: Canvas, a: RectF, t: Tm) {
        val o = options
        val left = o.showDate || o.showDay
        val lw = if (left) a.width() * 0.30f else 0f
        if (left) {
            val h = a.height()
            var y = a.top + h * 0.12f
            if (o.showDate) {
                text(c, t.dayNum, P(cAccent, tfBold), RectF(a.left, y, a.left + lw, y + h * 0.42f), ref = "88")
                y += h * 0.46f
                val mp = P(cMuted, tfMed)
                mp.letterSpacing = 0.2f
                text(c, t.month.uppercase(), mp, RectF(a.left, y, a.left + lw, y + h * 0.11f))
                y += h * 0.15f
            } else y += h * 0.2f
            if (o.showDay) text(c, t.day, P(cPrimary, tfMed), RectF(a.left, y, a.left + lw, y + h * 0.13f))
            val lp = P(al(cAccent, 170), null, Paint.Style.STROKE, 2.5f * density)
            c.drawLine(a.left + lw + a.width() * 0.02f, a.top + h * 0.12f, a.left + lw + a.width() * 0.02f, a.bottom - h * 0.12f, lp)
        }
        val tr0 = RectF(a.left + lw + a.width() * 0.05f, a.top, a.right, a.bottom)
        val tr = RectF(tr0.left, tr0.top, tr0.right - tr0.width() * sideFrac(t), tr0.bottom)
        val b = text(c, "${t.hh}:${t.mm}", P(cPrimary, tfLight), tr, ref = "88:88")
        tag(c, b, t, cAccent, tfMed)
    }

    // ------------------------------------------------------------ 16: Dual time

    private fun dual(c: Canvas, a: RectF, t: Tm) {
        val o = options
        val (m, meta) = splitMeta(a)
        val c2 = Calendar.getInstance(TimeZone.getTimeZone(o.zone2))
        c2.timeInMillis = cal.timeInMillis
        val h24 = c2.get(Calendar.HOUR_OF_DAY)
        val h = if (o.use24h) h24 else (if (h24 % 12 == 0) 12 else h24 % 12)
        val t2 = "${two(h)}:${two(c2.get(Calendar.MINUTE))}"
        val half = m.width() / 2f
        val gx = m.width() * 0.03f
        val labH = m.height() * 0.14f
        val l = RectF(m.left, m.top, m.left + half - gx, m.bottom)
        val r = RectF(m.left + half + gx, m.top, m.right, m.bottom)
        val lp = P(cMuted, tfMed)
        lp.letterSpacing = 0.25f
        text(c, "LOKAL", lp, RectF(l.left, l.top, l.right, l.top + labH))
        val lp2 = P(cAccent, tfMed)
        lp2.letterSpacing = 0.25f
        text(c, ClockPrefs.zoneLabel(o.zone2).uppercase(), lp2, RectF(r.left, r.top, r.right, r.top + labH))
        val tl = RectF(l.left, l.top + labH * 1.3f, l.right, l.bottom - (if (o.showSeconds) labH * 1.2f else 0f))
        text(c, "${t.hh}:${t.mm}", P(cPrimary, tfLight), tl, ref = "88:88")
        text(c, t2, P(cAccent, tfLight), RectF(r.left, r.top + labH * 1.3f, r.right, r.bottom - (if (o.showSeconds) labH * 1.2f else 0f)), ref = "88:88")
        if (o.showSeconds) text(c, t.ss, P(cMuted, tfLight), RectF(l.left, l.bottom - labH, l.right, l.bottom), ref = "88")
        c.drawLine(m.centerX(), m.top + labH, m.centerX(), m.bottom - labH * 0.3f, P(al(cMuted, 120), null, Paint.Style.STROKE, 1.5f * density))
        drawMeta(c, meta, t, cMuted, tfLight)
    }

    // ------------------------------------------------------------ 17: Binary

    private fun binary(c: Canvas, a: RectF, t: Tm) {
        val (m, meta) = splitMeta(a)
        val o = options
        val digits = ArrayList<Char>()
        digits.add(t.hh[0]); digits.add(t.hh[1]); digits.add(t.mm[0]); digits.add(t.mm[1])
        if (o.showSeconds) { digits.add(t.ss[0]); digits.add(t.ss[1]) }
        val n = digits.size
        val groupGap = 0.7f
        val groups = n / 2
        val totalW = n + (groups - 1) * groupGap
        val u = min(m.width() / totalW, m.height() / 5.2f)
        val x0 = m.centerX() - totalW * u / 2f
        val y0 = m.centerY() - 2.6f * u
        for (i in 0 until n) {
            val v = digits[i] - '0'
            val cx = x0 + (i + (i / 2) * groupGap) * u + u / 2f
            for (row in 0..3) {
                val lit = ((v shr (3 - row)) and 1) == 1
                val cy = y0 + row * u + u / 2f
                c.drawCircle(cx, cy, u * 0.34f, P(if (lit) cAccent else al(cPrimary, 28)))
            }
            text(c, digits[i].toString(), P(cMuted, tfMono), RectF(cx - u * 0.3f, y0 + 4.1f * u, cx + u * 0.3f, y0 + 5.0f * u), ref = "8")
        }
        drawMeta(c, meta, t, cMuted, tfLight)
    }

    // ------------------------------------------------------------ 18: Editorial

    private fun editorial(c: Canvas, a: RectF, t: Tm) {
        val o = options
        val lw = a.width() * 0.52f
        text(c, t.hh, P(cPrimary, tfSerif), RectF(a.left, a.top, a.left + lw, a.bottom), Paint.Align.LEFT, "88")
        val rx = a.left + lw + a.width() * 0.04f
        val h = a.height()
        text(c, t.mm, P(cAccent, tfSerifIt), RectF(rx, a.top, a.right, a.top + h * 0.56f), Paint.Align.LEFT, "88")
        val ly = a.top + h * 0.62f
        c.drawRect(rx, ly, rx + (a.right - rx) * 0.5f, ly + 2.5f * density, P(al(cAccent, 200)))
        var y = ly + h * 0.06f
        if (o.showDay) {
            val pt = P(cPrimary, tfMed)
            pt.letterSpacing = 0.25f
            text(c, t.day.uppercase(), pt, RectF(rx, y, a.right, y + h * 0.09f), Paint.Align.LEFT)
            y += h * 0.12f
        }
        if (o.showDate) {
            val pt = P(cMuted, tfLight)
            pt.letterSpacing = 0.1f
            text(c, t.date, pt, RectF(rx, y, a.right, y + h * 0.08f), Paint.Align.LEFT)
            y += h * 0.11f
        }
        if (o.showSeconds || t.ampm.isNotEmpty()) {
            val s = (if (o.showSeconds) ":${t.ss}" else "") + (if (t.ampm.isNotEmpty()) " ${t.ampm}" else "")
            text(c, s, P(cMuted, tfMono), RectF(rx, a.bottom - h * 0.09f, a.right, a.bottom), Paint.Align.LEFT)
        }
    }
}