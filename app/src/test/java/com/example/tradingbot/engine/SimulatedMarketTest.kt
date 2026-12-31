package com.example.tradingbot.engine

import com.example.tradingbot.model.MarketSymbols
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeStatus
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SimulatedMarketTest {
    @Test
    fun candleTracksThirtyTicks() {
        val market = SimulatedMarket(MarketSymbols.find("AUD/JPY"), Random(31))
        val prices = mutableListOf(market.price)
        for (tick in 1L..29L) {
            assertNull(market.tick(tick))
            prices += market.price
        }
        val candle = requireNotNull(market.tick(30))
        prices += market.price
        assertEquals(prices.first(), candle.open, 0.0)
        assertEquals(prices.max(), candle.high, 0.0)
        assertEquals(prices.min(), candle.low, 0.0)
        assertEquals(prices.last(), candle.close, 0.0)
        assertNull(market.tick(31))
    }

    @Test
    fun settlementUsesDirectionAndMarketPayout() {
        val market = MarketSymbols.find("AUD/JPY")
        val call = Trade(
            id = "order",
            symbol = market.code,
            type = SignalType.CALL,
            stake = 10.0,
            entryPrice = 100.0,
            openTime = 0,
            closeTime = 60_000,
            status = TradeStatus.ACTIVE
        )
        val put = call.copy(type = SignalType.PUT)
        val won = call.settle(101.0, market.payoutRate)
        val lost = put.settle(101.0, market.payoutRate)
        val draw = call.settle(100.0, market.payoutRate)
        assertEquals(TradeStatus.WON, won.status)
        assertEquals(9.10, won.profitLoss, 0.00001)
        assertEquals(TradeStatus.LOST, lost.status)
        assertEquals(-10.0, lost.profitLoss, 0.0)
        assertEquals(TradeStatus.DRAW, draw.status)
        assertEquals(0.0, draw.profitLoss, 0.0)
        assertEquals(TradeStatus.WON, put.settle(99.0, market.payoutRate).status)
    }
}
