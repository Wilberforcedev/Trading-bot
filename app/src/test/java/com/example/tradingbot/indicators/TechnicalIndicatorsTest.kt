package com.example.tradingbot.indicators

import com.example.tradingbot.model.Candle
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.StrategyType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TechnicalIndicatorsTest {
    private fun candles(vararg closes: Double) = closes.mapIndexed { index, price ->
        Candle(index.toLong(), price, price, price, price)
    }

    @Test
    fun emaStartsAtTheFirstFullAverage() {
        val prices = candles(1.0, 2.0, 3.0, 4.0, 7.0)
        assertEquals(
            listOf(null, null, 2.0, 3.0, 14.0 / 3),
            TechnicalIndicators.calculateSMA(prices, 3)
        )
        assertEquals(
            listOf(null, null, 2.0, 3.0, 5.0),
            TechnicalIndicators.calculateEMA(prices, 3)
        )
    }

    @Test
    fun macdSignalSkipsLeadingNulls() {
        val prices = candles(1.0, 2.0, 3.0, 4.0, 5.0)
        val (line, signal, histogram) = TechnicalIndicators.calculateMACD(prices, 2, 3, 2)
        assertEquals(listOf(null, null, 0.5, 0.5, 0.5), line)
        assertEquals(listOf(null, null, null, 0.5, 0.5), signal)
        assertEquals(listOf(null, null, null, 0.0, 0.0), histogram)
    }

    @Test
    fun sarReversesAtTheLastExtreme() {
        val (sar, reversed) = TechnicalIndicators.calculateParabolicSAR(candles(1.0, 2.0, 3.0, 0.5, 4.0))
        assertEquals(listOf(false, false, false, true, true), reversed)
        assertEquals(listOf(1.0, 1.0, 1.0, 3.0, 0.5), sar)
    }

    @Test
    fun crossoverRequiresThreeRisingClosesForCall() {
        fun signal(middle: Double) = TechnicalIndicators.evaluateSignal(
            StrategyType.SMA_CROSSOVER,
            candles(5.0, 5.0, 5.0, 5.0, 5.0, 5.0, 8.0, 2.0, middle, 10.0),
            fastPeriod = 2,
            slowPeriod = 3
        )

        assertEquals(SignalType.CALL, signal(3.0))
        assertNull(signal(2.0))
    }

    @Test
    fun touchingTheSlowAverageIsNotACrossover() {
        // At the penultimate close in these samples the 3- and 8-period means are equal.
        val audCad = candles(
            0.87702, 0.87696, 0.87683, 0.87686, 0.87682,
            0.87688, 0.87695, 0.87687, 0.87679, 0.87677
        )
        val eurCad = candles(
            1.45168, 1.45170, 1.45170, 1.45127, 1.45130,
            1.45158, 1.45154, 1.45144, 1.45155, 1.45165
        )
        assertNull(TechnicalIndicators.evaluateSignal(StrategyType.SMA_CROSSOVER, audCad))
        assertNull(TechnicalIndicators.evaluateSignal(StrategyType.SMA_CROSSOVER, eurCad))
    }

    @Test
    fun ensembleAppliesThresholdToNormalizedVotes() {
        val flat = List(40) { Candle(it.toLong(), 1.0, 1.0, 1.0, 1.0) }
        val score = TechnicalIndicators.computeIndicators(flat)
        assertEquals(0.0, requireNotNull(score.cci), 0.0)
        assertEquals(0.5f / 0.9f, score.mlCallProbability, 0.00001f)
        assertNull(score.ensembleSignal(0.60f))
        assertEquals(SignalType.CALL, score.ensembleSignal(0.55f))
    }

    @Test
    fun laterCandlesCannotChangeEarlierSignals() {
        val prices = List(70) { index ->
            val close = 94.0 + index % 9
            Candle(index.toLong(), close, close + 1, close - 1, close)
        }
        for (strategy in StrategyType.entries) {
            val series = TechnicalIndicators.signals(strategy, prices, 3, 8)
            for (index in prices.indices) {
                val signal = TechnicalIndicators.evaluateSignal(strategy, prices.take(index + 1))
                assertEquals("$strategy at $index", signal, series[index])
            }
        }
    }
}
