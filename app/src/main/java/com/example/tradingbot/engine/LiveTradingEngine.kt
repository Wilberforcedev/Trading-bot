package com.example.tradingbot.engine

import android.content.Context
import com.example.tradingbot.data.TradingRepository
import com.example.tradingbot.indicators.TechnicalIndicators
import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.Candle
import com.example.tradingbot.model.IndicatorValues
import com.example.tradingbot.model.MarketSymbol
import com.example.tradingbot.model.MarketSymbols
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** Runs simulated ticks and keeps at most one order open across manual and automatic entries. */
class LiveTradingEngine(
    private val context: Context,
    private val repository: TradingRepository,
    private val scope: CoroutineScope
) {
    private val config get() = repository.botConfig.value
    private var market = SimulatedMarket(MarketSymbols.find(config.selectedSymbol))
    private var botJob: Job? = null
    private var lastAutomaticEntry = 0L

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
        loadHistory()
        // The ticker also settles manual orders while the bot is paused.
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(1_000L / simulationSpeed.value)
                val settled = tick(System.currentTimeMillis()) ?: continue
                // Keep the order open until the new balance is available for the next entry.
                repository.recordTrade(settled)
                finishTrade(settled)
            }
        }
    }

    @Synchronized
    fun updateConfig(settings: BotConfig) {
        repository.updateConfig(settings)
        val updated = StakePlan(settings)
        if (plan != updated) {
            plan = updated
            resetMartingale()
        }
    }

    fun setSimulationSpeed(speed: Int) {
        _simulationSpeed.value = speed.coerceIn(1, 5)
    }

    @Synchronized
    fun setSymbol(symbol: MarketSymbol): Boolean {
        if (symbol.code == market.symbol.code) return true
        if (activeTrades.value.isNotEmpty()) {
            log("Wait for the open trade to settle before switching markets.")
            return false
        }
        market = SimulatedMarket(symbol)
        loadHistory()
        return true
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

    @Synchronized
    private fun tick(now: Long): Trade? {
        val closed = market.tick(now)
        _currentPrice.value = market.price
        if (closed != null) updateCandles((candles.value + closed).takeLast(80))

        val trade = activeTrades.value.firstOrNull() ?: return null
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

    @Synchronized
    fun startBot() {
        if (isBotRunning.value) return
        _isBotRunning.value = true
        log("Bot started with ${config.strategy.displayName}")
        botJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(2_000L / simulationSpeed.value)
                checkSignal()
            }
        }
    }

    @Synchronized
    fun stopBot() {
        _isBotRunning.value = false
        botJob?.cancel()
        botJob = null
        log("Bot paused.")
    }

    @Synchronized
    private fun checkSignal() {
        if (!isBotRunning.value || activeTrades.value.isNotEmpty()) return
        val settings = config
        val now = System.currentTimeMillis()
        val cooldown = settings.cooldownSeconds * 1_000L / simulationSpeed.value
        if (now - lastAutomaticEntry < cooldown) return

        val signal = TechnicalIndicators.evaluateSignal(
            settings.strategy,
            candles.value,
            settings.fastSmaPeriod,
            settings.slowSmaPeriod,
            settings.mlThreshold
        ) ?: return

        lastAutomaticEntry = now
        openTrade(signal, automatic = true)
    }

    @Synchronized
    fun executeManualTrade(signal: SignalType) {
        if (activeTrades.value.isNotEmpty()) {
            log("Wait for the current trade to settle before placing another.")
            return
        }
        openTrade(signal, automatic = false)
    }

    private fun openTrade(signal: SignalType, automatic: Boolean) {
        val stake = currentStake.value
        val balance = repository.balance.value
        if (!stake.isFinite() || stake <= 0 || !balance.isFinite() || stake > balance) {
            log("Cannot place a ${money(stake)} trade with a balance of ${money(balance)}.")
            if (automatic) stopBot()
            return
        }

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
        _activeTrades.value = listOf(trade)
        val source = if (automatic) "BOT" else "MANUAL"
        val price = "%.5f".format(Locale.US, trade.entryPrice)
        log("$source $signal on ${trade.symbol} @ $price | ${money(stake)} (step ${trade.martingaleStep})")
    }

    @Synchronized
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
            TradeStatus.ACTIVE -> error("Cannot settle an open trade")
        }
        log("${trade.type} $result. Step ${martingaleStep.value} at ${money(currentStake.value)}.")
        _activeTrades.value = emptyList()
    }

    @Synchronized
    fun resetMartingale() {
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
