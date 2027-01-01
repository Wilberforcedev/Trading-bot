package com.example.tradingbot.engine

import android.content.Context
import android.database.sqlite.SQLiteException
import android.util.Log
import com.example.tradingbot.data.TradingRepository
import com.example.tradingbot.indicators.TechnicalIndicators
import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.Candle
import com.example.tradingbot.model.IndicatorValues
import com.example.tradingbot.model.MarketSymbol
import com.example.tradingbot.model.MarketSymbols
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeLimits
import com.example.tradingbot.model.TradeStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

data class AccountNotice(val text: String, val canRetry: Boolean = false)

/** Runs simulated ticks and keeps at most one order open across manual and automatic entries. */
class LiveTradingEngine(
    private val context: Context,
    private val repository: TradingRepository,
    private val scope: CoroutineScope
) {
    private val config get() = repository.botConfig.value
    private var market = SimulatedMarket(MarketSymbols.find(config.selectedSymbol))
    private var lastAutomaticEntry = 0L
    private var nextSignalCheck = 0L
    private var pendingSettlement: Trade? = null

    private val _accountReady = MutableStateFlow(false)
    val accountReady = _accountReady.asStateFlow()

    private val _accountMessage = MutableStateFlow<AccountNotice?>(null)
    val accountMessage = _accountMessage.asStateFlow()

    private val _candles = MutableStateFlow<List<Candle>>(emptyList())
    val candles = _candles.asStateFlow()

    private val _currentPrice = MutableStateFlow(market.price)
    val currentPrice = _currentPrice.asStateFlow()

    private val _activeTrades = MutableStateFlow<List<Trade>>(emptyList())
    val activeTrades = _activeTrades.asStateFlow()

    private val _isBotRunning = MutableStateFlow(false)
    val isBotRunning = _isBotRunning.asStateFlow()

    private var plan = StakePlan(config)
    private var resetDuringTrade = false
    private val _currentStake = MutableStateFlow(config.baseStake)
    val currentStake = _currentStake.asStateFlow()

    private val _martingaleStep = MutableStateFlow(1)
    val martingaleStep = _martingaleStep.asStateFlow()

    private val _indicatorValues = MutableStateFlow(IndicatorValues())
    val indicatorValues = _indicatorValues.asStateFlow()

    private val _botLogs = MutableStateFlow<List<String>>(emptyList())
    val botLogs = _botLogs.asStateFlow()

    private val _simulationSpeed = MutableStateFlow(1)
    val simulationSpeed = _simulationSpeed.asStateFlow()

    init {
        scope.launch(worker) {
            // A second activity must not cancel another window's running simulation.
            if (session.isLocked) notifyUser("Waiting for the other simulator window to close.")
            session.withLock(owner = this@LiveTradingEngine) {
                _accountMessage.value = null
                repository.reloadSettings()
                market = SimulatedMarket(MarketSymbols.find(config.selectedSymbol))
                plan = StakePlan(config)
                setStake(plan.first)
                loadHistory()
                restoreAccount()
                try {
                    while (isActive) {
                        delay(1_000L / simulationSpeed.value)
                        if (!accountReady.value) continue
                        val closed = tick(System.currentTimeMillis()) ?: continue
                        saveResult(closed)
                    }
                } finally {
                    _accountReady.value = false
                    repository.close()
                }
            }
        }
    }

    private fun restoreAccount() {
        try {
            val interrupted = repository.restoreAccount()
            if (interrupted > 0) {
                notifyUser("The previous simulation ended with an open order. " +
                    "The order was cancelled and your balance was unchanged.")
            }
            _accountReady.value = true
        } catch (error: SQLiteException) {
            storageError("Could not load the simulator account.", error)
        }
    }

    private fun saveResult(trade: Trade) {
        try {
            repository.recordTrade(trade)
            finishTrade(trade)
            pendingSettlement = null
            _accountReady.value = true
        } catch (error: SQLiteException) {
            // Freeze the first expiry quote. Retrying must not settle at a later price.
            pendingSettlement = trade
            storageError("Could not save the closed trade. Its price is held for retry.", error)
        }
    }

    private fun storageError(message: String, error: SQLiteException) {
        Log.e("TradingSimulator", message, error)
        pauseBot()
        _accountReady.value = false
        _accountMessage.value = AccountNotice(message, canRetry = true)
    }

    private fun notifyUser(message: String) {
        _accountMessage.value = AccountNotice(message)
    }

    fun acknowledgeMessage(notice: AccountNotice) {
        scope.launch(worker) {
            if (!_accountMessage.compareAndSet(notice, null)) return@launch
            if (!notice.canRetry || !session.holdsLock(this@LiveTradingEngine)) return@launch
            val closing = pendingSettlement
            if (closing == null) restoreAccount() else saveResult(closing)
        }
    }

    private fun command(action: () -> Unit) {
        if (!accountReady.value) return
        scope.launch(worker) {
            if (accountReady.value) action()
        }
    }

    fun resetBalance(amount: Double) = command {
        if (isBotRunning.value || activeTrades.value.isNotEmpty()) {
            notifyUser("Pause the bot and wait for the open trade to close before resetting.")
            return@command
        }
        if (amount != config.initialDeposit || !amount.isFinite() || amount <= 0) return@command
        try {
            repository.resetBalance(amount)
            resetStake()
            notifyUser("Virtual balance reset to ${money(amount)}.")
        } catch (error: SQLiteException) {
            storageError("Could not reset the balance. Reload the account to check it.", error)
        }
    }

    fun clearHistory(confirmed: List<Trade>) = command {
        if (repository.trades.value != confirmed) {
            notifyUser("History changed. Review the new orders before clearing it.")
            return@command
        }
        try {
            repository.clearHistory()
            notifyUser("History cleared. Your balance is unchanged.")
        } catch (error: SQLiteException) {
            Log.e("TradingSimulator", "Failed to clear history", error)
            notifyUser("Could not clear history. Please try again.")
        }
    }

    fun updateConfig(settings: BotConfig) = command {
        repository.updateConfig(settings.copy(selectedSymbol = market.symbol.code))
        val updated = StakePlan(settings)
        if (plan != updated) {
            plan = updated
            resetStake()
        }
        if (isBotRunning.value && activeTrades.value.isEmpty()) checkEntryLimits()
    }

    fun setSimulationSpeed(speed: Int) = command {
        if (activeTrades.value.isEmpty()) _simulationSpeed.value = speed.coerceIn(1, 5)
    }

    fun setSymbol(symbol: MarketSymbol) = command {
        if (symbol.code == market.symbol.code || activeTrades.value.isNotEmpty()) return@command
        market = SimulatedMarket(symbol)
        repository.updateConfig(config.copy(selectedSymbol = symbol.code))
        loadHistory()
    }

    private fun loadHistory() {
        val symbol = market.symbol
        val file = SEED_FILES[symbol.code.substringBefore(' ')]
        val history = file?.let { BacktestEngine.loadCandlesFromAsset(context, it).takeLast(60) }
            .orEmpty().ifEmpty { market.generateHistory(System.currentTimeMillis()) }

        market.startCandle(history.last().close)
        _currentPrice.value = market.price
        updateCandles(history)
        log("Switched to ${symbol.code} (${(symbol.payoutRate * 100).toInt()}% payout)")
    }

    private fun tick(now: Long): Trade? {
        val closed = market.tick(now)
        _currentPrice.value = market.price
        if (closed != null) updateCandles((candles.value + closed).takeLast(80))

        val trade = activeTrades.value.firstOrNull()
        if (trade == null) {
            if (isBotRunning.value) checkSignal(now)
            return null
        }
        if (now < trade.closeTime) return null
        return trade.settle(market.price, market.symbol.payoutRate)
    }

    private fun updateCandles(history: List<Candle>) {
        _candles.value = history
        val settings = config
        _indicatorValues.value = TechnicalIndicators.computeIndicators(
            history, settings.fastSmaPeriod, settings.slowSmaPeriod
        )
    }

    fun startBot() = command {
        if (isBotRunning.value || !checkEntryLimits()) return@command
        _isBotRunning.value = true
        nextSignalCheck = System.currentTimeMillis() + 2_000L / simulationSpeed.value
        log("Bot started with ${config.strategy.displayName}")
    }

    fun stopBot() = command { pauseBot() }

    private fun pauseBot() {
        if (!isBotRunning.value) return
        _isBotRunning.value = false
        log("Bot paused.")
    }

    private fun checkSignal(now: Long) {
        if (now < nextSignalCheck) return
        nextSignalCheck = now + 2_000L / simulationSpeed.value
        val settings = config
        val cooldown = settings.cooldownSeconds * 1_000L / simulationSpeed.value
        if (now - lastAutomaticEntry < cooldown) return

        val signal = TechnicalIndicators.evaluateSignal(
            settings.strategy,
            candles.value,
            settings.fastSmaPeriod,
            settings.slowSmaPeriod,
            settings.mlThreshold
        ) ?: return

        openTrade(signal, automatic = true)
    }

    fun executeManualTrade(signal: SignalType) = command {
        if (activeTrades.value.isNotEmpty()) {
            log("Wait for the current trade to settle before placing another.")
            return@command
        }
        openTrade(signal, automatic = false)
    }

    private fun checkEntryLimits(): Boolean {
        val reason = TradeLimits(config).blockReason(repository.balance.value, currentStake.value)
            ?: return true
        pauseBot()
        log(reason.description)
        notifyUser(reason.description)
        return false
    }

    private fun openTrade(signal: SignalType, automatic: Boolean) {
        if (!checkEntryLimits()) return
        val stake = currentStake.value
        val now = System.currentTimeMillis()
        val settings = config
        val trade = Trade(
            id = UUID.randomUUID().toString(),
            symbol = market.symbol.code,
            type = signal,
            stake = stake,
            entryPrice = market.price,
            openTime = now,
            closeTime = now + settings.expirationSeconds * 1_000L / simulationSpeed.value,
            status = TradeStatus.ACTIVE,
            martingaleStep = martingaleStep.value,
            strategy = settings.strategy
        )
        try {
            repository.openTrade(trade)
        } catch (error: SQLiteException) {
            storageError("Could not open the order. Reload the account before trying again.", error)
            return
        }
        if (automatic) lastAutomaticEntry = now
        _activeTrades.value = listOf(trade)
        val source = if (automatic) "BOT" else "MANUAL"
        val price = "%.5f".format(Locale.US, trade.entryPrice)
        log("$source $signal on ${trade.symbol} @ $price | ${money(stake)} (step ${trade.martingaleStep})")
    }

    private fun finishTrade(trade: Trade) {
        // A reset changes the next stake, never the amount on an existing order.
        if (!resetDuringTrade) {
            val placed = Stake(trade.stake, trade.martingaleStep)
            setStake(plan.next(placed, trade.status, repository.balance.value))
        }
        resetDuringTrade = false
        val result = when (trade.status) {
            TradeStatus.WON -> "won +${money(trade.profitLoss)}"
            TradeStatus.LOST -> "lost -${money(trade.stake)}"
            TradeStatus.DRAW -> "ended in a draw"
            TradeStatus.ACTIVE, TradeStatus.CANCELLED -> error("Trade has no result")
        }
        log("${trade.type} $result. Step ${martingaleStep.value} at ${money(currentStake.value)}.")
        _activeTrades.value = emptyList()
        // Use the settled balance and the next step, including any reset requested at expiry.
        if (isBotRunning.value) checkEntryLimits()
    }

    fun resetMartingale() = command { resetStake() }

    private fun resetStake() {
        resetDuringTrade = activeTrades.value.isNotEmpty()
        setStake(plan.first)
        log("Martingale reset to step 1 (${money(currentStake.value)})")
    }

    private fun setStake(stake: Stake) {
        _martingaleStep.value = stake.step
        _currentStake.value = stake.amount
    }

    private fun money(amount: Double) = "$" + "%.2f".format(Locale.US, amount)

    private fun log(message: String) {
        val time = LocalTime.now().format(LOG_TIME)
        _botLogs.value = listOf("[$time] $message") + botLogs.value.take(99)
    }

    private companion object {
        // Ticks, button actions and database writes run in order, off the UI thread.
        @OptIn(ExperimentalCoroutinesApi::class)
        val worker = Dispatchers.IO.limitedParallelism(1)
        val session = Mutex()

        val LOG_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
        val SEED_FILES = mapOf(
            "AUD/CAD" to "AUDCADOTC_2024_2_2_18.csv",
            "AUD/CHF" to "AUDCHFOTC_2024_2_2_18.csv",
            "EUR/GBP" to "EURGBPOTC_2024_2_5_12.csv",
            "EUR/JPY" to "EURJPYOTC_2024_2_5_12.csv",
            "EUR/NZD" to "EURNZDOTC_2024_2_5_12.csv",
            "CAD/CHF" to "CADCHFOTC_2024_2_6_19.csv"
        )
    }
}
