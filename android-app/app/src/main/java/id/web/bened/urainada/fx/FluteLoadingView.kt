package id.web.bened.urainada.fx

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.sin

/**
 * Lightweight native 60fps Canvas view drawing a minimalist studio flute
 * emitting softly floating musical notes along sinusoidal waves.
 */
class FluteLoadingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var accentColor: Int = PaletteTheme.GOLD.accentTextColor
    private var phase: Float = 0f
    private var animator: ValueAnimator? = null

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E5E7EB")
        style = Paint.Style.FILL
    }
    private val bodyStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9CA3AF")
        style = Paint.Style.STROKE
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#18181B")
        style = Paint.Style.FILL
    }
    private val noteFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val noteStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val fluteRect = RectF()

    fun setAccentColor(color: Int) {
        accentColor = color
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startAnim()
    }

    override fun onDetachedFromWindow() {
        stopAnim()
        super.onDetachedFromWindow()
    }

    private fun startAnim() {
        if (animator != null) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2400L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopAnim() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density

        // 1. Minimalist flute on left-center, gently tilted
        val fluteStartX = w * 0.08f
        val fluteLen = w * 0.44f
        val fluteH = 9.5f * d
        val fluteCenterY = h * 0.62f

        canvas.save()
        canvas.rotate(-11f, fluteStartX + fluteLen * 0.5f, fluteCenterY)

        fluteRect.set(
            fluteStartX,
            fluteCenterY - fluteH / 2f,
            fluteStartX + fluteLen,
            fluteCenterY + fluteH / 2f
        )
        canvas.drawRoundRect(fluteRect, fluteH / 2f, fluteH / 2f, bodyPaint)
        bodyStrokePaint.strokeWidth = 1f * d
        canvas.drawRoundRect(fluteRect, fluteH / 2f, fluteH / 2f, bodyStrokePaint)

        // Accent rings & end cap
        ringPaint.color = accentColor
        canvas.drawRect(
            fluteStartX + fluteLen * 0.14f,
            fluteCenterY - fluteH / 2f,
            fluteStartX + fluteLen * 0.19f,
            fluteCenterY + fluteH / 2f,
            ringPaint
        )
        canvas.drawRect(
            fluteStartX + fluteLen * 0.90f,
            fluteCenterY - fluteH / 2f,
            fluteStartX + fluteLen * 0.96f,
            fluteCenterY + fluteH / 2f,
            ringPaint
        )

        // Blow hole + 5 finger holes
        canvas.drawCircle(fluteStartX + fluteLen * 0.09f, fluteCenterY, 2.2f * d, holePaint)
        for (i in 0 until 5) {
            val hx = fluteStartX + fluteLen * (0.31f + i * 0.115f)
            canvas.drawCircle(hx, fluteCenterY, 1.85f * d, holePaint)
        }
        canvas.restore()

        // Soft pulsing breath aura near the flute tip
        val tipX = fluteStartX + fluteLen * 0.98f
        val tipY = fluteCenterY - 8f * d
        val pulse = 0.5f + 0.5f * sin(phase * 2.0 * PI).toFloat()
        glowPaint.color = Color.argb((42 + (pulse * 38).toInt()).coerceIn(0, 255), Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        canvas.drawCircle(tipX, tipY, (6f + pulse * 4f) * d, glowPaint)

        // 2. Four musical notes drifting out of the flute along smooth wave paths
        val noteCount = 4
        val travelX = w * 0.39f
        for (i in 0 until noteCount) {
            val t = (phase + i * (1f / noteCount)) % 1f
            val alphaF = when {
                t < 0.18f -> t / 0.18f
                t > 0.78f -> (1f - t) / 0.22f
                else -> 1f
            }.coerceIn(0f, 1f)
            val alpha = (alphaF * 245).toInt()
            val scale = 0.72f + 0.35f * sin(t * PI).toFloat()

            val nx = tipX + 4f * d + travelX * t
            val waveY = sin((t * 2.2 + i * 0.9) * PI).toFloat() * (7f * d)
            val ny = tipY - (h * 0.28f * t) + waveY

            val noteColor = if (i % 2 == 0) accentColor else Color.parseColor("#F4F5F7")
            val cWithAlpha = Color.argb(alpha, Color.red(noteColor), Color.green(noteColor), Color.blue(noteColor))
            noteFillPaint.color = cWithAlpha
            noteStrokePaint.color = cWithAlpha
            noteStrokePaint.strokeWidth = 1.9f * d * scale

            drawNote(canvas, nx, ny, d * scale, isDouble = (i % 2 == 1))
        }
    }

    private fun drawNote(canvas: Canvas, cx: Float, cy: Float, unit: Float, isDouble: Boolean) {
        val headRx = 3.6f * unit
        val headRy = 2.7f * unit
        val stemH = 12.5f * unit

        if (!isDouble) {
            // Single eighth note
            canvas.save()
            canvas.rotate(-18f, cx, cy)
            canvas.drawOval(cx - headRx, cy - headRy, cx + headRx, cy + headRy, noteFillPaint)
            canvas.restore()
            val sx = cx + headRx * 0.78f
            canvas.drawLine(sx, cy, sx, cy - stemH, noteStrokePaint)
            canvas.drawLine(sx, cy - stemH, sx + 5.2f * unit, cy - stemH + 3.4f * unit, noteStrokePaint)
        } else {
            // Beamed sixteenth/eighth pair
            val dx = 7.6f * unit
            val dy = -2.2f * unit
            for (k in 0..1) {
                val hx = cx + k * dx
                val hy = cy + k * dy
                canvas.save()
                canvas.rotate(-18f, hx, hy)
                canvas.drawOval(hx - headRx * 0.9f, hy - headRy * 0.9f, hx + headRx * 0.9f, hy + headRy * 0.9f, noteFillPaint)
                canvas.restore()
                val sx = hx + headRx * 0.72f
                canvas.drawLine(sx, hy, sx, hy - stemH, noteStrokePaint)
            }
            val sx1 = cx + headRx * 0.72f
            val sx2 = cx + dx + headRx * 0.72f
            noteStrokePaint.strokeWidth = 2.4f * unit
            canvas.drawLine(sx1, cy - stemH, sx2, cy + dy - stemH, noteStrokePaint)
        }
    }
}
