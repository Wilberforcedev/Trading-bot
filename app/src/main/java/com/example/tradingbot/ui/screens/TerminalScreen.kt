package com.example.tradingbot.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.Candle
import com.example.tradingbot.model.EntryBlock
import com.example.tradingbot.model.IndicatorValues
import com.example.tradingbot.model.MarketSymbol
import com.example.tradingbot.model.MarketSymbols
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.StrategyType
import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeLimits
import com.example.tradingbot.model.TradeStatus
import com.example.tradingbot.model.roundMoney
import com.example.tradingbot.ui.MainViewModel
import com.example.tradingbot.ui.components.NumberChoices
import com.example.tradingbot.ui.components.SectionTitle
import com.example.tradingbot.ui.components.StatItem
import com.example.tradingbot.ui.components.TradingCard
import com.example.tradingbot.ui.components.TradingChart
import com.example.tradingbot.ui.money
import com.example.tradingbot.ui.price
import com.example.tradingbot.ui.signedMoney
import com.example.tradingbot.ui.theme.AccentCyan
import com.example.tradingbot.ui.theme.AccentGold
import com.example.tradingbot.ui.theme.BorderStroke
import com.example.tradingbot.ui.theme.LossRed
import com.example.tradingbot.ui.theme.PrimaryBlue
import com.example.tradingbot.ui.theme.ProfitGreen
import com.example.tradingbot.ui.theme.SurfaceDark
import com.example.tradingbot.ui.theme.SurfaceElevated
import com.example.tradingbot.ui.theme.TextMuted
import com.example.tradingbot.ui.theme.TextPrimary
import com.example.tradingbot.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun TerminalScreen(viewModel: MainViewModel) {
    val config by viewModel.botConfig.collectAsState()
    val balance by viewModel.balance.collectAsState()
    val ready by viewModel.accountReady.collectAsState()
    val running by viewModel.isBotRunning.collectAsState()
    val stake by viewModel.currentStake.collectAsState()
    val step by viewModel.martingaleStep.collectAsState()
    val speed by viewModel.simulationSpeed.collectAsState()
    val candles by viewModel.candles.collectAsState()
    val currentPrice by viewModel.currentPrice.collectAsState()
    val indicators by viewModel.indicatorValues.collectAsState()
    val openTrades by viewModel.activeTrades.collectAsState()
    val logs by viewModel.botLogs.collectAsState()
    val market = MarketSymbols.find(config.selectedSymbol)
    val idle = ready && openTrades.isEmpty()
    val limits = remember(config) { TradeLimits(config) }
    val warning = if (idle) entryWarning(limits, balance, stake, config.baseStake) else null

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AccountHeader(
                balance = balance.takeIf { ready },
                deposit = config.initialDeposit,
                limits = limits,
                running = running,
                step = step,
                stake = stake
            )
        }
        item { MarketPicker(market, idle) { viewModel.setSymbol(it) } }
        item { MarketChart(market, config, candles, currentPrice) }
        item { TechnicalSignals(indicators, config.strategy) }

        if (openTrades.isNotEmpty()) {
            item { SectionTitle("ACTIVE EXPIRING ORDERS (${openTrades.size})") }
            items(openTrades, key = { it.id }) { trade -> ActiveOrder(trade, currentPrice) }
        }
        item {
            TradingControls(
                running = running,
                ready = ready,
                idle = idle,
                warning = warning,
                stake = stake,
                speed = speed,
                onToggle = { if (running) viewModel.stopBot() else viewModel.startBot() },
                onTrade = viewModel::executeManualTrade,
                onSpeedChange = viewModel::setSimulationSpeed,
                onReset = viewModel::resetMartingale
            )
        }
        item { TerminalConsole(logs) }
    }
}

private fun entryWarning(limits: TradeLimits, balance: Double, stake: Double, baseStake: Double): String? {
    val reason = limits.blockReason(balance, stake) ?: return null
    val action = when {
        stake > baseStake && limits.blockReason(balance, baseStake) == null ->
            "Tap Reset Stake to return to ${money(baseStake)}."
        reason == EntryBlock.INSUFFICIENT_BALANCE ->
            "Review the stake in Settings or reset the virtual balance in History."
        reason == EntryBlock.STAKE_EXCEEDS_LIMIT ->
            "Review the stake and stop loss in Settings."
        else -> "Review the limits in Settings or reset the virtual balance in History."
    }
    return "${reason.description} $action"
}

