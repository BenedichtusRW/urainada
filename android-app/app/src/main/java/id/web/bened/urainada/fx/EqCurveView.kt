package id.web.bened.urainada.fx

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

/**
 * Lightweight 60fps native Canvas EQ response curve (120 Hz · 1 kHz · 8 kHz)
 * matching UraiNada Web & Browser Extension styling.
 */
class EqCurveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var bassDb = 0
    private var midDb = 0
    private var trebleDb = 0

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x26FFFFFF
        strokeWidth = 2f
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
    }

    private val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PaletteTheme.GOLD.accentSoftColor
        style = Paint.Style.FILL
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PaletteTheme.GOLD.accentTextColor
        strokeWidth = 5f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PaletteTheme.GOLD.accentTextColor
        style = Paint.Style.FILL
    }

    private val linePath = Path()
    private val areaPath = Path()

    fun setValues(bass: Int, mid: Int, treble: Int, palette: PaletteTheme) {
        bassDb = bass.coerceIn(-12, 12)
        midDb = mid.coerceIn(-12, 12)
        trebleDb = treble.coerceIn(-12, 12)
        linePaint.color = palette.accentTextColor
        dotPaint.color = palette.accentTextColor
        areaPaint.color = palette.accentSoftColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val midY = h * 0.5f
        val maxAmp = h * 0.36f
        canvas.drawLine(0f, midY, w, midY, gridPaint)

        fun dbToY(db: Int): Float = midY - (db / 12f) * maxAmp

        val xB = w * 0.14f
        val xM = w * 0.50f
        val xT = w * 0.86f
        val yB = dbToY(bassDb)
        val yM = dbToY(midDb)
        val yT = dbToY(trebleDb)

        linePath.reset()
        linePath.moveTo(0f, yB)
        linePath.lineTo(xB, yB)
        linePath.cubicTo(w * 0.28f, yB, w * 0.36f, yM, xM, yM)
        linePath.cubicTo(w * 0.64f, yM, w * 0.72f, yT, xT, yT)
        linePath.lineTo(w, yT)

        areaPath.reset()
        areaPath.addPath(linePath)
        areaPath.lineTo(w, h)
        areaPath.lineTo(0f, h)
        areaPath.close()

        canvas.drawPath(areaPath, areaPaint)
        canvas.drawPath(linePath, linePaint)

        val r = (h * 0.085f).coerceIn(5f, 9f)
        canvas.drawCircle(xB, yB, r, dotPaint)
        canvas.drawCircle(xM, yM, r, dotPaint)
        canvas.drawCircle(xT, yT, r, dotPaint)
    }
}
