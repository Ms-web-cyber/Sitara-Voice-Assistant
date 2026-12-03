package com.sitara.assistant.ui.main

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Custom Canvas orb — 7 drawing layers:
 *  1. radial glow  2. core sphere  3. 3 rotating dashed rings
 *  4. wave rings (sine)  5. thinking arc  6. particles  7. inner highlight
 * States: IDLE / LISTENING / SPEAKING / THINKING / ACTIVE
 */
class OrbAnimationView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyle: Int = 0
) : View(context, attrs, defStyle) {

    enum class State { IDLE, LISTENING, SPEAKING, THINKING, ACTIVE }

    var state: State = State.IDLE
        set(value) {
            if (field != value) {
                field = value
                applyStateColors()
                invalidate()
            }
        }

    /** Amplitude 0..1 from AudioEngine → wave + particle reactivity. */
    fun setAmplitude(a: Float) {
        amplitude = a.coerceIn(0f, 1f)
    }

    private var amplitude = 0f
    private var rotationAngle = 0f
    private var waveOffset = 0f
    private var pulse = 1f
    private var glowAlpha = 120f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    // Colors per state
    private var colorA = Color.parseColor("#B71C1C")
    private var colorB = Color.parseColor("#880E4F")

    private var animator: ValueAnimator? = null

    init {
        animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 8000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                rotationAngle = it.animatedValue as Float
                waveOffset += 0.06f
                invalidate()
            }
        }
        animator?.start()
        applyStateColors()
    }

    private fun applyStateColors() {
        when (state) {
            State.IDLE -> {
                colorA = Color.parseColor("#B71C1C")
                colorB = Color.parseColor("#880E4F")
            }
            State.LISTENING, State.ACTIVE -> {
                colorA = Color.parseColor("#FF1744")
                colorB = Color.parseColor("#D500F9")
            }
            State.SPEAKING -> {
                colorA = Color.parseColor("#E040FB")
                colorB = Color.parseColor("#FF1744")
            }
            State.THINKING -> {
                colorA = Color.parseColor("#40C4FF")
                colorB = Color.parseColor("#00B0FF")
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val baseR = min(w, h) / 2f * 0.55f

        // Idle pulse: scale 1 → 1.15 → 1 over 1500ms
        val pulseScale = if (state == State.IDLE) {
            1f + 0.075f * (1 + sin(rotationAngle * Math.PI / 180 * 2).toFloat())
        } else {
            1f + amplitude * 0.15f
        }
        val r = baseR * pulseScale

        // ---- Layer 1: Radial glow (1.6x radius) ----
        glowAlpha = if (state == State.IDLE) 120f + 50f * (1 + sin(rotationAngle / 30)) / 2 else 200f
        paint.shader = RadialGradient(cx, cy, r * 1.6f,
            colorA withAlpha glowAlpha.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy, r * 1.6f, paint)

        // ---- Layer 2: Core orb (sphere illusion) ----
        paint.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.3f, r,
            colorA, colorB, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, paint)

        // ---- Layer 3: 3 rotating dashed rings ----
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.pathEffect = DashPathEffect(floatArrayOf(18f, 14f), 0f)
        for (i in 0 until 3) {
            val ringR = r * (0.75f + i * 0.13f)
            val rot = rotationAngle * (if (i % 2 == 0) 1f else -1f) + i * 45f
            rect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR)
            paint.color = colorA withAlpha 170
            canvas.drawArc(rect, rot, 260f, false, paint)
        }
        paint.pathEffect = null

        // ---- Layer 4: Wave rings (sine, amplitude-reactive) ----
        if (state == State.LISTENING || state == State.SPEAKING || state == State.ACTIVE) {
            paint.strokeWidth = 2f
            val waveR = r * 1.15f
            val points = 60
            val amp = 6f + amplitude * 20f
            val path = android.graphics.Path()
            for (i in 0..points) {
                val ang = i * 360f / points
                val rad = Math.toRadians(ang.toDouble())
                val off = sin(rad * 3 + waveOffset) * amp
                val px = (cx + cos(rad) * (waveR + off)).toFloat()
                val py = (cy + sin(rad) * (waveR + off)).toFloat()
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            paint.color = colorB withAlpha 200
            canvas.drawPath(path, paint)
        }

        // ---- Layer 5: Thinking arc (spinning loading) ----
        if (state == State.THINKING) {
            paint.strokeWidth = 6f
            paint.strokeCap = Paint.Cap.ROUND
            rect.set(cx - r * 1.25f, cy - r * 1.25f, cx + r * 1.25f, cy + r * 1.25f)
            paint.color = Color.parseColor("#40C4FF")
            canvas.drawArc(rect, rotationAngle * 2, 90f, false, paint)
            paint.color = Color.parseColor("#00B0FF")
            canvas.drawArc(rect, rotationAngle * 2 + 180, 60f, false, paint)
            paint.strokeCap = Paint.Cap.BUTT
        }

        // ---- Layer 6: Particles (12 dots orbiting) ----
        if (state == State.ACTIVE || state == State.SPEAKING) {
            paint.style = Paint.Style.FILL
            for (i in 0 until 12) {
                val ang = rotationAngle * 1.5f + i * 30f
                val rad = Math.toRadians(ang.toDouble())
                val pr = r * (1.3f + amplitude * 0.3f)
                val px = (cx + cos(rad) * pr).toFloat()
                val py = (cy + sin(rad) * pr).toFloat()
                paint.color = colorB withAlpha (140 + amplitude * 115).toInt()
                canvas.drawCircle(px, py, 3f + amplitude * 4f, paint)
            }
        }

        // ---- Layer 7: Inner highlight (top-left) ----
        paint.shader = RadialGradient(cx - r * 0.35f, cy - r * 0.35f, r * 0.7f,
            Color.WHITE withAlpha 70, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx - r * 0.2f, cy - r * 0.2f, r * 0.65f, paint)
        paint.shader = null
    }

    private infix fun Int.withAlpha(a: Int): Int =
        (a.coerceIn(0, 255) shl 24) or (this and 0xFFFFFF)

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
