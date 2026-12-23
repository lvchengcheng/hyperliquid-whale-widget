package com.hyperliquid.whalewidget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path

/**
 * 超轻量 7 天盈亏折线渲染器：
 * - 直接使用原生 android.graphics.Path 画一条折线，不使用重型 Chart 库
 * - 输出极小尺寸 Bitmap（默认 168x48 px），6 条总内存远低于桌面小组件上限，避免大号/超大号空白
 * - 赚钱绿色 (#34C759)，亏钱红色 (#FF3B30)，跨过 0 时绘制浅灰虚线
 */
object SparklineRenderer {
    private val COLOR_GREEN = Color.parseColor("#34C759")
    private val COLOR_RED = Color.parseColor("#FF3B30")
    private val COLOR_ZERO_DASH = Color.parseColor("#C7C7CC")

    private val dashEffect = DashPathEffect(floatArrayOf(5f, 4f), 0f)

    fun render(
        values: List<Double>,
        isProfit: Boolean,
        widthPx: Int = 168,
        heightPx: Int = 48
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val padX = 4f
        val padY = 6f
        val drawW = widthPx - padX * 2f
        val drawH = heightPx - padY * 2f

        if (values.size < 2) {
            val flatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_ZERO_DASH
                strokeWidth = 2f
                style = Paint.Style.STROKE
                pathEffect = dashEffect
            }
            val midY = heightPx / 2f
            canvas.drawLine(padX, midY, widthPx - padX, midY, flatPaint)
            return bitmap
        }

        val minV = values.minOrNull() ?: 0.0
        val maxV = values.maxOrNull() ?: 0.0
        val span = (maxV - minV).let { if (it <= 1e-9) 1.0 else it }

        fun toY(v: Double): Float {
            val ratio = ((v - minV) / span).toFloat()
            return padY + (1f - ratio) * drawH
        }

        // 若曲线跨过零轴（含恰好触及零轴且两侧均有波动），保留浅灰虚线
        val crossesZero = minV < 0.0 && maxV > 0.0
        if (crossesZero) {
            val zeroY = toY(0.0)
            val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_ZERO_DASH
                strokeWidth = 1.6f
                style = Paint.Style.STROKE
                pathEffect = dashEffect
            }
            val zeroPath = Path().apply {
                moveTo(padX, zeroY)
                lineTo(widthPx - padX, zeroY)
            }
            canvas.drawPath(zeroPath, zeroPaint)
        }

        // 直接用 Path 画单条折线
        val linePath = Path()
        val stepX = drawW / (values.size - 1).toFloat()
        values.forEachIndexed { idx, v ->
            val x = padX + idx * stepX
            val y = toY(v)
            if (idx == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
        }

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isProfit) COLOR_GREEN else COLOR_RED
            strokeWidth = 2.6f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(linePath, linePaint)
        return bitmap
    }
}