@Composable
private fun AccountHeader(
    balance: Double?,
    deposit: Double,
    limits: TradeLimits,
    running: Boolean,
    step: Int,
    stake: Double
) {
    val net = balance?.let { roundMoney(it - roundMoney(deposit)) }
    val netColor = when {
        net == null || net == 0.0 -> TextPrimary
        net > 0 -> ProfitGreen
        else -> LossRed
    }
    TradingCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SectionTitle("VIRTUAL BALANCE")
                Text(balance?.let(::money) ?: "—", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = TextPrimary)
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BotStatus(running)
                Text("Step $step · ${money(stake)}", fontSize = 12.sp, color = AccentGold)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .horizontalScroll(rememberScrollState())
                .testTag("terminal_balance_limits"),
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)
        ) {
            StatItem("Net vs ${money(deposit)}", net?.let(::signedMoney) ?: "—", netColor)
            StatItem("Minimum balance", limits.lossFloor?.let(::money) ?: "Off", AccentGold)
            StatItem("Target balance", limits.profitTarget?.let(::money) ?: "Off", AccentCyan)
        }
    }
}

@Composable
private fun BotStatus(running: Boolean) {
    val color = if (running) ProfitGreen else TextMuted
    val background = if (running) ProfitGreen.copy(alpha = 0.2f) else SurfaceElevated
    Row(
        modifier = Modifier
            .background(background, CircleShape)
            .border(1.dp, color, CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Spacer(Modifier.size(6.dp).background(color, CircleShape))
        Text(
            text = if (running) "BOT ACTIVE" else "BOT PAUSED",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = if (running) ProfitGreen else TextSecondary
        )
    }
}

private val MarketSymbol.payoutLabel: String
    get() = "${(payoutRate * 100).toInt()}%"

@Composable
private fun MarketPicker(selected: MarketSymbol, enabled: Boolean, onSelect: (MarketSymbol) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    LazyRow(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(MarketSymbols.ALL, key = { it.code }) { symbol ->
            val active = symbol.code == selected.code
            Row(
                modifier = Modifier
                    .clip(shape)
                    .background(if (active) PrimaryBlue else SurfaceDark)
                    .border(1.dp, if (active) PrimaryBlue else BorderStroke, shape)
                    .testTag("asset_chip_${symbol.code.replace(" ", "_")}")
                    .selectable(active, enabled = enabled, role = Role.RadioButton) { onSelect(symbol) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    symbol.code,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) Color.White else TextPrimary
                )
                Text(
                    symbol.payoutLabel,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (active) Color.White.copy(alpha = 0.85f) else ProfitGreen
                )
            }
        }
    }
}

@Composable
private fun MarketChart(market: MarketSymbol, config: BotConfig, candles: List<Candle>, currentPrice: Double) {
    TradingCard(padding = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(market.code, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text(price(currentPrice), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "SIMULATION · ${market.payoutLabel} PAYOUT",
                    color = ProfitGreen,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AverageLegend(config.fastSmaPeriod, AccentGold)
                    AverageLegend(config.slowSmaPeriod, AccentCyan)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        TradingChart(candles, currentPrice, config.fastSmaPeriod, config.slowSmaPeriod)
    }
}

@Composable
private fun AverageLegend(period: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Spacer(Modifier.size(8.dp).background(color, CircleShape))
        Text("SMA($period)", fontSize = 11.sp, color = color)
    }
}

@Composable
private fun TechnicalSignals(indicators: IndicatorValues, strategy: StrategyType) {
    val oscillator = indicators.awesomeOscillator
    TradingCard(padding = 14.dp) {
        SectionTitle("TECHNICAL SIGNALS · ${strategy.displayName}")
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
        ) {
            StatItem("Fast SMA", indicators.fastSma?.let(::price) ?: "—", AccentGold)
            StatItem("Slow SMA", indicators.slowSma?.let(::price) ?: "—", AccentCyan)
            StatItem(
                "Awesome Osc.",
                oscillator?.let { "%+.4f".format(Locale.US, it) } ?: "—",
                if ((oscillator ?: 0.0) >= 0) ProfitGreen else LossRed
            )
            StatItem("CCI(20)", indicators.cci?.let { "%.1f".format(Locale.US, it) } ?: "—")
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            SignalScore("CALL", indicators.mlCallProbability, ProfitGreen)
            SignalScore("PUT", indicators.mlPutProbability, LossRed)
        }
        LinearProgressIndicator(
            progress = { indicators.mlCallProbability },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(8.dp).clip(RoundedCornerShape(4.dp)),
            color = ProfitGreen,
            trackColor = LossRed
        )
    }
}

