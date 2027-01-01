package com.example.tradingbot.indicators

import com.example.tradingbot.model.Candle
import com.example.tradingbot.model.IndicatorValues
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.StrategyType
import java.math.BigDecimal
import kotlin.math.abs

object TechnicalIndicators {
    private const val MIN_SIGNAL_CANDLES = 10
    private const val SAR_STEP = 0.02
    private const val SAR_LIMIT = 0.20

    // Keep one value per candle. A null means the window isn't full yet.
    fun calculateSMA(candles: List<Candle>, period: Int): List<Double?> {
        require(period > 0)
        var sum = 0.0
        return candles.mapIndexed { index, candle ->
            sum += candle.close
            if (index >= period) sum -= candles[index - period].close
            if (index + 1 >= period) sum / period else null
        }
    }

    fun calculateEMA(candles: List<Candle>, period: Int): List<Double?> =
        ema(candles.map { it.close }, period)

    private fun ema(values: List<Double?>, period: Int): List<Double?> {
        require(period > 0)
        val weight = 2.0 / (period + 1)
        var count = 0
        var average = 0.0
        return values.map { price ->
            // MACD includes leading nulls. Seed the EMA with the first complete window.
            if (price == null) return@map null
            if (count < period) {
                average += price
                count++
                if (count < period) return@map null
                average /= period
            } else {
                average += (price - average) * weight
            }
            average
        }
    }

    fun calculateAwesomeOscillator(candles: List<Candle>): List<Double?> {
        val midpoints = candles.map { (it.high + it.low) / 2.0 }
        return List(candles.size) { index ->
            val end = index + 1
            if (end < 34) return@List null
            midpoints.subList(end - 5, end).average() - midpoints.subList(end - 34, end).average()
        }
    }

    fun calculateCCI(candles: List<Candle>, period: Int = 20): List<Double?> {
        require(period > 0)
        val prices = candles.map { (it.high + it.low + it.close) / 3.0 }
        return prices.mapIndexed { index, price ->
            val end = index + 1
            if (end < period) return@mapIndexed null
            val window = prices.subList(end - period, end)
            val average = window.average()
            val deviation = window.sumOf { abs(it - average) } / period
            if (deviation == 0.0) 0.0 else (price - average) / (0.015 * deviation)
        }
    }

    /** MACD line, signal line and histogram, all indexed by candle. */
    fun calculateMACD(
        candles: List<Candle>,
        fastPeriod: Int = 12,
        slowPeriod: Int = 26,
        signalPeriod: Int = 9
    ): Triple<List<Double?>, List<Double?>, List<Double?>> {
        val prices = candles.map { it.close }
        val line = difference(ema(prices, fastPeriod), ema(prices, slowPeriod))
        val signal = ema(line, signalPeriod)
        return Triple(line, signal, difference(line, signal))
    }

    private fun difference(left: List<Double?>, right: List<Double?>) =
        left.zip(right) { a, b -> if (a == null || b == null) null else a - b }

    fun calculateParabolicSAR(candles: List<Candle>): Pair<List<Double?>, List<Boolean>> {
        val values = MutableList<Double?>(candles.size) { null }
        val reversals = MutableList(candles.size) { false }
        if (candles.size < 2) return values to reversals

        val first = candles.first()
        var rising = candles[1].close >= first.close
        var extreme = if (rising) first.high else first.low
        var sar = if (rising) first.low else first.high
        var acceleration = SAR_STEP
        values[0] = sar

        for (index in 1 until candles.size) {
            val current = candles[index]
            val previous = candles[index - 1]
            val prior = candles.getOrNull(index - 2) ?: previous
            val projected = sar + acceleration * (extreme - sar)

            // The stop stays outside the previous two candles until a reversal.
            sar = if (rising) {
                minOf(projected, previous.low, prior.low)
            } else {
                maxOf(projected, previous.high, prior.high)
            }

            val reversed = if (rising) current.low < sar else current.high > sar
            val newExtreme = if (rising) current.high > extreme else current.low < extreme
            if (reversed) {
                rising = !rising
                sar = extreme
                extreme = if (rising) current.high else current.low
                acceleration = SAR_STEP
            } else if (newExtreme) {
                extreme = if (rising) current.high else current.low
                acceleration = minOf(acceleration + SAR_STEP, SAR_LIMIT)
            }
            values[index] = sar
            reversals[index] = reversed
        }
        return values to reversals
    }

