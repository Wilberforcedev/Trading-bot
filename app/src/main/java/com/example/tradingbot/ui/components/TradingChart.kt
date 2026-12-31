package com.example.tradingbot.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tradingbot.indicators.TechnicalIndicators
import com.example.tradingbot.model.Candle
import com.example.tradingbot.ui.theme.AccentCyan
import com.example.tradingbot.ui.theme.AccentGold
import com.example.tradingbot.ui.theme.LossRed
import com.example.tradingbot.ui.theme.PrimaryBlue
import com.example.tradingbot.ui.theme.ProfitGreen
import com.example.tradingbot.ui.theme.SurfaceElevated
import com.example.tradingbot.ui.theme.TextMuted
import java.util.Locale
import kotlin.math.abs

private const val VISIBLE_CANDLES = 40
private const val GRID_INTERVALS = 4
private val gridDash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
private val priceDash = PathEffect.dashPathEffect(floatArrayOf(8f, 4f))

@Composable
fun TradingChart(
    candles: List<Candle>,
    currentPrice: Double,
    fastSmaPeriod: Int = 3,
    slowSmaPeriod: Int = 8,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(240.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (candles.isEmpty()) SurfaceElevated else Color(0xFF0D1424))
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        if (candles.isEmpty()) {
            Text("Waiting for market data…", color = TextMuted, fontSize = 13.sp)
            return@Box
        }

        val window = remember(candles, fastSmaPeriod, slowSmaPeriod) {
            ChartWindow(candles, fastSmaPeriod, slowSmaPeriod)
        }
        val measurer = rememberTextMeasurer()
        Canvas(Modifier.fillMaxSize()) {
            val plotWidth = size.width - 56.dp.toPx()
            if (plotWidth <= 0f) return@Canvas

            val scale = ChartScale(window, currentPrice, plotWidth, size.height)
            drawGrid(scale, measurer)
            drawCandles(scale, window.candles)
            drawAverage(scale, window.fast, AccentGold)
            drawAverage(scale, window.slow, AccentCyan)
            drawCurrentPrice(scale, currentPrice, measurer)
        }
    }
}

private class ChartWindow(history: List<Candle>, fastPeriod: Int, slowPeriod: Int) {
    val candles = history.takeLast(VISIBLE_CANDLES)

    // A 50-period average needs closes to the left of the visible chart.
    val fast = TechnicalIndicators.calculateSMA(history, fastPeriod).takeLast(VISIBLE_CANDLES)
    val slow = TechnicalIndicators.calculateSMA(history, slowPeriod).takeLast(VISIBLE_CANDLES)

    private val averages = (fast + slow).filterNotNull()
    val low = minOf(candles.minOf { it.low }, averages.minOrNull() ?: Double.POSITIVE_INFINITY)
    val high = maxOf(candles.maxOf { it.high }, averages.maxOrNull() ?: Double.NEGATIVE_INFINITY)
}

private class ChartScale(
    window: ChartWindow,
    price: Double,
    val width: Float,
    private val height: Float
) {
    private val low = minOf(window.low, price)
    private val high = maxOf(window.high, price)
    private val margin = (high - low).coerceAtLeast(0.0001) * 0.08
    private val bottom = low - margin
    private val range = high + margin - bottom
    private val slotWidth = width / window.candles.size
    val bodyWidth = (slotWidth * 0.65f).coerceIn(2f, 16f)

    fun x(index: Int) = (index + 0.5f) * slotWidth
    fun y(price: Double) = (height * (1 - (price - bottom) / range)).toFloat()
    fun gridPrice(step: Int) = bottom + range * step / GRID_INTERVALS
}

private fun DrawScope.drawGrid(scale: ChartScale, measurer: TextMeasurer) {
    for (step in 0..GRID_INTERVALS) {
        val price = scale.gridPrice(step)
        val y = scale.y(price)
        drawLine(
            color = Color(0x1FFFFFFF),
            start = Offset(0f, y),
            end = Offset(scale.width, y),
            strokeWidth = 1f,
            pathEffect = gridDash
        )
        drawText(
            textMeasurer = measurer,
            text = "%.4f".format(Locale.US, price),
            topLeft = Offset(scale.width + 4.dp.toPx(), y - 7.dp.toPx()),
            style = TextStyle(color = Color(0xFF78909C), fontSize = 9.sp)
        )
    }
}

private fun DrawScope.drawCandles(scale: ChartScale, candles: List<Candle>) {
    candles.forEachIndexed { index, candle ->
        val x = scale.x(index)
        val open = scale.y(candle.open)
        val close = scale.y(candle.close)
        val color = if (candle.close >= candle.open) ProfitGreen else LossRed
        drawLine(
            color = color,
            start = Offset(x, scale.y(candle.high)),
            end = Offset(x, scale.y(candle.low)),
            strokeWidth = 1.5f
        )
        drawRect(
            color = color,
            topLeft = Offset(x - scale.bodyWidth / 2, minOf(open, close)),
            size = Size(scale.bodyWidth, abs(close - open).coerceAtLeast(2f))
        )
    }
}

private fun DrawScope.drawAverage(scale: ChartScale, values: List<Double?>, color: Color) {
    val path = Path()
    values.forEachIndexed { index, value ->
        if (value == null) return@forEachIndexed
        val x = scale.x(index)
        val y = scale.y(value)
        if (values.getOrNull(index - 1) == null) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, color, style = Stroke(width = 2f))
}

private fun DrawScope.drawCurrentPrice(scale: ChartScale, price: Double, measurer: TextMeasurer) {
    val y = scale.y(price)
    drawLine(
        color = PrimaryBlue,
        start = Offset(0f, y),
        end = Offset(scale.width, y),
        strokeWidth = 1.5f,
        pathEffect = priceDash
    )
    drawRect(
        color = PrimaryBlue,
        topLeft = Offset(scale.width + 2.dp.toPx(), y - 8.dp.toPx()),
        size = Size(size.width - scale.width - 4.dp.toPx(), 16.dp.toPx())
    )
    drawText(
        textMeasurer = measurer,
        text = "%.4f".format(Locale.US, price),
        topLeft = Offset(scale.width + 4.dp.toPx(), y - 6.dp.toPx()),
        style = TextStyle(color = Color.White, fontSize = 9.sp)
    )
}