@Composable
private fun SignalScore(label: String, score: Float, color: Color) {
    Text(
        text = "$label SCORE  ${(score * 100).roundToInt()}%",
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = color
    )
}

private val SignalType.buttonColor: Color
    get() = if (this == SignalType.CALL) ProfitGreen else LossRed

@Composable
private fun ActiveOrder(trade: Trade, currentPrice: Double) {
    val remaining = (trade.closeTime - System.currentTimeMillis()).coerceAtLeast(0L) / 1_000
    val (label, color) = when (trade.type.outcome(trade.entryPrice, currentPrice)) {
        TradeStatus.WON -> "IN THE MONEY" to ProfitGreen
        TradeStatus.LOST -> "OUT OF MONEY" to LossRed
        TradeStatus.DRAW -> "AT THE MONEY" to AccentGold
        TradeStatus.ACTIVE -> "OPEN" to TextSecondary
        TradeStatus.CANCELLED -> "CANCELLED" to TextSecondary
    }
    TradingCard(padding = 12.dp, color = SurfaceElevated, borderColor = color.copy(alpha = 0.5f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = trade.type.name,
                modifier = Modifier
                    .background(trade.type.buttonColor, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = Color.Black,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${trade.symbol} · ${money(trade.stake)}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "Strike ${price(trade.entryPrice)} · Now ${price(currentPrice)}",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${remaining}s", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = AccentGold)
                Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = color)
            }
        }
    }
}

@Composable
private fun TradingControls(
    running: Boolean,
    ready: Boolean,
    idle: Boolean,
    warning: String?,
    stake: Double,
    speed: Int,
    onToggle: () -> Unit,
    onTrade: (SignalType) -> Unit,
    onSpeedChange: (Int) -> Unit,
    onReset: () -> Unit
) {
    TradingCard(padding = 14.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionTitle("SPEED")
            if (idle) {
                NumberChoices(listOf(1, 2, 5), speed, PrimaryBlue, suffix = "X", onSelect = onSpeedChange)
            } else {
                Text("${speed}X", color = TextSecondary, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
            OutlinedButton(
                onClick = onReset,
                enabled = ready,
                modifier = Modifier.testTag("reset_stake_button"),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reset Stake", fontSize = 11.sp)
            }
        }
        if (warning != null) {
            Text(
                text = warning,
                modifier = Modifier
                    .testTag("trade_entry_warning")
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = AccentGold,
                fontSize = 12.sp
            )
        } else if (!idle) {
            Text(
                if (!ready) "Waiting for the saved account." else "Market and speed are fixed until expiry.",
                color = TextSecondary, fontSize = 12.sp
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SignalType.entries.forEach { signal ->
                TradeButton(signal, stake, idle && warning == null, Modifier.weight(1f)) { onTrade(signal) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onToggle,
            enabled = ready && (running || warning == null),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (running) LossRed.copy(alpha = 0.85f) else PrimaryBlue
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("bot_toggle_button")
        ) {
            if (!running) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = if (running) "PAUSE AUTOMATED BOT" else "START AUTOMATED TRADING BOT",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun TradeButton(signal: SignalType, stake: Double, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val isCall = signal == SignalType.CALL
    val textColor = if (!enabled) TextMuted else if (isCall) Color.Black else Color.White
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = signal.buttonColor),
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(6.dp),
        modifier = modifier.heightIn(min = 54.dp).testTag(if (isCall) "call_button" else "put_button")
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (isCall) "▲ HIGHER (CALL)" else "▼ LOWER (PUT)",
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                color = textColor
            )
            Text("Stake ${money(stake)}", fontSize = 11.sp, color = textColor.copy(alpha = 0.8f))
        }
    }
}

@Composable
private fun TerminalConsole(logs: List<String>) {
    TradingCard(padding = 12.dp, color = Color(0xFF070B14)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(Modifier.size(8.dp).background(ProfitGreen, CircleShape))
            SectionTitle("BOT TERMINAL CONSOLE", Modifier.weight(1f))
            Text("${logs.size} LOGS", fontSize = 10.sp, color = TextMuted)
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .background(Color(0xFF03070E), RoundedCornerShape(8.dp)),
            contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(logs) { log ->
                Text(log, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = logColor(log))
            }
        }
    }
}

private fun logColor(message: String): Color = when {
    message.contains("won", ignoreCase = true) -> ProfitGreen
    message.contains("lost", ignoreCase = true) -> LossRed
    "CALL" in message -> AccentCyan
    "PUT" in message -> AccentGold
    else -> Color(0xFF90A4AE)
}
