package com.example.tradingbot.ui

import com.example.tradingbot.engine.BacktestEngine
import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.Candle
import com.example.tradingbot.model.EntryBlock
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.StrategyType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayFixtureTest {
    private fun resource(path: String) = requireNotNull(javaClass.getResourceAsStream(path)) {
        "Missing test resource $path"
    }.bufferedReader()

    @Test
    fun eachMarketAndExpiryMatchesTheSharedReference() {
        val rows = resource("/sma_replay.csv").use { it.readLines().drop(1) }
        assertEquals(75, rows.size)
        for (row in rows) {
            val fields = row.split(',')
            val name = fields[0]
            val expiry = fields[1].toInt()
            val sample = resource("/data_1m/$name").use { BacktestEngine.readCandles(it, name) }
            val run = BacktestRequest(BotConfig(), expiry, useMartingale = false)
            val result = run.replay(name, sample)
            val trades = result.trades
            val actual = listOf(
                result.totalOrders,
                trades.count { it.type == SignalType.CALL },
                result.wins,
                result.draws,
                result.losses,
                trades.first().entryTime,
                trades.last().expiryTime
            )
            assertEquals("$name, $expiry min", fields.drop(2), actual.map { it.toString() })
            assertTrue(trades.all { it.expiryTime - it.entryTime == 60L * expiry })
            assertTrue(trades.zipWithNext().all { (a, b) -> a.expiryTime <= b.entryTime })
        }
    }

    @Test
    fun requestUsesTheSavedIndicatorThreshold() {
        val config = BotConfig(strategy = StrategyType.ML_ENSEMBLE, mlThreshold = 0.60f)
        val sample = List(45) { index ->
            Candle(60L * (index + 1), 1.0, 1.0, 1.0, 1.0)
        }
        val strict = BacktestRequest(config, 1, useMartingale = false)
        val lower = strict.copy(config = config.copy(mlThreshold = 0.55f))
        assertTrue(strict.replay("flat", sample).trades.isEmpty())
        assertEquals(9, lower.replay("flat", sample).totalOrders)
        assertTrue(lower.description().contains("55%"))
    }

    @Test
    fun eachReplayUsesTheLimitsShownInItsSettings() {
        val config = BotConfig(
            strategy = StrategyType.PRICE_ACTION_TREND,
            baseStake = 1.0,
            stopLoss = 0.50,
            takeProfit = 0.0
        )
        val sample = List(45) { index ->
            val price = index + 1.0
            Candle(60L * (index + 1), price, price, price, price)
        }
        val guarded = BacktestRequest(config, 1, useMartingale = false)
        val target = guarded.copy(config = config.copy(stopLoss = 0.0, takeProfit = 1.84))

        assertTrue(guarded.description().contains("Stop loss ${money(0.50)} · Take profit Off"))
        assertTrue(target.description().contains("Stop loss Off · Take profit ${money(1.84)}"))
        assertEquals(EntryBlock.STAKE_EXCEEDS_LIMIT, guarded.replay("rising", sample).stopReason)
        val result = target.replay("rising", sample)
        assertEquals(EntryBlock.PROFIT_TARGET, result.stopReason)
        assertEquals(2, result.wins)
        assertEquals(1.84, result.netProfit, 0.0)
    }
}
