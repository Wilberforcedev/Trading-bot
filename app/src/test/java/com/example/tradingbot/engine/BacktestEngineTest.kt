package com.example.tradingbot.engine

import com.example.tradingbot.model.Candle
import com.example.tradingbot.model.StrategyType
import org.junit.Assert.assertEquals
import org.junit.Test

class BacktestEngineTest {
    @Test
    fun csvRespectsHeadersAndSkipsInvalidRows() {
        val csv = """
            ,timestamp,open,high,low,close
            0,120,4,4,3,5
            1,60,5,6,4,3
            2,invalid,2,3,4,5
            3,100,0,3,4,5
        """.trimIndent()
        val candles = csv.reader().buffered().use(BacktestEngine::readCandles)
        assertEquals(
            listOf(Candle(60, 5.0, 6.0, 3.0, 3.0), Candle(120, 4.0, 5.0, 3.0, 5.0)),
            candles
        )
    }

    @Test
    fun audCadCrossoverMatchesOriginalResults() {
        val name = "AUDCAD_2024_2_5_11.csv"
        val input = requireNotNull(javaClass.getResourceAsStream("/data_1m/$name"))
        val candles = input.bufferedReader().use(BacktestEngine::readCandles)
        val result = BacktestEngine.runBacktest(name, candles)
        assertEquals(195, candles.size)
        assertEquals(4, result.wins)
        assertEquals(4, result.losses)
        assertEquals(1, result.draws)
        assertEquals(1023.60, result.simulatedBalance, 0.00001)
    }

    // The first entry loses, the next one wins, and the final one draws.
    private val history = (List(33) { 1.0 } + listOf(1.0, 2.0, 3.0, 2.0, 1.0, 0.5, 0.5))
        .mapIndexed { index, close -> Candle(index.toLong(), close, close, close, close) }

    private fun replay(deposit: Double, increaseStake: Boolean = true) = BacktestEngine.runBacktest(
        "AUDCADOTC_2024.csv",
        history,
        strategy = StrategyType.PRICE_ACTION_TREND,
        initialDeposit = deposit,
        useMartingale = increaseStake
    )

    @Test
    fun lossIncreasesTheStakeAndDrawsCountAsOrders() {
        val result = replay(1000.0)
        assertEquals("AUDCAD (OTC)", result.symbol)
        assertEquals(3, result.totalOrders)
        assertEquals(1, result.wins)
        assertEquals(1, result.losses)
        assertEquals(1, result.draws)
        assertEquals(100.0 / 3, result.winRate, 0.00001)
        assertEquals(8.40, result.netProfit, 0.00001)
    }

    @Test
    fun stakeResetsAboveHalfTheBalance() {
        assertEquals(-0.80, replay(40.0).netProfit, 0.00001)
        assertEquals(-0.80, replay(1000.0, increaseStake = false).netProfit, 0.00001)
    }

    @Test
    fun skipsOrdersWithoutEnoughHistoryOrFunds() {
        assertEquals(0, replay(5.0).totalOrders)
        assertEquals(1, replay(10.0).totalOrders)
        val short = BacktestEngine.runBacktest("short.csv", history.dropLast(1))
        assertEquals(0, short.totalOrders)
        assertEquals(1000.0, short.simulatedBalance, 0.0)
    }
}
