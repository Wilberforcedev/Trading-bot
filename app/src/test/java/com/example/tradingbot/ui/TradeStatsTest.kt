package com.example.tradingbot.ui

import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
