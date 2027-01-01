package com.example.tradingbot.engine

import android.content.Context
import com.example.tradingbot.indicators.TechnicalIndicators
import com.example.tradingbot.model.BacktestSummary
import com.example.tradingbot.model.BacktestTrade
import com.example.tradingbot.model.Candle
import com.example.tradingbot.model.EntryBlock
import com.example.tradingbot.model.StrategyType
import com.example.tradingbot.model.TradeLimits
import com.example.tradingbot.model.TradeStatus
import com.example.tradingbot.model.roundMoney
import java.io.BufferedReader
import java.io.IOException

object BacktestEngine {
    const val MIN_CANDLES = 40
    private const val FIRST_ENTRY = 35
    private const val DATA_DIRECTORY = "data_1m"

    private val mislabeledFiles = setOf(
        "AUDCADOTC_2024_2_2_18.csv",
        "AUDCHFOTC_2024_2_2_18.csv"
    )

    fun getAvailableDatasets(context: Context): List<String> = try {
        context.assets.list(DATA_DIRECTORY).orEmpty().filter { it.endsWith(".csv") }.sorted()
    } catch (_: IOException) {
        emptyList()
    }

    fun loadCandlesFromAsset(context: Context, fileName: String): List<Candle> = try {
        context.assets.open("$DATA_DIRECTORY/$fileName").bufferedReader().use { readCandles(it, fileName) }
    } catch (_: IOException) {
        emptyList()
    }

    internal fun readCandles(reader: BufferedReader): List<Candle> = readCandles(reader, null)

    internal fun readCandles(reader: BufferedReader, fileName: String?): List<Candle> {
        val header = reader.readLine()?.removePrefix("\uFEFF") ?: return emptyList()
        val labels = header.split(',').map { it.trim().lowercase() }
        val strict = fileName != null

        // Only the February 2 exports label close, high, low as high, low, close.
        val columns = if (fileName != null && fileName in mislabeledFiles &&
            labels == listOf("", "timestamp", "open", "high", "low", "close")
        ) {
            listOf("", "timestamp", "open", "close", "high", "low")
        } else {
            labels
        }
        val required = listOf("timestamp", "open", "close", "high", "low")
        if (strict && required.any { name -> columns.count { it == name } != 1 }) return emptyList()

        val timestamp = columns.indexOf("timestamp")
        val open = columns.indexOf("open")
        val close = columns.indexOf("close")
        val high = columns.indexOf("high")
        val low = columns.indexOf("low")

        fun parseRow(row: String): Candle? {
            val fields = row.split(',')
            fun number(index: Int) = fields.getOrNull(index)?.trim()?.toDoubleOrNull()
                ?.takeIf { it.isFinite() && it > 0.0 }

            val seconds = number(timestamp) ?: return null
            if (seconds % 1.0 != 0.0 || seconds >= Long.MAX_VALUE.toDouble()) return null
            val start = number(open) ?: return null
            val end = number(close) ?: return null
            val top = number(high)
            val bottom = number(low)
            if (strict && (top == null || bottom == null)) return null
            return Candle(
                timestamp = seconds.toLong(),
                open = start,
                high = maxOf(top ?: start, start, end),
                low = minOf(bottom ?: start, start, end),
                close = end
            )
        }

        // A skipped or reordered row would change the duration of a simulated order.
        val candles = mutableListOf<Candle>()
        for (row in reader.lineSequence()) {
            if (row.isEmpty()) continue
            val candle = parseRow(row)
            if (candle == null) {
                if (strict) return emptyList()
                continue
            }
            if (strict && candles.isNotEmpty() && candle.timestamp - candles.last().timestamp != 60L) {
                return emptyList()
            }
            candles += candle
        }
        return if (strict) candles else candles.sortedBy { it.timestamp }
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
        initialDeposit: Double = 1000.0,
        mlThreshold: Float = 0.60f,
        maxMartingaleSteps: Int = 7,
        stopLoss: Double = 0.0,
        takeProfit: Double = 0.0
    ): BacktestSummary {
        require(fastPeriod > 0 && slowPeriod > 0) { "SMA periods must be positive." }
        require(strategy != StrategyType.SMA_CROSSOVER || fastPeriod < slowPeriod) {
            "The fast SMA period must be shorter than the slow period."
        }
        require(expirationCandles > 0) { "Expiry must be at least one candle." }
        require(payoutRate in 0.0..1.0) { "Payout must be between 0% and 100%." }
        require(baseStake.isFinite() && baseStake >= 0.01) { "Base stake must be at least one cent." }
        require(mlThreshold in 0.50f..1.0f) { "Indicator threshold must be between 50% and 100%." }
        require(martingaleMultiplier.isFinite() && martingaleMultiplier >= 1) { "Multiplier must be at least 1." }
        require(maxMartingaleSteps > 0) { "Martingale must have at least one step." }

        val limits = TradeLimits(initialDeposit, stopLoss, takeProfit)
        val startingBalance = roundMoney(initialDeposit)
        if (candles.size < MIN_CANDLES) return summarize(fileName, startingBalance, emptyList(), null)

        val signals = TechnicalIndicators.signals(strategy, candles, fastPeriod, slowPeriod, mlThreshold)
        val trades = mutableListOf<BacktestTrade>()
        var balance = startingBalance
        val plan = StakePlan(baseStake, martingaleMultiplier, if (useMartingale) maxMartingaleSteps else 1)
        var stake = plan.first
        var stopReason = limits.blockReason(balance, stake.amount)
        var index = FIRST_ENTRY
        while (stopReason == null && index < candles.size - expirationCandles) {
            val signal = signals[index]
            if (signal == null) {
                index++
                continue
            }

            val entry = candles[index]
            // The next decision can use the expiry candle, but no candle before it.
            index += expirationCandles
            val expiry = candles[index]
            val outcome = signal.outcome(entry.close, expiry.close)
            val profit = outcome.profitLoss(stake.amount, payoutRate)
            val nextBalance = balance + profit
            require(nextBalance.isFinite()) { "The simulated balance exceeds the supported range." }
            balance = roundMoney(nextBalance)
            trades += BacktestTrade(
                entryTime = entry.timestamp,
                expiryTime = expiry.timestamp,
                type = signal,
                entryPrice = entry.close,
                closePrice = expiry.close,
                stake = stake.amount,
                profitLoss = profit,
                balanceAfter = balance,
                status = outcome,
                martingaleStep = stake.step
            )

            stake = plan.next(stake, outcome, balance)
            // The final expiry can reach a limit even when there are no candles left.
            stopReason = limits.blockReason(balance, stake.amount)
        }
        return summarize(fileName, startingBalance, trades, stopReason)
    }

