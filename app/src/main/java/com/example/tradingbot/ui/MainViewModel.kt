package com.example.tradingbot.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.tradingbot.data.TradingRepository
import com.example.tradingbot.engine.AccountNotice
import com.example.tradingbot.engine.BacktestEngine
import com.example.tradingbot.engine.LiveTradingEngine
import com.example.tradingbot.model.BacktestSummary
import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.MarketSymbol
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.StrategyType
import com.example.tradingbot.model.Trade
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TradingRepository(application)
    private val terminal = LiveTradingEngine(application, repository, viewModelScope)

    val balance = repository.balance
    val trades = repository.trades
    val botConfig = repository.botConfig

    val accountReady = terminal.accountReady
    val accountMessage = terminal.accountMessage
    val candles = terminal.candles
    val currentPrice = terminal.currentPrice
    val activeTrades = terminal.activeTrades
    val isBotRunning = terminal.isBotRunning
    val currentStake = terminal.currentStake
    val martingaleStep = terminal.martingaleStep
    val indicatorValues = terminal.indicatorValues
    val botLogs = terminal.botLogs
    val simulationSpeed = terminal.simulationSpeed

    private val _availableDatasets = MutableStateFlow<List<String>>(emptyList())
    private val _selectedDataset = MutableStateFlow("")
    private val _backtestResult = MutableStateFlow<BacktestSummary?>(null)
    private val _batchBacktestResults = MutableStateFlow<List<BacktestSummary>>(emptyList())
    private val _isBacktesting = MutableStateFlow(false)
    private val _backtestError = MutableStateFlow<String?>(null)
    private val _backtestProgress = MutableStateFlow(0f)
    private val _lastBacktestSettings = MutableStateFlow<String?>(null)
    private var backtestJob: Job? = null

    val availableDatasets = _availableDatasets.asStateFlow()
    val selectedDataset = _selectedDataset.asStateFlow()
    val backtestResult = _backtestResult.asStateFlow()
    val batchBacktestResults = _batchBacktestResults.asStateFlow()
    val isBacktesting = _isBacktesting.asStateFlow()
    val backtestError = _backtestError.asStateFlow()
    val backtestProgress = _backtestProgress.asStateFlow()
    val lastBacktestSettings = _lastBacktestSettings.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val files = BacktestEngine.getAvailableDatasets(application)
            _selectedDataset.value = files.firstOrNull().orEmpty()
            _availableDatasets.value = files
        }
    }

    fun startBot() = terminal.startBot()
    fun stopBot() = terminal.stopBot()
    fun setSimulationSpeed(speed: Int) = terminal.setSimulationSpeed(speed)
    fun executeManualTrade(signal: SignalType) = terminal.executeManualTrade(signal)
    fun resetMartingale() = terminal.resetMartingale()
    fun updateConfig(config: BotConfig) = terminal.updateConfig(config)

    fun setSymbol(symbol: MarketSymbol) = terminal.setSymbol(symbol)
    fun clearTradeHistory(confirmed: List<Trade>) = terminal.clearHistory(confirmed)
    fun resetBalance(amount: Double) = terminal.resetBalance(amount)
    fun acknowledgeMessage(notice: AccountNotice) = terminal.acknowledgeMessage(notice)

    fun setSelectedDataset(fileName: String) {
        _selectedDataset.value = fileName
    }

    /** A null file runs the same settings over every available dataset. */
    fun runBacktest(
        fileName: String?,
        strategy: StrategyType,
        fastPeriod: Int,
        slowPeriod: Int,
        expiration: Int,
        useMartingale: Boolean
    ) {
        val files = if (fileName == null) availableDatasets.value else listOf(fileName)
        if (files.isEmpty() || !_isBacktesting.compareAndSet(false, true)) return

        val request = BacktestRequest(
            config = botConfig.value.copy(
                strategy = strategy,
                fastSmaPeriod = fastPeriod,
                slowSmaPeriod = slowPeriod
            ),
            expiration = expiration,
            useMartingale = useMartingale
        )
        _backtestResult.value = null
        _batchBacktestResults.value = emptyList()
        _lastBacktestSettings.value = null
        _backtestError.value = null
        _backtestProgress.value = 0f

        backtestJob = viewModelScope.launch {
            try {
                val results = files.mapIndexed { index, file ->
                    ensureActive()
                    val candles = withContext(Dispatchers.IO) {
                        BacktestEngine.loadCandlesFromAsset(getApplication(), file)
                    }
                    val result = withContext(Dispatchers.Default) { request.replay(file, candles) }
                    _backtestProgress.value = (index + 1f) / files.size
                    result
                }
                // Publish only complete runs so cancellation cannot leave a partial batch report.
                _lastBacktestSettings.value = request.description()
                if (fileName == null) {
                    _batchBacktestResults.value = results
                } else {
                    _backtestResult.value = results.single()
                }
            } catch (error: IllegalArgumentException) {
                _backtestError.value = error.message ?: "Check the backtest settings and try again."
            } finally {
                _isBacktesting.value = false
            }
        }
    }

    fun cancelBacktest() {
        if (!isBacktesting.value) return
        backtestJob?.cancel()
        _backtestProgress.value = 0f
    }
}
