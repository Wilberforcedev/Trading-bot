package com.example.tradingbot.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeStatus
import com.example.tradingbot.ui.MainViewModel
import com.example.tradingbot.ui.TradeHistory
import com.example.tradingbot.ui.TradeStats
import com.example.tradingbot.ui.balanceResetHint
import com.example.tradingbot.ui.closedOutcomes
import com.example.tradingbot.ui.components.SectionTitle
import com.example.tradingbot.ui.components.StatItem
import com.example.tradingbot.ui.components.TradingCard
import com.example.tradingbot.ui.money
import com.example.tradingbot.ui.price
import com.example.tradingbot.ui.signedMoney
import com.example.tradingbot.ui.summarizeTrades
import com.example.tradingbot.ui.theme.AccentGold
import com.example.tradingbot.ui.theme.LossRed
import com.example.tradingbot.ui.theme.PrimaryBlue
import com.example.tradingbot.ui.theme.ProfitGreen
import com.example.tradingbot.ui.theme.TextMuted
import com.example.tradingbot.ui.theme.TextPrimary
import com.example.tradingbot.ui.theme.TextSecondary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class HistoryAction { CLEAR, RESET_BALANCE }

private val closeTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

@Composable
fun HistoryScreen(viewModel: MainViewModel) {
    val trades by viewModel.trades.collectAsState()
    val config by viewModel.botConfig.collectAsState()
    val ready by viewModel.accountReady.collectAsState()
    val running by viewModel.isBotRunning.collectAsState()
    val openTrades by viewModel.activeTrades.collectAsState()
    val resetHint = balanceResetHint(ready, running, openTrades.isNotEmpty())
    var pending by remember { mutableStateOf<HistoryAction?>(null) }
    var market by rememberSaveable { mutableStateOf<String?>(null) }
    var outcome by rememberSaveable { mutableStateOf<TradeStatus?>(null) }

    val history = remember(trades) { TradeHistory(trades) }
    val shown = remember(history, market, outcome) { history.matching(market, outcome) }
    val stats = remember(shown) { summarizeTrades(shown) }
    val canClear = ready && history.savedCount > 0

    fun clearFilters() {
        market = null
        outcome = null
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "history-controls") {
            TradingCard {
                SectionTitle("CLOSED TRADES")
                when {
                    !ready -> Text("Loading account…", color = TextSecondary)
                    history.closedCount == 0 -> Text("No closed trades yet.", color = TextSecondary)
                    else -> {
                        HistoryFilters(
                            history = history,
                            count = shown.size,
                            market = market,
                            outcome = outcome,
                            onMarket = { market = it },
                            onOutcome = { outcome = it },
                            onClear = ::clearFilters
                        )
                        if (shown.isEmpty()) {
                            Text("No trades match these filters.", color = TextSecondary)
                        } else {
                            Performance(stats)
                        }
                    }
                }
                if (history.cancelledCount > 0) CancellationNotice(history.cancelledCount)
                HistoryActions(resetHint, canClear) { pending = it }
            }
        }
        if (ready) {
            items(shown, key = { it.id }) { trade -> TradeHistoryCard(trade) }
        }
    }

    pending?.let { action ->
        val deposit = config.initialDeposit
        val listedTrades = trades
        val clearing = action == HistoryAction.CLEAR
        HistoryConfirmation(
            action = action,
            deposit = deposit,
            records = history.savedCount,
            enabled = if (clearing) canClear else resetHint == null,
            resetHint = resetHint,
            onDismiss = { pending = null }
        ) {
            // A trade may have opened or settled while the dialog was visible.
            if (clearing) {
                if (!viewModel.accountReady.value || viewModel.trades.value != listedTrades) {
                    return@HistoryConfirmation
                }
                viewModel.clearTradeHistory(listedTrades)
                clearFilters()
            } else {
                val blocked = balanceResetHint(
                    viewModel.accountReady.value,
                    viewModel.isBotRunning.value,
                    viewModel.activeTrades.value.isNotEmpty()
                )
                if (blocked != null || viewModel.botConfig.value.initialDeposit != deposit) {
                    return@HistoryConfirmation
                }
                viewModel.resetBalance(deposit)
            }
            pending = null
        }
    }
}

@Composable
private fun HistoryFilters(
    history: TradeHistory,
    count: Int,
    market: String?,
    outcome: TradeStatus?,
    onMarket: (String?) -> Unit,
    onOutcome: (TradeStatus?) -> Unit,
    onClear: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HistoryMenu("market", history.markets, market, Modifier.weight(1f), onMarket)
        HistoryMenu("outcome", closedOutcomes, outcome, Modifier.weight(1f), onOutcome)
    }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Showing $count of ${history.closedCount}",
            modifier = Modifier.weight(1f).testTag("history_count"),
            color = TextSecondary,
            fontSize = 12.sp
        )
        if (market != null || outcome != null) {
            TextButton(onClick = onClear, modifier = Modifier.testTag("clear_history_filters")) {
                Text("Clear filters")
            }
        }
    }
}

