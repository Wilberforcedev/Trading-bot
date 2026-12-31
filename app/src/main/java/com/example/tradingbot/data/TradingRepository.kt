package com.example.tradingbot.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.Trade
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val BALANCE_KEY = "account_balance"

class TradingRepository(context: Context) {
    private val db = TradingDatabaseHelper(context)
    private val prefs = context.getSharedPreferences("trading_bot_prefs", Context.MODE_PRIVATE)

    private val _botConfig = MutableStateFlow(prefs.readConfig())
    private val _balance = MutableStateFlow(prefs.amount(BALANCE_KEY, _botConfig.value.initialDeposit))
    private val _trades = MutableStateFlow<List<Trade>>(emptyList())

    val botConfig = _botConfig.asStateFlow()
    val balance = _balance.asStateFlow()
    val trades = _trades.asStateFlow()

    // Keep history changes in order if a trade closes while the user clears history.
    @Synchronized
    fun loadHistory() {
        _trades.value = db.getAllTrades()
    }

    @Synchronized
    fun recordTrade(trade: Trade) {
        db.insertTrade(trade)
        updateBalance(balance.value + trade.profitLoss)
        loadHistory()
    }

    @Synchronized
    fun clearHistory() {
        db.clearAllTrades()
        _trades.value = emptyList()
    }

    @Synchronized
    fun resetBalance(amount: Double) = updateBalance(amount)

    private fun updateBalance(amount: Double) {
        prefs.edit { putFloat(BALANCE_KEY, amount.toFloat()) }
        _balance.value = amount
    }

    fun updateConfig(config: BotConfig) {
        prefs.edit {
            putFloat("initialDeposit", config.initialDeposit.toFloat())
            putFloat("baseStake", config.baseStake.toFloat())
            putFloat("martingaleMultiplier", config.martingaleMultiplier.toFloat())
            putInt("maxMartingaleSteps", config.maxMartingaleSteps)
            putFloat("payoutPercentage", config.payoutPercentage.toFloat())
            putInt("expirationSeconds", config.expirationSeconds)
            putInt("cooldownSeconds", config.cooldownSeconds)
            putString("selectedSymbol", config.selectedSymbol)
            putString("strategy", config.strategy.name)
            putInt("fastSmaPeriod", config.fastSmaPeriod)
            putInt("slowSmaPeriod", config.slowSmaPeriod)
            putFloat("mlThreshold", config.mlThreshold)
            putFloat("stopLoss", config.stopLoss.toFloat())
            putFloat("takeProfit", config.takeProfit.toFloat())
        }
        _botConfig.value = config
    }
}

// Existing installations store decimal preferences as floats.
private fun SharedPreferences.amount(key: String, default: Double): Double =
    getFloat(key, default.toFloat()).toDouble()

private fun SharedPreferences.readConfig(): BotConfig {
    val defaults = BotConfig()
    return BotConfig(
        initialDeposit = amount("initialDeposit", defaults.initialDeposit),
        baseStake = amount("baseStake", defaults.baseStake),
        martingaleMultiplier = amount("martingaleMultiplier", defaults.martingaleMultiplier),
        maxMartingaleSteps = getInt("maxMartingaleSteps", defaults.maxMartingaleSteps),
        payoutPercentage = amount("payoutPercentage", defaults.payoutPercentage),
        expirationSeconds = getInt("expirationSeconds", defaults.expirationSeconds),
        cooldownSeconds = getInt("cooldownSeconds", defaults.cooldownSeconds),
        selectedSymbol = getString("selectedSymbol", null) ?: defaults.selectedSymbol,
        strategy = storedStrategy(getString("strategy", null)),
        fastSmaPeriod = getInt("fastSmaPeriod", defaults.fastSmaPeriod),
        slowSmaPeriod = getInt("slowSmaPeriod", defaults.slowSmaPeriod),
        mlThreshold = getFloat("mlThreshold", defaults.mlThreshold),
        stopLoss = amount("stopLoss", defaults.stopLoss),
        takeProfit = amount("takeProfit", defaults.takeProfit)
    )
}
