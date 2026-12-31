package com.example.tradingbot.engine

import com.example.tradingbot.model.Candle
import com.example.tradingbot.model.MarketSymbol
import kotlin.math.sin
import kotlin.random.Random

internal class SimulatedMarket(
    val symbol: MarketSymbol,
    private val random: Random = Random.Default
) {
    private var ticks = 0
    private var openingPrice = symbol.basePrice
    private var high = openingPrice
    private var low = openingPrice

    var price = openingPrice
        private set

    fun startCandle(at: Double) {
        price = at
        openingPrice = at
        high = at
        low = at
        ticks = 0
    }

    fun tick(now: Long): Candle? {
        val wave = sin(now / 8_000.0) * symbol.volatility * 0.5
        val noise = (random.nextDouble() - 0.5) * symbol.volatility
        price = maxOf(0.0001, price + wave + noise)
        high = maxOf(high, price)
        low = minOf(low, price)

        ticks++
        if (ticks < TICKS_PER_CANDLE) return null
        val closed = Candle(now, openingPrice, high, low, price)
        startCandle(price)
        return closed
    }

    fun generateHistory(now: Long): List<Candle> {
        var close = symbol.basePrice
        return List(HISTORY_SIZE) { index ->
            val start = close
            close = start + (random.nextDouble() - 0.495) * symbol.volatility * 4
            Candle(
                timestamp = now - (HISTORY_SIZE - index) * 60_000L,
                open = start,
                high = maxOf(start, close) + random.nextDouble() * symbol.volatility * 2,
                low = minOf(start, close) - random.nextDouble() * symbol.volatility * 2,
                close = close
            )
        }
    }

    private companion object {
        const val TICKS_PER_CANDLE = 30
        const val HISTORY_SIZE = 50
    }
}
