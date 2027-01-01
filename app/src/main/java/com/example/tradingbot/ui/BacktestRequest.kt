package com.example.tradingbot.ui

import com.example.tradingbot.engine.BacktestEngine
import com.example.tradingbot.model.BacktestSummary
import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.Candle
import com.example.tradingbot.model.StrategyType
import java.util.Locale
import kotlin.math.roundToInt

/** The form remains editable while an earlier run is on screen. */
internal data class BacktestRequest(
    val config: BotConfig,
    val expiration: Int,
    val useMartingale: Boolean
) {
    fun description(): String {
        val strategy = when (config.strategy) {
            StrategyType.SMA_CROSSOVER -> "SMA ${config.fastSmaPeriod}/${config.slowSmaPeriod}"
            StrategyType.PRICE_ACTION_TREND -> config.strategy.displayName
            StrategyType.ML_ENSEMBLE -> "Ensemble ${(config.mlThreshold * 100).roundToInt()}%"
        }
        val stakes = if (useMartingale) {
            val multiplier = "%.1f".format(Locale.US, config.martingaleMultiplier)
            "${money(config.baseStake)} × $multiplier, up to ${config.maxMartingaleSteps} steps"
        } else {
            "Fixed ${money(config.baseStake)}"
        }
        val payout = (config.payoutPercentage * 100).roundToInt()
        fun limit(amount: Double) = if (amount == 0.0) "Off" else money(amount)
        return "$strategy · $expiration min · $payout% payout\n" +
            "$stakes · Start ${money(config.initialDeposit)}\n" +
            "Stop loss ${limit(config.stopLoss)} · Take profit ${limit(config.takeProfit)}"
    }

    fun replay(file: String, candles: List<Candle>): BacktestSummary {
        require(candles.isNotEmpty()) {
            "Could not read $file. Check the columns, prices and one-minute timestamps."
        }
        require(candles.size >= BacktestEngine.MIN_CANDLES) {
            "$file needs at least ${BacktestEngine.MIN_CANDLES} valid candles."
        }
        return BacktestEngine.runBacktest(
            fileName = file,
            candles = candles,
            strategy = config.strategy,
            fastPeriod = config.fastSmaPeriod,
            slowPeriod = config.slowSmaPeriod,
            expirationCandles = expiration,
            payoutRate = config.payoutPercentage,
            baseStake = config.baseStake,
            useMartingale = useMartingale,
            martingaleMultiplier = config.martingaleMultiplier,
            initialDeposit = config.initialDeposit,
            mlThreshold = config.mlThreshold,
            maxMartingaleSteps = config.maxMartingaleSteps,
            stopLoss = config.stopLoss,
            takeProfit = config.takeProfit
        )
    }
}
