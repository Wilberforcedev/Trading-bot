package com.example.tradingbot.engine

import com.example.tradingbot.model.BacktestTrade
import com.example.tradingbot.model.Candle
import com.example.tradingbot.model.EntryBlock
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.StrategyType
import com.example.tradingbot.model.TradeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BacktestEngineTest {
    private fun readAsset(name: String): List<Candle> {
        val input = requireNotNull(javaClass.getResourceAsStream("/data_1m/$name"))
        return input.bufferedReader().use { BacktestEngine.readCandles(it, name) }
    }

    @Test
    fun csvRespectsHeadersAndSkipsInvalidRows() {
        val csv = """
            ,timestamp,open,high,low,close
            0,120,4,4,3,5
            1,60,5,6,4,3
            2,invalid,2,3,4,5
            3,100,0,3,4,5
            4,180,4,4,3,
            5,240,4,4,3,NaN
            6,300,4,4,3,0
            7,360,4,4,3,-1
        """.trimIndent()
        val candles = csv.reader().buffered().use(BacktestEngine::readCandles)
        assertEquals(
            listOf(Candle(60, 5.0, 6.0, 3.0, 3.0), Candle(120, 4.0, 5.0, 3.0, 5.0)),
            candles
        )
    }

    @Test
    fun namedAssetsRejectBrokenTimeSeriesInsteadOfSortingOrSkippingRows() {
        val header = "timestamp,open,close,high,low"
        val first = "120,3,4,5,2"
        fun parse(csv: String) = csv.reader().buffered().use { BacktestEngine.readCandles(it, "sample.csv") }

        assertEquals(2, parse("$header\n$first\n180,4,5,6,3").size)
        for (invalid in listOf(
            "180.1,4,5,6,3", "120,4,5,6,3", "60,4,5,6,3", "240,4,5,6,3",
            "180,4,,6,3", "180,NaN,5,6,3", "180,4,5,6", "180,4,5,-2,3"
        )) {
            assertEquals(invalid, emptyList<Candle>(), parse("$header\n$first\n$invalid"))
        }
        assertEquals(emptyList<Candle>(), parse("timestamp,open,close,low\n120,3,4,2"))
        assertEquals(emptyList<Candle>(), parse("$header,low\n$first,2"))
    }

    @Test
    fun onlyTheTwoMislabeledExportsChangeColumnOrder() {
        val cad = readAsset("AUDCADOTC_2024_2_2_18.csv")
        val chf = readAsset("AUDCHFOTC_2024_2_2_18.csv")
        assertEquals(Candle(1706889720, 0.89929, 0.89965, 0.89919, 0.89946), cad.first())
        assertEquals(Candle(1706890560, 0.67058, 0.67075, 0.66999, 0.67054), chf.first())

        val csv = ",timestamp,open,high,low,close\n0,60,2,5,1,4"
        val regular = csv.reader().buffered().use { BacktestEngine.readCandles(it, "AUDCADOTC_2024_2_2_19.csv") }
        assertEquals(Candle(60, 2.0, 5.0, 1.0, 4.0), regular.single())
    }

    @Test
    fun audCadReplayIgnoresAveragesThatTouchWithoutCrossing() {
        val name = "AUDCAD_2024_2_5_11.csv"
        val candles = readAsset(name)
        val result = BacktestEngine.runBacktest(name, candles)
        assertEquals(195, candles.size)
        assertEquals(8, result.totalOrders)
        assertEquals(3, result.wins)
        assertEquals(4, result.losses)
        assertEquals(1, result.draws)
        assertEquals(1012.00, result.simulatedBalance, 0.00001)
        assertEquals(70.0, result.maxDrawdown, 0.00001)
        assertEquals(3, result.longestLossStreak)
        val entries = listOf(37, 46, 55, 129, 132, 137, 144, 191)
        assertEquals(entries.map { candles[it].timestamp }, result.trades.map { it.entryTime })
    }

    private fun candles(closes: List<Double>) = closes.mapIndexed { index, close ->
        Candle(1_700_000_000L + index * 60L, close, close, close, close)
    }

    // The first entry loses, the next one wins, and the final one draws.
    private val history = candles(List(33) { 1.0 } + listOf(1.0, 2.0, 3.0, 2.0, 1.0, 0.5, 0.5))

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
        assertEquals(10.0, result.maxDrawdown, 0.00001)
        assertEquals(1, result.longestLossStreak)
        assertEquals(
            BacktestTrade(
                entryTime = history[35].timestamp,
                expiryTime = history[36].timestamp,
                type = SignalType.CALL,
                entryPrice = 3.0,
                closePrice = 2.0,
                stake = 10.0,
                profitLoss = -10.0,
                balanceAfter = 990.0,
                status = TradeStatus.LOST,
                martingaleStep = 1
            ),
            result.trades.first()
        )
        assertEquals(listOf(10.0, 20.0, 10.0), result.trades.map { it.stake })
        assertEquals(result.simulatedBalance, result.trades.last().balanceAfter, 0.0)
    }

    @Test
    fun reentryIsAllowedAtExpiryAndNeverBefore() {
        val rising = candles(List(46) { it + 1.0 })
        val result = BacktestEngine.runBacktest(
            "trend.csv", rising, StrategyType.PRICE_ACTION_TREND, expirationCandles = 3
        )
        assertEquals(listOf(35, 38, 41).map { rising[it].timestamp }, result.trades.map { it.entryTime })
        assertEquals(listOf(38, 41, 44).map { rising[it].timestamp }, result.trades.map { it.expiryTime })
        assertEquals(3, result.wins)
        assertEquals(0.0, result.maxDrawdown, 0.0)
    }

    @Test
    fun aDrawKeepsTheStakeAndLossStreakAcrossTheStepLimit() {
        val closes = List(33) { 1.0 } + listOf(1.0, 2.0, 3.0, 4.0, 3.0, 2.0, 2.0, 3.0, 4.0, 3.0, 2.0, 3.0)
        val result = BacktestEngine.runBacktest(
            "trend.csv", candles(closes), StrategyType.PRICE_ACTION_TREND, maxMartingaleSteps = 2
        )
        assertEquals(listOf(1, 1, 2, 2, 1), result.trades.map { it.martingaleStep })
        assertEquals(listOf(10.0, 10.0, 20.0, 20.0, 10.0), result.trades.map { it.stake })
        assertEquals(TradeStatus.DRAW, result.trades[2].status)
        assertEquals(3, result.longestLossStreak)
        assertEquals(40.0, result.maxDrawdown, 0.00001)
        assertEquals(969.20, result.simulatedBalance, 0.00001)
    }

    @Test
    fun theEnsembleUsesTheRequestedThreshold() {
        val flat = candles(List(40) { 1.0 })
        val normal = BacktestEngine.runBacktest("flat.csv", flat, StrategyType.ML_ENSEMBLE)
        val lower = BacktestEngine.runBacktest("flat.csv", flat, StrategyType.ML_ENSEMBLE, mlThreshold = 0.55f)
        assertEquals(0, normal.totalOrders)
        assertEquals(4, lower.draws)
        assertEquals(0, lower.longestLossStreak)
    }

    @Test
    fun stakeResetsAboveHalfTheBalance() {
        assertEquals(-0.80, replay(40.0).netProfit, 0.00001)
        assertEquals(-0.80, replay(1000.0, increaseStake = false).netProfit, 0.00001)
    }

    @Test
    fun aStakeMayReachTheLossLimitButCannotCrossIt() {
        fun run(limit: Double) = BacktestEngine.runBacktest(
            "trend.csv", history, StrategyType.PRICE_ACTION_TREND, stopLoss = limit
        )

        val blocked = run(9.99)
        assertEquals(EntryBlock.STAKE_EXCEEDS_LIMIT, blocked.stopReason)
        assertEquals(0, blocked.totalOrders)
        assertEquals(1000.0, blocked.simulatedBalance, 0.0)

        val stopped = run(10.0)
        assertEquals(EntryBlock.LOSS_LIMIT, stopped.stopReason)
        assertEquals(1, stopped.losses)
        assertEquals(990.0, stopped.simulatedBalance, 0.0)
    }

    @Test
    fun aLossChecksTheNextStakeAgainstTheRemainingAllowance() {
        val stopped = BacktestEngine.runBacktest(
            "trend.csv", history, StrategyType.PRICE_ACTION_TREND, stopLoss = 29.99
        )
        assertEquals(EntryBlock.STAKE_EXCEEDS_LIMIT, stopped.stopReason)
        assertEquals(1, stopped.totalOrders)
        assertEquals(-10.0, stopped.netProfit, 0.0)

        val allowed = BacktestEngine.runBacktest(
            "trend.csv", history, StrategyType.PRICE_ACTION_TREND, stopLoss = 30.0
        )
        assertNull(allowed.stopReason)
        assertEquals(listOf(10.0, 20.0, 10.0), allowed.trades.map { it.stake })
    }

    @Test
    fun profitTargetIsReportedEvenOnTheFinalExpiry() {
        val rising = candles(List(40) { it + 1.0 })
        val result = BacktestEngine.runBacktest(
            "rising.csv", rising, StrategyType.PRICE_ACTION_TREND,
            initialDeposit = 0.10, baseStake = 0.03, takeProfit = 0.12
        )
        assertEquals(4, result.wins)
        assertEquals(rising.last().timestamp, result.trades.last().expiryTime)
        assertEquals(EntryBlock.PROFIT_TARGET, result.stopReason)
        assertEquals(listOf(0.13, 0.16, 0.19, 0.22), result.trades.map { it.balanceAfter })
        assertEquals(0.12, result.netProfit, 0.0)
    }

    @Test
    fun fractionalStakesKeepDrawdownAndProfitInCents() {
        val result = BacktestEngine.runBacktest(
            "trend.csv", history, StrategyType.PRICE_ACTION_TREND,
            initialDeposit = 10.0, baseStake = 0.10, martingaleMultiplier = 2.2, takeProfit = 0.10
        )
        assertEquals(listOf(0.10, 0.22), result.trades.map { it.stake })
        assertEquals(EntryBlock.PROFIT_TARGET, result.stopReason)
        assertEquals(0.10, result.maxDrawdown, 0.0)
        assertEquals(0.10, result.netProfit, 0.0)
        assertEquals(10.10, result.simulatedBalance, 0.0)
    }

    @Test
    fun skipsOrdersWithoutEnoughHistoryOrFunds() {
        assertEquals(0, replay(5.0).totalOrders)
        assertEquals(EntryBlock.INSUFFICIENT_BALANCE, replay(5.0).stopReason)
        assertEquals(1, replay(10.0).totalOrders)
        assertEquals(EntryBlock.INSUFFICIENT_BALANCE, replay(10.0).stopReason)
        val short = BacktestEngine.runBacktest("short.csv", history.dropLast(1))
        assertEquals(0, short.totalOrders)
        assertEquals(1000.0, short.simulatedBalance, 0.0)
        assertEquals(0.0, short.maxDrawdown, 0.0)
        assertEquals(emptyList<BacktestTrade>(), short.trades)
    }

    @Test
    fun rejectsInvalidStrategyAndMoneySettings() {
        assertThrows(IllegalArgumentException::class.java) {
            BacktestEngine.runBacktest("test.csv", history, fastPeriod = 8, slowPeriod = 8)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BacktestEngine.runBacktest("test.csv", history, expirationCandles = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BacktestEngine.runBacktest("test.csv", history, mlThreshold = Float.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BacktestEngine.runBacktest("test.csv", history, maxMartingaleSteps = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BacktestEngine.runBacktest("test.csv", history, payoutRate = -0.2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BacktestEngine.runBacktest("test.csv", history, baseStake = Double.POSITIVE_INFINITY)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BacktestEngine.runBacktest("test.csv", history, baseStake = 0.009)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BacktestEngine.runBacktest("test.csv", history, initialDeposit = 0.009)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BacktestEngine.runBacktest("test.csv", history, stopLoss = -1.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BacktestEngine.runBacktest("test.csv", history, takeProfit = Double.NaN)
        }
    }
}
