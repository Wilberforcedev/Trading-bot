package com.example.tradingbot.ui

import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TradeStatsTest {
    private val order = Trade(
        id = "example",
        symbol = "EUR/USD",
        type = SignalType.CALL,
        stake = 10.0,
        entryPrice = 1.0,
        openTime = 0,
        closeTime = 60_000,
        status = TradeStatus.ACTIVE
    )

    @Test
    fun countsDrawsButExcludesOpenOrders() {
        val stats = summarizeTrades(
            listOf(order, order.settle(1.1, 0.92), order.settle(1.0, 0.92), order.settle(0.9, 0.92))
        )
        assertEquals(3, stats.total)
        assertEquals(1, stats.wins)
        assertEquals(1, stats.draws)
        assertEquals(1, stats.losses)
        assertEquals(100.0 / 3, stats.winRate, 1e-9)
        assertEquals(-0.80, stats.netProfit, 1e-9)
        assertEquals(0.92, requireNotNull(stats.profitFactor), 1e-9)
    }

    @Test
    fun filtersCombineWithoutChangingTheOrderOfTrades() {
        val latest = order.copy(id = "latest").settle(1.1, 0.92)
        val other = order.copy(id = "other", symbol = "AUD/CAD OTC").settle(1.1, 0.92)
        val loss = order.copy(id = "loss").settle(0.9, 0.92)
        val first = order.copy(id = "first").settle(1.1, 0.92)
        val rows = listOf(latest, other, loss, first)
        val history = TradeHistory(rows)

        assertEquals(rows, history.matching())
        assertEquals(listOf("AUD/CAD OTC", "EUR/USD"), history.markets)
        assertEquals(listOf(latest, other, first), history.matching(outcome = TradeStatus.WON))
        assertEquals(listOf(latest, loss, first), history.matching(market = "EUR/USD"))
        val shown = history.matching("EUR/USD", TradeStatus.WON)
        assertEquals(listOf(latest, first), shown)
        val stats = summarizeTrades(shown)
        assertEquals(2, stats.total)
        assertEquals(100.0, stats.winRate, 0.0)
        assertEquals(18.40, stats.netProfit, 1e-9)
        assertNull(stats.profitFactor)
    }

    @Test
    fun cancelledOrdersAreClearableButExcludedFromTheMarketListAndPerformance() {
        val cancelled = order.copy(id = "cancelled", symbol = "AUD/JPY", status = TradeStatus.CANCELLED)
        val active = order.copy(id = "open", symbol = "AAPL OTC")
        val draw = order.settle(1.0, 0.92)
        val rows = listOf(cancelled, active, draw)
        val history = TradeHistory(rows)

        assertEquals(1, history.closedCount)
        assertEquals(1, history.cancelledCount)
        assertEquals(2, history.savedCount)
        assertEquals(listOf("EUR/USD"), history.markets)
        assertEquals(listOf(draw), history.matching())
        assertTrue(history.matching(outcome = TradeStatus.CANCELLED).isEmpty())
        assertTrue(history.matching(outcome = TradeStatus.ACTIVE).isEmpty())
        assertEquals(summarizeTrades(listOf(draw)), summarizeTrades(rows))
        assertEquals(0.0, TradeStatus.CANCELLED.profitLoss(10.0, 0.92), 0.0)
    }

    @Test
    fun noMatchesDoesNotMeanThereIsNoHistoryToClear() {
        val history = TradeHistory(listOf(order.settle(1.0, 0.92)))
        assertTrue(history.matching("EUR/USD", TradeStatus.LOST).isEmpty())
        assertEquals(1, history.closedCount)
        assertEquals(1, history.savedCount)

        val cancelled = TradeHistory(listOf(order.copy(status = TradeStatus.CANCELLED)))
        assertEquals(0, cancelled.closedCount)
        assertEquals(1, cancelled.savedCount)
        assertEquals(0, TradeHistory(listOf(order)).savedCount)
        assertEquals(0, TradeHistory(emptyList()).savedCount)
    }

    @Test
    fun onlyAnIdleLoadedAccountCanResetItsBalance() {
        assertNull(balanceResetHint(accountReady = true, botRunning = false, hasOpenTrades = false))
        assertFalse(balanceResetHint(false, false, false).isNullOrBlank())
        assertFalse(balanceResetHint(true, true, false).isNullOrBlank())
        assertFalse(balanceResetHint(true, false, true).isNullOrBlank())
        assertFalse(balanceResetHint(true, true, true).isNullOrBlank())
    }

    @Test
    fun noLossesMeansProfitFactorIsUndefined() {
        assertNull(summarizeTrades(emptyList()).profitFactor)
        assertNull(summarizeTrades(listOf(order.settle(1.1, 0.92))).profitFactor)
    }

    @Test
    fun amountsPutTheSignBeforeTheCurrency() {
        assertEquals("-$1,234.50", signedMoney(-1234.5))
        assertEquals("+$9.20", signedMoney(9.2))
        assertEquals("$0.00", signedMoney(0.0))
        assertEquals("1.05000", price(1.05))
    }
}