    private fun summarize(
        fileName: String,
        initialDeposit: Double,
        trades: List<BacktestTrade>,
        stopReason: EntryBlock?
    ): BacktestSummary {
        var wins = 0
        var losses = 0
        var draws = 0
        var streak = 0
        var longestStreak = 0
        var peak = initialDeposit
        var maxDrawdown = 0.0

        for (trade in trades) {
            peak = maxOf(peak, trade.balanceAfter)
            maxDrawdown = maxOf(maxDrawdown, peak - trade.balanceAfter)
            when (trade.status) {
                TradeStatus.WON -> {
                    wins++
                    streak = 0
                }
                TradeStatus.LOST -> {
                    losses++
                    streak++
                    longestStreak = maxOf(longestStreak, streak)
                }
                TradeStatus.DRAW -> draws++
                TradeStatus.ACTIVE, TradeStatus.CANCELLED -> error("Backtest trades must be settled.")
            }
        }

        val code = fileName.substringBefore('_')
        val balance = trades.lastOrNull()?.balanceAfter ?: initialDeposit
        return BacktestSummary(
            fileName = fileName,
            symbol = if (code.endsWith("OTC")) code.removeSuffix("OTC") + " (OTC)" else code,
            totalOrders = trades.size,
            wins = wins,
            draws = draws,
            losses = losses,
            winRate = if (trades.isEmpty()) 0.0 else wins.toDouble() / trades.size * 100,
            netProfit = roundMoney(balance - initialDeposit),
            simulatedBalance = balance,
            maxDrawdown = roundMoney(maxDrawdown),
            longestLossStreak = longestStreak,
            trades = trades,
            stopReason = stopReason
        )
    }
}
