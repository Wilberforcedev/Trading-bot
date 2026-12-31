package com.example.tradingbot.engine

import android.content.Context
import com.example.tradingbot.indicators.TechnicalIndicators
import com.example.tradingbot.model.BacktestSummary
import com.example.tradingbot.model.Candle
import com.example.tradingbot.model.StrategyType
import com.example.tradingbot.model.TradeStatus
import java.io.BufferedReader
import java.io.IOException

object BacktestEngine {
    const val MIN_CANDLES = 40
    private const val FIRST_ENTRY = 35
    private const val DATA_DIRECTORY = "data_1m"

    fun getAvailableDatasets(context: Context): List<String> = try {
        context.assets.list(DATA_DIRECTORY).orEmpty().filter { it.endsWith(".csv") }.sorted()
    } catch (_: IOException) {
        emptyList()
    }

    fun loadCandlesFromAsset(context: Context, fileName: String): List<Candle> = try {
        context.assets.open("$DATA_DIRECTORY/$fileName").bufferedReader().use(::readCandles)
    } catch (_: IOException) {
        emptyList()
    }

    internal fun readCandles(reader: BufferedReader): List<Candle> {
        val header = reader.readLine() ?: return emptyList()
        val columns = header.split(',').map { it.trim().lowercase() }

        // Older exports have an unnamed row index and put close before high and low.
        fun column(name: String, fallback: Int) = columns.indexOf(name).takeIf { it >= 0 } ?: fallback
        val timestamp = column("timestamp", 1)
        val open = column("open", 2)
        val close = column("close", 3)
        val high = column("high", 4)
        val low = column("low", 5)

        return reader.lineSequence().mapNotNull { row ->
            val fields = row.split(',')
            fun number(index: Int) = fields.getOrNull(index)?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }
            val time = number(timestamp)?.toLong() ?: return@mapNotNull null
            val start = number(open) ?: return@mapNotNull null
            if (time <= 0 || start <= 0.0) return@mapNotNull null
            val end = number(close) ?: start
            Candle(
                timestamp = time,
                open = start,
                high = maxOf(number(high) ?: start, start, end),
                low = minOf(number(low) ?: start, start, end),
                close = end
            )
        }.sortedBy { it.timestamp }.toList()
    }

    fun runBacktest(
        fileName: String,
        candles: List<Candle>,
        strategy: StrategyType = StrategyType.SMA_CROSSOVER,
        fastPeriod: Int = 3,
        slowPeriod: Int = 8,
        expirationCandles: Int = 1,
        payoutRate: Double = 0.92,
        baseStake: Double = 10.0,
        useMartingale: Boolean = true,
        martingaleMultiplier: Double = 2.0,
        initialDeposit: Double = 1000.0
    ): BacktestSummary {
        require(expirationCandles > 0)
        var balance = initialDeposit
        var stake = baseStake
        var wins = 0
        var draws = 0
        var losses = 0

        if (candles.size >= MIN_CANDLES) {
            val signals = TechnicalIndicators.signals(strategy, candles, fastPeriod, slowPeriod)
            for (index in FIRST_ENTRY until candles.size - expirationCandles) {
                if (!stake.isFinite() || stake <= 0 || !balance.isFinite() || stake > balance) break

                val signal = signals[index] ?: continue
                val outcome = signal.outcome(candles[index].close, candles[index + expirationCandles].close)
                balance += outcome.profitLoss(stake, payoutRate)

                when (outcome) {
                    TradeStatus.WON -> {
                        wins++
                        stake = baseStake
                    }
                    TradeStatus.DRAW -> draws++
                    TradeStatus.LOST -> {
                        losses++
                        if (useMartingale) {
                            val next = stake * martingaleMultiplier
                            // Backtests cap the next stake at half the remaining balance.
                            stake = if (next > balance / 2) baseStake else next
                        }
                    }
                    TradeStatus.ACTIVE -> error("A backtest order must have an expiry price")
                }
            }
        }

        val orders = wins + draws + losses
        val code = fileName.substringBefore('_')
        return BacktestSummary(
            fileName = fileName,
            symbol = if (code.endsWith("OTC")) code.removeSuffix("OTC") + " (OTC)" else code,
            totalOrders = orders,
            wins = wins,
            draws = draws,
            losses = losses,
            winRate = if (orders == 0) 0.0 else wins.toDouble() / orders * 100,
            netProfit = balance - initialDeposit,
            simulatedBalance = balance
        )
    }
}
