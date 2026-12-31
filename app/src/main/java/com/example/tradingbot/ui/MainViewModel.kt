package com.example.tradingbot.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.tradingbot.data.TradingRepository
import com.example.tradingbot.engine.BacktestEngine
import com.example.tradingbot.engine.LiveTradingEngine
import com.example.tradingbot.model.BacktestSummary
import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.MarketSymbol
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.StrategyType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TradingRepository(application)
    private val terminal = LiveTradingEngine(application, repository, viewModelScope)

    val balance = repository.balance
    val trades = repository.trades
    val botConfig = repository.botConfig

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

    val availableDatasets = _availableDatasets.asStateFlow()
    val selectedDataset = _selectedDataset.asStateFlow()
    val backtestResult = _backtestResult.asStateFlow()
    val batchBacktestResults = _batchBacktestResults.asStateFlow()
    val isBacktesting = _isBacktesting.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            repository.loadHistory()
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
    fun updateConfig(config: BotConfig) = repository.updateConfig(config)

    fun setSymbol(symbol: MarketSymbol) {
        if (terminal.setSymbol(symbol)) {
            updateConfig(botConfig.value.copy(selectedSymbol = symbol.code))
        }
    }

    fun clearTradeHistory() {
        viewModelScope.launch(Dispatchers.IO) { repository.clearHistory() }
    }

    fun resetBalance(amount: Double) {
        repository.resetBalance(amount)
        terminal.resetMartingale()
    }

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

        val settings = botConfig.value
        if (fileName == null) {
            _batchBacktestResults.value = emptyList()
        } else {
            _backtestResult.value = null
        }

        viewModelScope.launch(Dispatchers.Default) {
            try {
                val results = files.mapNotNull { file ->
                    ensureActive()
                    val candles = BacktestEngine.loadCandlesFromAsset(getApplication(), file)
                    if (fileName == null && candles.size < BacktestEngine.MIN_CANDLES) {
                        return@mapNotNull null
                    }
                    BacktestEngine.runBacktest(
                        fileName = file,
                        candles = candles,
                        strategy = strategy,
                        fastPeriod = fastPeriod,
                        slowPeriod = slowPeriod,
                        expirationCandles = expiration,
                        payoutRate = settings.payoutPercentage,
                        baseStake = settings.baseStake,
                        useMartingale = useMartingale,
                        martingaleMultiplier = settings.martingaleMultiplier,
                        initialDeposit = settings.initialDeposit
                    )
                }
                if (fileName == null) {
                    _batchBacktestResults.value = results
                } else {
                    _backtestResult.value = results.singleOrNull()
                }
            } finally {
                _isBacktesting.value = false
            }
        }
    }
}
