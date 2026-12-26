package com.example.aideskclock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class VisualizerView @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null
) : View(ctx, attrs) {

    var options: VisualizerOptions = VisualizerOptions()
        set(v) {
            field = v
            invalidate()
        }

    var isPlaying: Boolean = false
        set(v) {
            field = v
            invalidate()
        }

    /** Digunakan untuk card preview statis/animasi ringan di dialog galeri. */
    var fixedPreview: Boolean = false

    // Warna dari ThemeManager / ThemeColors
    private var cPrimary = Color.WHITE
    private var cAccent = Color.CYAN
    private var cAccentDeep = Color.BLUE
    private var cMuted = Color.GRAY
    private var cSurface = Color.DKGRAY
    private var cBg = Color.BLACK

    fun setColors(primary: Int, accent: Int, accentDeep: Int, muted: Int, surface: Int, bg: Int) {
        cPrimary = primary
        cAccent = accent
        cAccentDeep = accentDeep
        cMuted = muted
        cSurface = surface
        cBg = bg
        invalidate()
    }

    private val density = ctx.resources.displayMetrics.density
    private val random = Random(42)

    private val pPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rectF = RectF()

    // State Animasi Sintetis
    private var animTime = 0f
    private var reelAngle = 0f
    private var lastDrawTime = System.currentTimeMillis()

    // Peak bars untuk Equalizer & Pixel
    private val numBars = 16
    private val barValues = FloatArray(numBars)
    private val barPeaks = FloatArray(numBars)

    // Starfield untuk Space
    private class Star(var x: Float, var y: Float, var size: Float, var speed: Float, var alpha: Int)
    private val stars = Array(32) {
        Star(
            random.nextFloat(),
            random.nextFloat(),
            1f + random.nextFloat() * 2.5f,
            0.05f + random.nextFloat() * 0.15f,
            80 + random.nextInt(170)
        )
    }

    // Partikel untuk Futuristic
    private class Particle(var angle: Float, var radiusRatio: Float, var speed: Float, var size: Float)
    private val particles = Array(20) {
        Particle(
            random.nextFloat() * 360f,
            0.2f + random.nextFloat() * 0.7f,
            0.5f + random.nextFloat() * 1.5f,
            2f + random.nextFloat() * 3f
        )
    }

    private val tfMono = Typeface.MONOSPACE
    private val tfBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w < 10f || h < 10f) return

        val now = System.currentTimeMillis()
        val dt = ((now - lastDrawTime) / 1000f).coerceIn(0.001f, 0.1f)
        lastDrawTime = now

        val playingNow = isPlaying || fixedPreview

        // Frame Throttling untuk Battery Saver (30 FPS)
        if (options.batterySaver && dt < 0.03f && !fixedPreview) {
            postInvalidateDelayed(33)
        }

        // Kecepatan & Sensitivitas
        val spd = (options.speed.coerceIn(1, 100) / 50f)
        val sens = (options.sensitivity.coerceIn(1, 100) / 50f)

        if (playingNow) {
            animTime += dt * spd * 3.5f
            reelAngle = (reelAngle + dt * spd * 180f) % 360f
        } else {
            animTime += dt * 0.5f
            reelAngle = (reelAngle + dt * 15f) % 360f
        }

        // Tentukan skema warna aktif
        val accent = when (options.colorMode) {
            ColorMode.FIXED -> Color.parseColor("#22D3EE")
            ColorMode.RANDOM -> {
                val hue = ((animTime * 20f) % 360f)
                Color.HSVToColor(floatArrayOf(hue, 0.85f, 0.95f))
            }
            else -> cAccent
        }

        val accentDeep = when (options.colorMode) {
            ColorMode.FIXED -> Color.parseColor("#0891B2")
            ColorMode.RANDOM -> blend(accent, Color.BLACK, 0.4f)
            else -> cAccentDeep
        }

        when (options.theme) {
            VisualizerTheme.RETRO -> drawRetro(canvas, w, h, playingNow, sens, accent, accentDeep)
            VisualizerTheme.WAVE -> drawWave(canvas, w, h, playingNow, sens, accent)
            VisualizerTheme.PIXEL -> drawPixel(canvas, w, h, playingNow, sens, accent, accentDeep)
            VisualizerTheme.ARCADE -> drawArcade(canvas, w, h, playingNow, sens, accent, accentDeep)
            VisualizerTheme.FUTURISTIC -> drawFuturistic(canvas, w, h, playingNow, sens, accent, accentDeep)
            VisualizerTheme.EQUALIZER -> drawEqualizer(canvas, w, h, playingNow, sens, accent, accentDeep)
            VisualizerTheme.LIQUID -> drawLiquid(canvas, w, h, playingNow, sens, accent, accentDeep)
            VisualizerTheme.SPACE -> drawSpace(canvas, w, h, playingNow, sens, accent, accentDeep)
        }

        if (playingNow || options.theme == VisualizerTheme.RETRO || options.theme == VisualizerTheme.SPACE) {
            postInvalidateOnAnimation()
        }
    }

    // ------------------------------------------------------------ 1. RETRO (Cassette Player)

    private fun drawRetro(c: Canvas, w: Float, h: Float, playing: Boolean, sens: Float, accent: Int, deep: Int) {
        val pad = min(w, h) * 0.05f
        val cw = w - 2 * pad
        val ch = h - 2 * pad
        val r = RectF(pad, pad, pad + cw, pad + ch)

        // Badan kaset
        pPaint.reset()
        pPaint.isAntiAlias = true
        pPaint.color = cSurface
        pPaint.style = Paint.Style.FILL
        c.drawRoundRect(r, 16f * density, 16f * density, pPaint)

        pPaint.style = Paint.Style.STROKE
        pPaint.strokeWidth = 2f * density
        pPaint.color = blend(cSurface, Color.WHITE, 0.15f)
        c.drawRoundRect(r, 16f * density, 16f * density, pPaint)

        // Jendela kaset tengah
        val winW = cw * 0.72f
        val winH = ch * 0.48f
        val winR = RectF(r.centerX() - winW / 2f, r.centerY() - winH / 2f, r.centerX() + winW / 2f, r.centerY() + winH / 2f)

        pPaint.style = Paint.Style.FILL
        pPaint.color = blend(cBg, Color.BLACK, 0.4f)
        c.drawRoundRect(winR, 10f * density, 10f * density, pPaint)

        // Roda pita kiri dan kanan
        val reelR = min(winW * 0.22f, winH * 0.38f)
        val reelLeftX = winR.left + winW * 0.28f
        val reelRightX = winR.right - winW * 0.28f
        val reelY = winR.centerY()

        // Pita menghubungkan dua roda
        pPaint.style = Paint.Style.STROKE
        pPaint.strokeWidth = reelR * 0.35f
        pPaint.color = blend(accent, Color.BLACK, 0.6f)
        c.drawLine(reelLeftX, reelY - reelR * 0.8f, reelRightX, reelY - reelR * 0.8f, pPaint)

        // Roda Kiri
        drawReel(c, reelLeftX, reelY, reelR, reelAngle, accent)
        // Roda Kanan
        drawReel(c, reelRightX, reelY, reelR, reelAngle, accent)

        // Indikator VU Meter Jarum Analog di bawah
        val vuW = cw * 0.45f
        val vuH = ch * 0.22f
        val vuR = RectF(r.centerX() - vuW / 2f, r.bottom - vuH - ch * 0.08f, r.centerX() + vuW / 2f, r.bottom - ch * 0.08f)

        pPaint.style = Paint.Style.FILL
        pPaint.color = Color.parseColor("#15100A")
        c.drawRoundRect(vuR, 6f * density, 6f * density, pPaint)

        pPaint.style = Paint.Style.STROKE
        pPaint.strokeWidth = 1f * density
        pPaint.color = accent
        c.drawRoundRect(vuR, 6f * density, 6f * density, pPaint)

        // Jarum VU Meter
        val amp = if (playing) (0.3f + 0.6f * abs(sin(animTime * 3f))) * sens else 0.05f
        val deg = -45f + amp * 90f
        val rad = Math.toRadians((deg - 90f).toDouble())
        val needleLen = vuH * 0.85f
        val nX = vuR.centerX() + cos(rad).toFloat() * needleLen
        val nY = vuR.bottom - 4f * density + sin(rad).toFloat() * needleLen

        pPaint.style = Paint.Style.STROKE
        pPaint.strokeWidth = 2f * density
        pPaint.color = if (amp > 0.75f) Color.RED else accent
        c.drawLine(vuR.centerX(), vuR.bottom - 4f * density, nX, nY, pPaint)

        // Teks RETRO
        pPaint.style = Paint.Style.FILL
        pPaint.color = cMuted
        pPaint.textSize = 9f * density
        pPaint.typeface = tfMono
        pPaint.textAlign = Paint.Align.CENTER
        c.drawText("STEREO CASSETTE · TAPE A", r.centerX(), r.top + ch * 0.14f, pPaint)
    }

    private fun drawReel(c: Canvas, cx: Float, cy: Float, r: Float, angle: Float, color: Int) {
        pPaint.reset()
        pPaint.isAntiAlias = true
        pPaint.style = Paint.Style.FILL
        pPaint.color = blend(cSurface, Color.WHITE, 0.2f)
        c.drawCircle(cx, cy, r, pPaint)

        pPaint.style = Paint.Style.STROKE
        pPaint.strokeWidth = 2f * density
        pPaint.color = color
        c.drawCircle(cx, cy, r, pPaint)

        // Gigi roda berputar (3 gerigi)
        pPaint.style = Paint.Style.FILL
        pPaint.color = color
        for (i in 0..2) {
            val a = Math.toRadians((angle + i * 120.0))
            val gx = cx + cos(a).toFloat() * (r * 0.55f)
            val gy = cy + sin(a).toFloat() * (r * 0.55f)
            c.drawCircle(gx, gy, r * 0.18f, pPaint)
        }
        c.drawCircle(cx, cy, r * 0.25f, pPaint)
    }

    // ------------------------------------------------------------ 2. WAVE (Neon Wave)

    private fun drawWave(c: Canvas, w: Float, h: Float, playing: Boolean, sens: Float, accent: Int) {
        val midY = h * 0.55f
        val waveH = h * 0.28f * (if (playing) sens else 0.15f)

        for (layer in 0..2) {
            path.reset()
            val alpha = 255 - layer * 70
            val speedMult = 1f + layer * 0.4f
            val phase = animTime * speedMult + layer * 1.5f

            pPaint.reset()
            pPaint.isAntiAlias = true
            pPaint.style = Paint.Style.STROKE
            pPaint.strokeWidth = (4f - layer * 0.8f) * density
            pPaint.color = Color.argb(alpha, Color.red(accent), Color.green(accent), Color.blue(accent))

            val steps = 40
            val dx = w / steps
            for (i in 0..steps) {
                val x = i * dx
                val normX = i.toFloat() / steps
                val envelope = sin(normX * Math.PI).toFloat() // melengkung di tengah
                val y = midY + sin(phase + normX * 4f * Math.PI).toFloat() * waveH * envelope
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            c.drawPath(path, pPaint)
        }
    }

    // ------------------------------------------------------------ 3. PIXEL (8-Bit Equalizer)

    private fun drawPixel(c: Canvas, w: Float, h: Float, playing: Boolean, sens: Float, accent: Int, deep: Int) {
        val cols = 12
        val rows = 10
        val padX = w * 0.08f
        val bw = (w - 2 * padX) / cols
        val bh = (h * 0.65f) / rows
        val startY = h * 0.78f

        pPaint.reset()
        pPaint.isAntiAlias = true

        for (col in 0 until cols) {
            val targetHeight = if (playing) {
                val norm = abs(sin(animTime * 2f + col * 0.6f) + cos(animTime * 1.2f + col * 0.3f)) / 2f
                (norm * sens * (rows - 1)).toInt().coerceIn(1, rows)
            } else {
                (col % 3) + 1
            }

            val x = padX + col * bw + 2f * density
            val blockW = bw - 4f * density

            for (r in 0 until rows) {
                val y = startY - r * bh - bh + 2f * density
                val blockH = bh - 4f * density
                val lit = r < targetHeight

                pPaint.style = Paint.Style.FILL
                val colColor = when {
                    !lit -> al(cMuted, 25)
                    r > 7 -> Color.RED
                    r > 4 -> accent
                    else -> deep
                }
                pPaint.color = colColor
                c.drawRect(x, y, x + blockW, y + blockH, pPaint)
            }
        }
    }

    // ------------------------------------------------------------ 4. ARCADE (Game HUD)

    private fun drawArcade(c: Canvas, w: Float, h: Float, playing: Boolean, sens: Float, accent: Int, deep: Int) {
        val pad = w * 0.06f
        rectF.set(pad, h * 0.12f, w - pad, h * 0.88f)

        // Bingkai Arcade
        pPaint.reset()
        pPaint.isAntiAlias = true
        pPaint.style = Paint.Style.STROKE
        pPaint.strokeWidth = 3f * density
        pPaint.color = accent
        c.drawRoundRect(rectF, 12f * density, 12f * density, pPaint)

        // Score Header
        pPaint.style = Paint.Style.FILL
        pPaint.color = accent
        pPaint.textSize = 12f * density
        pPaint.typeface = tfMono
        pPaint.textAlign = Paint.Align.LEFT
        c.drawText("HIGH SCORE 09900", rectF.left + 12f * density, rectF.top + 24f * density, pPaint)

        pPaint.textAlign = Paint.Align.RIGHT
        val bpm = if (playing) (120 + (sin(animTime * 4f) * 15).toInt()) else 0
        c.drawText("BPM $bpm", rectF.right - 12f * density, rectF.top + 24f * density, pPaint)

        // Central Equalizer Bars
        drawEqualizer(c, w, h, playing, sens, accent, deep)
    }

    // ------------------------------------------------------------ 5. FUTURISTIC (Holo Cyber)

    private fun drawFuturistic(c: Canvas, w: Float, h: Float, playing: Boolean, sens: Float, accent: Int, deep: Int) {
        val cx = w / 2f
        val cy = h / 2f
        val maxR = min(w, h) * 0.38f

        pPaint.reset()
        pPaint.isAntiAlias = true

        // Ring 1 (Luar)
        pPaint.style = Paint.Style.STROKE
        pPaint.strokeWidth = 2f * density
        pPaint.color = al(accent, 180)
        c.drawCircle(cx, cy, maxR, pPaint)

        // Ring 2 (Tengah berputar dengan Arcs)
        rectF.set(cx - maxR * 0.75f, cy - maxR * 0.75f, cx + maxR * 0.75f, cy + maxR * 0.75f)
        pPaint.strokeWidth = 4f * density
        pPaint.color = deep
        val sweep = if (playing) 120f + sin(animTime * 3f) * 40f else 90f
        c.drawArc(rectF, reelAngle, sweep, false, pPaint)
        c.drawArc(rectF, reelAngle + 180f, sweep, false, pPaint)

        // Inti Tengah Pulse
        val pulseR = maxR * 0.35f * (if (playing) (1f + 0.2f * sin(animTime * 5f) * sens) else 1f)
        pPaint.style = Paint.Style.FILL
        pPaint.color = al(accent, 140)
        c.drawCircle(cx, cy, pulseR, pPaint)

        pPaint.color = accent
        c.drawCircle(cx, cy, pulseR * 0.5f, pPaint)

        // Partikel energi melayang
        pPaint.style = Paint.Style.FILL
        for (pt in particles) {
            if (playing) pt.angle = (pt.angle + pt.speed * 40f * (0.016f)) % 360f
            val pr = maxR * pt.radiusRatio
            val rad = Math.toRadians(pt.angle.toDouble())
            val px = cx + cos(rad).toFloat() * pr
            val py = cy + sin(rad).toFloat() * pr
            pPaint.color = al(accent, 220)
            c.drawCircle(px, py, pt.size * density, pPaint)
        }
    }

    // ------------------------------------------------------------ 6. EQUALIZER (Spectrum Bar)

    private fun drawEqualizer(c: Canvas, w: Float, h: Float, playing: Boolean, sens: Float, accent: Int, deep: Int) {
        val padX = w * 0.08f
        val availableW = w - 2 * padX
        val barW = (availableW / numBars) * 0.65f
        val gap = (availableW / numBars) * 0.35f
        val maxH = h * 0.60f
        val baseY = h * 0.75f

        pPaint.reset()
        pPaint.isAntiAlias = true

        for (i in 0 until numBars) {
            val target = if (playing) {
                val n1 = abs(sin(animTime * 3f + i * 0.45f))
                val n2 = abs(cos(animTime * 1.8f + i * 0.25f))
                ((n1 * 0.6f + n2 * 0.4f) * sens).coerceIn(0.08f, 1f)
            } else {
                0.08f
            }

            // Smooth interpolation
            barValues[i] += (target - barValues[i]) * 0.2f
            if (barValues[i] > barPeaks[i]) {
                barPeaks[i] = barValues[i]
            } else {
                barPeaks[i] = (barPeaks[i] - 0.015f).coerceAtLeast(barValues[i])
            }

            val x = padX + i * (barW + gap) + gap / 2f
            val bh = barValues[i] * maxH
            val y = baseY - bh

            // Bar Gradient
            pPaint.shader = LinearGradient(x, baseY, x, y, deep, accent, Shader.TileMode.CLAMP)
            pPaint.style = Paint.Style.FILL
            rectF.set(x, y, x + barW, baseY)
            c.drawRoundRect(rectF, 4f * density, 4f * density, pPaint)
            pPaint.shader = null

            // Floating Peak Cap
            val peakY = baseY - barPeaks[i] * maxH - 4f * density
            pPaint.color = accent
            c.drawRect(x, peakY - 3f * density, x + barW, peakY, pPaint)
        }
    }

    // ------------------------------------------------------------ 7. LIQUID (Fluid Blob)

    private fun drawLiquid(c: Canvas, w: Float, h: Float, playing: Boolean, sens: Float, accent: Int, deep: Int) {
        val cx = w / 2f
        val cy = h / 2f
        val baseR = min(w, h) * 0.28f

        path.reset()
        val points = 8
        for (i in 0 until points) {
            val angle = i * (2 * Math.PI / points)
            val wave = if (playing) sin(animTime * 2.5f + i * 1.2f) * 0.25f * sens else sin(i.toDouble()).toFloat() * 0.08f
            val r = baseR * (1f + wave)
            val x = cx + cos(angle).toFloat() * r
            val y = cy + sin(angle).toFloat() * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()

        pPaint.reset()
        pPaint.isAntiAlias = true
        pPaint.shader = LinearGradient(cx - baseR, cy - baseR, cx + baseR, cy + baseR, accent, deep, Shader.TileMode.CLAMP)
        pPaint.style = Paint.Style.FILL
        c.drawPath(path, pPaint)
        pPaint.shader = null
    }

    // ------------------------------------------------------------ 8. SPACE (Cosmic Galaxy)

    private fun drawSpace(c: Canvas, w: Float, h: Float, playing: Boolean, sens: Float, accent: Int, deep: Int) {
        pPaint.reset()
        pPaint.isAntiAlias = true

        // Stars
        for (st in stars) {
            if (playing) st.y = (st.y + st.speed * 0.005f) % 1f
            val sx = st.x * w
            val sy = st.y * h
            pPaint.color = Color.argb(st.alpha, 255, 255, 255)
            c.drawCircle(sx, sy, st.size * density, pPaint)
        }

        // Central Pulsar Ring
        val cx = w / 2f
        val cy = h / 2f
        val pulsarR = min(w, h) * 0.24f * (if (playing) (1f + 0.18f * sin(animTime * 4f) * sens) else 1f)

        pPaint.style = Paint.Style.STROKE
        pPaint.strokeWidth = 3f * density
        pPaint.color = accent
        c.drawCircle(cx, cy, pulsarR, pPaint)

        pPaint.strokeWidth = 1.5f * density
        pPaint.color = deep
        c.drawCircle(cx, cy, pulsarR * 1.3f, pPaint)
    }

    private fun blend(c1: Int, c2: Int, f: Float): Int {
        val r = (Color.red(c1) * (1 - f) + Color.red(c2) * f).toInt()
        val g = (Color.green(c1) * (1 - f) + Color.green(c2) * f).toInt()
        val b = (Color.blue(c1) * (1 - f) + Color.blue(c2) * f).toInt()
        return Color.rgb(r, g, b)
    }

    private fun al(color: Int, alpha: Int) = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
}