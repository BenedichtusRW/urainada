package id.web.bened.urainada.fx

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator

/**
 * Native 60-120fps port of UraiNada's 1.9s Kinetic SVG Micro-Signature Intro (BrandMicroIntro.tsx):
 * - Pure Android Canvas + PathMeasure (0 KB extra deps, hardware-accelerated)
 * - Draws exact permanent D1 logo strokes (U white -> n gold) matching urainada.bened.web.id 1:1
 * - Smoothly fades out over Obsidian #0E0F12 revealing the already-ready app underneath.
 */
class BrandIntroOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        private const val TOTAL_DURATION_MS = 1900L
    }

    private val easeOutExpo = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private val easeStroke = PathInterpolator(0.4f, 0f, 0.2f, 1f)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0E0F12")
        style = Paint.Style.FILL
    }
    private val boxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#18181B")
        style = Paint.Style.FILL
    }
    private val boxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(36, 255, 255, 255)
        style = Paint.Style.STROKE
    }
    private val uPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val nPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val wordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F4F5F7")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val editionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9CA3AF")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val rawUPath = Path().apply {
        moveTo(6f, 9.5f)
        lineTo(6f, 17.5f)
        cubicTo(6f, 22.8f, 9.2f, 24.5f, 11.6f, 24.5f)
        cubicTo(14.1f, 24.5f, 15.2f, 22.2f, 15.6f, 18.2f)
    }
    private val rawNPath = Path().apply {
        moveTo(16.4f, 13.8f)
        cubicTo(16.8f, 9.8f, 17.9f, 7.5f, 20.4f, 7.5f)
        cubicTo(22.8f, 7.5f, 26f, 9.2f, 26f, 14.5f)
        lineTo(26f, 22.5f)
    }

    private val scaledUPath = Path()
    private val scaledNPath = Path()
    private val drawUPath = Path()
    private val drawNPath = Path()
    private val uMeasure = PathMeasure()
    private val nMeasure = PathMeasure()
    private val boxRect = RectF()
    private val scaleMatrix = Matrix()

    private var elapsedMs = 0f
    private var animator: ValueAnimator? = null
    private var editionTag: String = BuildConfig.EDITION_LABEL
    private var cachedBoxSize = 0f

    init {
        isClickable = false
        isFocusable = false
    }

    fun startAnimation(accentColor: Int, onCompleted: () -> Unit) {
        nPaint.color = accentColor
        animator?.cancel()
        elapsedMs = 0f
        visibility = VISIBLE

        val anim = ValueAnimator.ofFloat(0f, TOTAL_DURATION_MS.toFloat()).apply {
            duration = TOTAL_DURATION_MS
            interpolator = LinearInterpolator()
            addUpdateListener { va ->
                elapsedMs = va.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    visibility = GONE
                    onCompleted()
                }
            })
        }
        animator = anim
        anim.start()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    private fun ensureScaledPaths(boxSize: Float) {
        if (cachedBoxSize == boxSize) return
        cachedBoxSize = boxSize
        val s = boxSize / 32f
        scaleMatrix.reset()
        scaleMatrix.setScale(s, s)
        rawUPath.transform(scaleMatrix, scaledUPath)
        rawNPath.transform(scaleMatrix, scaledNPath)
        uMeasure.setPath(scaledUPath, false)
        nMeasure.setPath(scaledNPath, false)

        boxStrokePaint.strokeWidth = 1f * s
        uPaint.strokeWidth = 2.8f * s
        nPaint.strokeWidth = 2.8f * s
        wordPaint.textSize = dp(17f)
        editionPaint.textSize = dp(10f)
    }

    private fun rangeProgress(t: Float, startMs: Float, durMs: Float): Float {
        if (t <= startMs) return 0f
        if (t >= startMs + durMs) return 1f
        return (t - startMs) / durMs
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val t = elapsedMs
        val total = TOTAL_DURATION_MS.toFloat()

        // 1. Curtain opacity: solid 1.0 until 74% (1406ms), then smooth fade-out to 0
        val curtainOut = easeOutExpo.getInterpolation(rangeProgress(t, total * 0.74f, total * 0.26f))
        val curtainAlpha = ((1f - curtainOut) * 255f).toInt().coerceIn(0, 255)
        bgPaint.alpha = curtainAlpha
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        if (curtainAlpha == 0) return

        // 2. Box scale & alpha (0..18% enter 0.92->1.0, 18..74% hold, 74..100% exit 1.0->1.06)
        val boxSize = dp(68f)
        ensureScaledPaths(boxSize)

        val enterP = easeOutExpo.getInterpolation(rangeProgress(t, 0f, total * 0.18f))
        val boxScale = when {
            t < total * 0.18f -> 0.92f + 0.08f * enterP
            t <= total * 0.74f -> 1.0f
            else -> 1.0f + 0.06f * curtainOut
        }
        val boxAlphaF = when {
            t < total * 0.18f -> enterP
            t <= total * 0.74f -> 1f
            else -> 1f - curtainOut
        }
        val boxAlpha = (boxAlphaF * 255f).toInt().coerceIn(0, 255)

        val cx = w / 2f
        val cy = h / 2f - dp(16f)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(boxScale, boxScale)
        canvas.translate(-boxSize / 2f, -boxSize / 2f)

        val cornerR = boxSize * (8f / 32f)
        boxRect.set(0f, 0f, boxSize, boxSize)
        boxFillPaint.alpha = boxAlpha
        canvas.drawRoundRect(boxRect, cornerR, cornerR, boxFillPaint)

        val inset = boxStrokePaint.strokeWidth / 2f
        boxRect.set(inset, inset, boxSize - inset, boxSize - inset)
        boxStrokePaint.alpha = (boxAlpha * 0.14f).toInt()
        canvas.drawRoundRect(boxRect, cornerR - inset, cornerR - inset, boxStrokePaint)

        // 3. White 'U' stroke (100ms -> 775ms)
        val uProg = easeStroke.getInterpolation(rangeProgress(t, 100f, 675f))
        if (uProg > 0f) {
            drawUPath.reset()
            uMeasure.getSegment(0f, uMeasure.length * uProg, drawUPath, true)
            drawUPath.rLineTo(0f, 0f)
            uPaint.alpha = boxAlpha
            canvas.drawPath(drawUPath, uPaint)
        }

        // 4. Accent 'n' stroke (525ms -> 1150ms)
        val nProg = easeStroke.getInterpolation(rangeProgress(t, 525f, 625f))
        if (nProg > 0f) {
            drawNPath.reset()
            nMeasure.getSegment(0f, nMeasure.length * nProg, drawNPath, true)
            drawNPath.rLineTo(0f, 0f)
            nPaint.alpha = boxAlpha
            canvas.drawPath(drawNPath, nPaint)
        }

        canvas.restore()

        // 5. Wordmark "UraiNada" + subtle Edition tag (550ms -> 1200ms slide up + fade in, fades out with curtain)
        val wordIn = easeOutExpo.getInterpolation(rangeProgress(t, 550f, 650f))
        val wordAlphaF = wordIn * (1f - curtainOut)
        if (wordAlphaF > 0.01f) {
            val offsetY = dp(6f) * (1f - wordIn)
            val wordY = cy + boxSize / 2f + dp(28f) + offsetY
            wordPaint.alpha = (wordAlphaF * 255f).toInt().coerceIn(0, 255)
            canvas.drawText("UraiNada", cx, wordY, wordPaint)

            editionPaint.alpha = (wordAlphaF * 190f).toInt().coerceIn(0, 255)
            canvas.drawText(editionTag.uppercase(), cx, wordY + dp(15f), editionPaint)
        }
    }
}
