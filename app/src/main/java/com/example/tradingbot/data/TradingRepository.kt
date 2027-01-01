package com.example.tradingbot.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.roundMoney
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val BALANCE_KEY = "account_balance"

class TradingRepository(context: Context) {
    private val db = TradingDatabaseHelper(context)
    private val prefs = context.getSharedPreferences("trading_bot_prefs", Context.MODE_PRIVATE)

    private val _botConfig = MutableStateFlow(prefs.readConfig())
    private val _balance = MutableStateFlow(0.0)
    private val _trades = MutableStateFlow<List<Trade>>(emptyList())

    val botConfig = _botConfig.asStateFlow()
    val balance = _balance.asStateFlow()
    val trades = _trades.asStateFlow()

    // The terminal serializes account operations on its IO dispatcher.
    fun restoreAccount(): Int {
        val deposit = botConfig.value.initialDeposit
        val saved = prefs.amount(BALANCE_KEY, deposit).takeIf { it.isFinite() && it >= 0.0 } ?: deposit
        val account = db.restore(saved)
        _balance.value = account.balance
        _trades.value = account.history
        return account.interrupted
    }

    fun openTrade(trade: Trade) = db.openTrade(trade)

    fun recordTrade(trade: Trade) {
        _balance.value = db.settle(trade)
        _trades.value = listOf(trade) + trades.value.filterNot { it.id == trade.id }
    }

    fun clearHistory() {
        db.clearHistory()
        _trades.value = emptyList()
    }

    fun resetBalance(amount: Double) {
        db.resetBalance(amount)
        _balance.value = roundMoney(amount)
    }

    fun close() = db.close()

    fun reloadSettings() {
        _botConfig.value = prefs.readConfig()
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

// Use the decimal text of legacy floats so 2.2 stays 2.2 at a stake limit.
private fun SharedPreferences.amount(key: String, default: Double): Double =
    getFloat(key, default.toFloat()).toString().toDouble()

private fun SharedPreferences.savedLimit(key: String, default: Double): Double {
    val value = amount(key, default)
    return if (value.isFinite() && (value == 0.0 || value >= 0.01)) roundMoney(value) else default
}

private fun SharedPreferences.readConfig(): BotConfig {
    val defaults = BotConfig()
    return BotConfig(
        initialDeposit = amount("initialDeposit", defaults.initialDeposit)
            .takeIf { it.isFinite() && it >= 0.01 } ?: defaults.initialDeposit,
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
        stopLoss = savedLimit("stopLoss", defaults.stopLoss),
        takeProfit = savedLimit("takeProfit", defaults.takeProfit)
    )
}
