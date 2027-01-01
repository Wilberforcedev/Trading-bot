package com.example.tradingbot.model

import com.example.tradingbot.engine.BacktestEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class TradeLimitsTest {
    @Test
    fun limitsUseTheStartingDepositAfterLossesAndRestarts() {
        val saved = BotConfig(initialDeposit = 100.0, stopLoss = 10.0, takeProfit = 5.0)
        val limits = TradeLimits(saved)
        assertEquals(90.0, requireNotNull(limits.lossFloor), 0.0)
        assertEquals(105.0, requireNotNull(limits.profitTarget), 0.0)
        assertNull(limits.blockReason(95.0, 5.0))
        assertEquals(EntryBlock.STAKE_EXCEEDS_LIMIT, limits.blockReason(95.0, 5.01))
        assertEquals(EntryBlock.LOSS_LIMIT, TradeLimits(saved).blockReason(90.0, 1.0))
        assertEquals(EntryBlock.PROFIT_TARGET, TradeLimits(saved).blockReason(105.0, 1.0))
    }

    @Test
    fun switchingOffLimitsDoesNotAllowAnUnfundedOrder() {
        val limits = TradeLimits(100.0, 0.0, 0.0)
        assertNull(limits.lossFloor)
        assertNull(limits.profitTarget)
        assertNull(limits.blockReason(0.10, 0.10))
        assertNull(limits.blockReason(8_000.0, 1.0))
        assertEquals(EntryBlock.INSUFFICIENT_BALANCE, limits.blockReason(0.10, 0.11))
        assertEquals(EntryBlock.INSUFFICIENT_BALANCE, limits.blockReason(100.0, Double.NaN))
        assertThrows(IllegalArgumentException::class.java) { TradeLimits(100.0, 0.001, 0.0) }
    }

    @Test
    fun halfCentPayoutsRoundUpBeforeTheBalanceChanges() {
        assertEquals(0.15, TradeStatus.WON.profitLoss(0.50, 0.29), 0.0)
        assertEquals(0.03, TradeStatus.WON.profitLoss(0.05, 0.50), 0.0)
        assertEquals(0.00, TradeStatus.WON.profitLoss(0.01, 0.49), 0.0)
        assertNull(TradeLimits(1.0, 0.20, 0.10).blockReason(0.90, 0.10))
    }

    @Test
    fun fixedStakeReplaysMatchThePythonAndBrowserExamples() {
        fun resource(path: String) = requireNotNull(javaClass.getResourceAsStream(path)).bufferedReader()
        val cases = resource("/balance_cases.csv").use { it.readLines().drop(1) }
        assertEquals(16, cases.size)
        for (row in cases) {
            val columns = row.split(',')
            val name = columns[0]
            val candles = resource("/data_1m/$name").use { BacktestEngine.readCandles(it, name) }
            val result = BacktestEngine.runBacktest(
                fileName = name,
                candles = candles,
                expirationCandles = columns[1].toInt(),
                initialDeposit = columns[2].toDouble(),
                baseStake = columns[3].toDouble(),
                payoutRate = columns[4].toDouble() / 100,
                stopLoss = columns[5].toDouble(),
                takeProfit = columns[6].toDouble(),
                useMartingale = false
            )
            assertEquals(row, columns[7].toInt(), result.totalOrders)
            assertEquals(row, columns[8].toDouble(), result.simulatedBalance, 0.0)
            assertEquals(row, columns[9].toDouble(), result.netProfit, 0.0)
            assertEquals(row, columns[10].toDouble(), result.maxDrawdown, 0.0)
            assertEquals(row, columns[11], result.stopReason?.name ?: "END")
        }
    }
}