@Composable
private fun <T : Any> HistoryMenu(
    name: String,
    options: List<T>,
    value: T?,
    modifier: Modifier,
    onSelect: (T?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val all = "All ${name}s"
    val label = value?.toString() ?: all
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("history_${name}_filter")
                .semantics {
                    contentDescription = "Filter by $name"
                    stateDescription = label
                },
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(label, modifier = Modifier.weight(1f), color = TextPrimary, fontSize = 12.sp)
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = TextSecondary)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            (listOf<T?>(null) + options).forEach { option ->
                val active = option == value
                DropdownMenuItem(
                    text = { Text(option?.toString() ?: all) },
                    modifier = Modifier.semantics { selected = active },
                    trailingIcon = { if (active) Icon(Icons.Default.Check, contentDescription = null) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun CancellationNotice(count: Int) {
    Text(
        text = "Cancelled on restart · $count",
        modifier = Modifier.padding(top = 10.dp),
        color = AccentGold,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        text = "The simulator had no closing price for these orders. They do not affect the balance or statistics.",
        color = TextSecondary,
        fontSize = 12.sp
    )
}

@Composable
private fun HistoryActions(resetHint: String?, canClear: Boolean, onAction: (HistoryAction) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(
            onClick = { onAction(HistoryAction.RESET_BALANCE) },
            enabled = resetHint == null,
            modifier = Modifier.weight(1f).testTag("reset_balance_button")
        ) { Text("Reset balance") }
        TextButton(
            onClick = { onAction(HistoryAction.CLEAR) },
            enabled = canClear,
            colors = ButtonDefaults.textButtonColors(contentColor = LossRed),
            modifier = Modifier.weight(1f).testTag("clear_history_button")
        ) { Text("Clear all history") }
    }
    if (resetHint != null) Text(resetHint, color = TextSecondary, fontSize = 12.sp)
}

@Composable
private fun HistoryConfirmation(
    action: HistoryAction,
    deposit: Double,
    records: Int,
    enabled: Boolean,
    resetHint: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val clear = action == HistoryAction.CLEAR
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (clear) "Clear all history ($records)?" else "Reset balance?") },
        text = {
            Text(
                if (clear) {
                    "Delete all closed and cancelled orders, including any hidden by filters? " +
                        "Open orders and the virtual balance will stay unchanged."
                } else {
                    resetHint ?: "Reset your virtual balance to ${money(deposit)} and return to the base stake?"
                }
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = enabled,
                colors = ButtonDefaults.buttonColors(containerColor = if (clear) LossRed else PrimaryBlue)
            ) { Text(if (clear) "Delete all" else "Reset") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun Performance(stats: TradeStats) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Metric(
            "NET PROFIT / LOSS",
            signedMoney(stats.netProfit),
            when {
                stats.netProfit > 0 -> ProfitGreen
                stats.netProfit < 0 -> LossRed
                else -> TextSecondary
            }
        )
        Metric(
            "WIN RATE",
            "%.1f%%".format(Locale.US, stats.winRate),
            if (stats.winRate >= 55) ProfitGreen else AccentGold,
            Alignment.End
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        StatItem("Orders", stats.total.toString())
        StatItem("Wins", stats.wins.toString(), ProfitGreen)
        StatItem("Draws", stats.draws.toString(), TextSecondary)
        StatItem("Losses", stats.losses.toString(), LossRed)
        StatItem("Profit factor", stats.profitFactor?.let { "%.2f".format(Locale.US, it) } ?: "—")
    }
}

@Composable
private fun Metric(label: String, value: String, color: Color, alignment: Alignment.Horizontal = Alignment.Start) {
    Column(horizontalAlignment = alignment) {
        Text(label, fontSize = 10.sp, color = TextMuted)
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = color)
    }
}

@Composable
private fun TradeHistoryCard(trade: Trade) {
    val time = Instant.ofEpochMilli(trade.closeTime).atZone(ZoneId.systemDefault()).format(closeTimeFormat)
    val close = trade.closePrice?.let(::price) ?: "—"
    val resultColor = when (trade.status) {
        TradeStatus.WON -> ProfitGreen
        TradeStatus.LOST -> LossRed
        TradeStatus.DRAW, TradeStatus.ACTIVE, TradeStatus.CANCELLED -> TextSecondary
    }

    TradingCard(padding = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DirectionBadge(trade.type)
            Column(Modifier.weight(1f)) {
                Text(trade.symbol, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text("${price(trade.entryPrice)} → $close", fontSize = 11.sp, color = TextSecondary)
                Text("${trade.strategy.displayName} · Step ${trade.martingaleStep}", fontSize = 10.sp, color = AccentGold)
                Text(time, fontSize = 10.sp, color = TextMuted)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(signedMoney(trade.profitLoss), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = resultColor)
                Text(trade.status.name, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = resultColor)
                Text("Stake ${money(trade.stake)}", fontSize = 10.sp, color = TextMuted)
            }
        }
    }
}

@Composable
private fun DirectionBadge(direction: SignalType) {
    val call = direction == SignalType.CALL
    val color = if (call) ProfitGreen else LossRed
    Box(
        modifier = Modifier
            .size(36.dp)
            .background(color.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
            .clearAndSetSemantics { contentDescription = direction.name },
        contentAlignment = Alignment.Center
    ) {
        Text(if (call) "▲" else "▼", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = color)
    }
}