    fun computeIndicators(
        candles: List<Candle>,
        fastPeriod: Int = 3,
        slowPeriod: Int = 8
    ): IndicatorValues {
        if (candles.size < MIN_SIGNAL_CANDLES) return IndicatorValues()
        val latest = Ensemble(candles).at(candles.lastIndex)
        return latest.copy(
            fastSma = calculateSMA(candles, fastPeriod).last(),
            slowSma = calculateSMA(candles, slowPeriod).last()
        )
    }

    fun evaluateSignal(
        strategy: StrategyType,
        candles: List<Candle>,
        fastPeriod: Int = 3,
        slowPeriod: Int = 8,
        mlThreshold: Float = 0.60f
    ): SignalType? = signals(strategy, candles, fastPeriod, slowPeriod, mlThreshold).lastOrNull()

    // A backtest and a live decision use the same rules. Each signal only depends
    // on values through its own index, even when the entire CSV is available.
    internal fun signals(
        strategy: StrategyType,
        candles: List<Candle>,
        fastPeriod: Int,
        slowPeriod: Int,
        mlThreshold: Float = 0.60f
    ): List<SignalType?> {
        if (candles.size < MIN_SIGNAL_CANDLES) return List(candles.size) { null }

        return when (strategy) {
            StrategyType.PRICE_ACTION_TREND -> candles.indices.map { momentum(candles, it) }
            StrategyType.SMA_CROSSOVER -> crossoverSignals(candles, fastPeriod, slowPeriod)
            StrategyType.ML_ENSEMBLE -> {
                val ensemble = Ensemble(candles)
                candles.indices.map { index ->
                    if (index + 1 < MIN_SIGNAL_CANDLES) null else ensemble.at(index).ensembleSignal(mlThreshold)
                }
            }
        }
    }

    private fun crossoverSignals(candles: List<Candle>, fast: Int, slow: Int): List<SignalType?> {
        require(fast > 0 && slow > 0)
        val totals = candles.runningFold(BigDecimal.ZERO) { sum, candle ->
            sum + BigDecimal.valueOf(candle.close)
        }
        val fastSize = fast.toBigDecimal()
        val slowSize = slow.toBigDecimal()

        // Compare the averages without dividing. A rounding error at a tie can look like a cross.
        fun compareAverages(end: Int): Int {
            val fastSum = totals[end] - totals[end - fast]
            val slowSum = totals[end] - totals[end - slow]
            return (fastSum * slowSize).compareTo(slowSum * fastSize)
        }

        return candles.indices.map { index ->
            if (index < maxOf(fast, slow)) return@map null
            val direction = momentum(candles, index) ?: return@map null
            val previous = compareAverages(index)
            val current = compareAverages(index + 1)
            when {
                direction == SignalType.CALL && previous < 0 && current > 0 -> direction
                direction == SignalType.PUT && previous > 0 && current < 0 -> direction
                else -> null
            }
        }
    }

    private fun momentum(candles: List<Candle>, index: Int): SignalType? {
        if (index + 1 < MIN_SIGNAL_CANDLES) return null
        val first = candles[index - 2].close
        val middle = candles[index - 1].close
        val last = candles[index].close
        return when {
            first < middle && middle < last -> SignalType.CALL
            first > middle && middle > last -> SignalType.PUT
            else -> null
        }
    }

    private class Ensemble(private val candles: List<Candle>) {
        private val oscillator = calculateAwesomeOscillator(candles)
        private val cci = calculateCCI(candles)
        private val macd = calculateMACD(candles)
        private val sar = calculateParabolicSAR(candles)

        fun at(index: Int): IndicatorValues {
            val ao = oscillator[index]
            val channel = cci[index]
            val line = macd.first[index]
            val signal = macd.second[index]
            val previous = candles[index - 1].close
            val close = candles[index].close
            val reversal = sar.second[index] && close != previous

            var call = 0f
            var put = 0f
            fun vote(up: Boolean, weight: Float = 0.25f) {
                if (up) call += weight else put += weight
            }

            if (ao != null) vote(ao >= 0)
            vote(close > previous, if (reversal) 0.25f else 0.15f)
            if (channel != null) vote(channel > 0)
            if (line != null && signal != null) vote(line >= signal)

            val total = call + put
            return IndicatorValues(
                awesomeOscillator = ao,
                cci = channel,
                macd = line,
                macdSignal = signal,
                psar = sar.first[index],
                mlCallProbability = call / total,
                mlPutProbability = put / total
            )
        }
    }
}
