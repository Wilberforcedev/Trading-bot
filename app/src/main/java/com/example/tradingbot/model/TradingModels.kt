package com.example.tradingbot.model

enum class SignalType {
    CALL,
    PUT;

    fun outcome(entryPrice: Double, closePrice: Double): TradeStatus = when {
        closePrice == entryPrice -> TradeStatus.DRAW
        this == CALL && closePrice > entryPrice -> TradeStatus.WON
        this == PUT && closePrice < entryPrice -> TradeStatus.WON
        else -> TradeStatus.LOST
    }
}

enum class TradeStatus {
    ACTIVE,
    WON,
    LOST,
    DRAW,
    CANCELLED;

    fun profitLoss(stake: Double, payoutRate: Double): Double = when (this) {
        WON -> multiplyMoney(stake, payoutRate)
        LOST -> -roundMoney(stake)
        DRAW, ACTIVE, CANCELLED -> 0.0
    }
}

// Enum names are stored in preferences and trade history.
enum class StrategyType(val displayName: String, val description: String) {
    SMA_CROSSOVER(
        "SMA Crossover",
        "The fast average crosses the slow average and the last three closes move in the same direction."
    ),
    PRICE_ACTION_TREND(
        "Price Action Trend",
        "Three rising closes give a CALL signal. Three falling closes give a PUT signal."
    ),
    ML_ENSEMBLE(
        "Indicator Ensemble",
        "Combines the Awesome Oscillator, Parabolic SAR, CCI and MACD into a weighted score."
    )
}

data class Candle(
    val timestamp: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double = 0.0
)

data class Trade(
    val id: String,
    val symbol: String,
    val type: SignalType,
    val stake: Double,
    val entryPrice: Double,
    val closePrice: Double? = null,
    val openTime: Long,
    val closeTime: Long,
    val status: TradeStatus,
    val profitLoss: Double = 0.0,
    val martingaleStep: Int = 1,
    val strategy: StrategyType = StrategyType.SMA_CROSSOVER
) {
    fun settle(price: Double, payoutRate: Double): Trade {
        val outcome = type.outcome(entryPrice, price)
        return copy(
            closePrice = price,
            status = outcome,
            profitLoss = outcome.profitLoss(stake, payoutRate)
        )
    }
}

data class BotConfig(
    val initialDeposit: Double = 1200.0,
    val baseStake: Double = 1.0,
    val martingaleMultiplier: Double = 2.0,
    val maxMartingaleSteps: Int = 7,
    val payoutPercentage: Double = 0.92,
    val expirationSeconds: Int = 60,
    val cooldownSeconds: Int = 55,
    val selectedSymbol: String = "EUR/USD",
    val strategy: StrategyType = StrategyType.SMA_CROSSOVER,
    val fastSmaPeriod: Int = 3,
    val slowSmaPeriod: Int = 8,
    val mlThreshold: Float = 0.60f,
    val stopLoss: Double = 500.0,
    val takeProfit: Double = 1000.0
)

data class IndicatorValues(
    val fastSma: Double? = null,
    val slowSma: Double? = null,
    val awesomeOscillator: Double? = null,
    val cci: Double? = null,
    val macd: Double? = null,
    val macdSignal: Double? = null,
    val psar: Double? = null,
    val mlCallProbability: Float = 0.50f,
    val mlPutProbability: Float = 0.50f
) {
    fun ensembleSignal(threshold: Float): SignalType? = when {
        mlPutProbability >= threshold -> SignalType.PUT
        mlCallProbability >= threshold -> SignalType.CALL
        else -> null
    }
}

// CSV timestamps use Unix seconds. The terminal's Trade timestamps use milliseconds.
data class BacktestTrade(
    val entryTime: Long,
    val expiryTime: Long,
    val type: SignalType,
    val entryPrice: Double,
    val closePrice: Double,
    val stake: Double,
    val profitLoss: Double,
    val balanceAfter: Double,
    val status: TradeStatus,
    val martingaleStep: Int
)

data class BacktestSummary(
    val fileName: String,
    val symbol: String,
    val totalOrders: Int,
    val wins: Int,
    val draws: Int,
    val losses: Int,
    val winRate: Double,
    val netProfit: Double,
    val simulatedBalance: Double,
    val maxDrawdown: Double = 0.0,
    val longestLossStreak: Int = 0,
    val trades: List<BacktestTrade> = emptyList(),
    val stopReason: EntryBlock? = null
)
