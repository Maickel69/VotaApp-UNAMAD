package com.example.proyectofinal

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Gráfico de Dona (DonutChartView) editorial en Kotlin Canvas.
 * Renderiza la distribución porcentual con estética Swiss Civic y tipografía tabular.
 */
class DonutChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class Slice(val label: String, val value: Float, val color: Int)

    private var slices: List<Slice> = emptyList()
    private var totalVotos: Int = 0
    private var animProgress: Float = 1f
    private var animator: ValueAnimator? = null

    /** Paleta de segmentos resuelta desde los tokens de color, respetando el tema activo. */
    private val palette: List<Int> by lazy {
        listOf(
            R.color.grafico_1,
            R.color.grafico_2,
            R.color.grafico_3,
            R.color.grafico_4,
            R.color.grafico_5,
            R.color.grafico_6,
            R.color.grafico_7,
            R.color.grafico_8
        ).map { ContextCompat.getColor(context, it) }
    }

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
    }

    private val bgTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ContextCompat.getColor(context, R.color.surface_container_high)
    }

    private val centerNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(
            ResourcesCompat.getFont(context, R.font.votaapp_serif),
            Typeface.BOLD
        )
        fontFeatureSettings = "tnum"
        color = ContextCompat.getColor(context, R.color.text_primary)
    }

    private val centerLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = ContextCompat.getColor(context, R.color.text_muted)
    }

    private val legendDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val legendTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        fontFeatureSettings = "tnum"
        color = ContextCompat.getColor(context, R.color.text_secondary)
    }

    private val arcRect = RectF()

    fun setData(alternatives: List<AlternativaEstadistica>, total: Int) {
        totalVotos = total
        val winnerColor = ContextCompat.getColor(context, R.color.warning)
        val primaryEmerald = ContextCompat.getColor(context, R.color.primary)
        slices = alternatives.mapIndexed { idx, alt ->
            val pctStr = String.format(Locale.US, "%.0f", alt.porcentaje)
            val fallbackColor = if (idx == 0) primaryEmerald else palette[idx % palette.size]
            Slice(
                label = "${alt.texto.take(22)}${if (alt.texto.length > 22) "…" else ""} · $pctStr%",
                value = alt.votos.toFloat(),
                color = if (alt.esGanadora) winnerColor else fallbackColor
            )
        }
        contentDescription = "Gráfico de resultados con $total votos: " +
            alternatives.joinToString(", ") {
                "${it.texto} ${String.format(Locale.US, "%.0f", it.porcentaje)}%"
            }

        requestLayout()
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                animProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val d = resources.displayMetrics.density
        val minHeightPx = (114 * d).toInt()
        val legendHeightPx = ((slices.size * 20 + 24) * d).toInt()
        val desiredHeight = max(minHeightPx, legendHeightPx)
        val resolvedWidth = resolveSize((280 * d).toInt(), widthMeasureSpec)
        val resolvedHeight = resolveSize(desiredHeight, heightMeasureSpec)
        setMeasuredDimension(resolvedWidth, resolvedHeight)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val d = resources.displayMetrics.density
        val maxDonut = (110f * d)
        val chartSize = min(min(height.toFloat(), width * 0.38f), maxDonut) - 10f * d
        if (chartSize <= 0f) return

        val strokeW = 12.5f * d
        arcPaint.strokeWidth = strokeW
        bgTrackPaint.strokeWidth = strokeW

        val cx = 8f * d + chartSize / 2f
        val cy = height / 2f
        val radius = (chartSize - strokeW) / 2f
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        canvas.drawOval(arcRect, bgTrackPaint)

        val sum = slices.sumOf { it.value.toDouble() }.toFloat()
        if (sum > 0f) {
            var startAngle = -90f
            for (slice in slices) {
                if (slice.value <= 0f) continue
                val sweep = (slice.value / sum) * 360f * animProgress
                arcPaint.color = slice.color
                canvas.drawArc(arcRect, startAngle, sweep, false, arcPaint)
                startAngle += sweep
            }
        }

        centerNumPaint.textSize = 16.5f * d
        centerLabelPaint.textSize = 10f * d
        canvas.drawText(totalVotos.toString(), cx, cy + 2f * d, centerNumPaint)
        canvas.drawText(if (totalVotos == 1) "voto" else "votos", cx, cy + 14f * d, centerLabelPaint)

        val legendX = cx + chartSize / 2f + 16f * d
        legendTextPaint.textSize = 11.5f * d
        val lineH = 19.5f * d
        val totalLegendH = slices.size * lineH
        var curY = (height - totalLegendH) / 2f + 12f * d

        for (slice in slices) {
            legendDotPaint.color = slice.color
            canvas.drawCircle(legendX + 4f * d, curY - 4f * d, 4f * d, legendDotPaint)
            canvas.drawText(slice.label, legendX + 13f * d, curY, legendTextPaint)
            curY += lineH
        }
    }
}
