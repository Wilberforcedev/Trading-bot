package com.example.tradingbot.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeStatus
import com.example.tradingbot.ui.MainViewModel
import com.example.tradingbot.ui.TradeStats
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
    val stats = remember(trades) { summarizeTrades(trades) }
    var pending by remember { mutableStateOf<HistoryAction?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { PerformanceCard(stats) { pending = it } }
        item { SectionTitle("CLOSED TRADES (${trades.size})") }
        if (trades.isEmpty()) {
            item {
                TradingCard {
                    Text("No closed trades yet", fontWeight = FontWeight.SemiBold)
                    Text("Place a simulated trade in Terminal to see its result here.", color = TextSecondary)
                }
            }
        }
        items(trades, key = { it.id }) { trade -> TradeHistoryCard(trade) }
    }

    pending?.let { action ->
        HistoryConfirmation(action, config.initialDeposit, onDismiss = { pending = null }) {
            pending = null
            when (action) {
                HistoryAction.CLEAR -> viewModel.clearTradeHistory()
                HistoryAction.RESET_BALANCE -> viewModel.resetBalance(config.initialDeposit)
            }
        }
    }
}

@Composable
private fun HistoryConfirmation(
    action: HistoryAction,
    deposit: Double,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val clear = action == HistoryAction.CLEAR
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (clear) "Clear trade history?" else "Reset balance?") },
        text = {
            Text(
                if (clear) "Delete all closed trades? Your virtual balance will stay the same."
                else "Reset your virtual balance to ${money(deposit)} and start again at the base stake?"
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = if (clear) LossRed else PrimaryBlue)
            ) { Text(if (clear) "Clear" else "Reset") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun PerformanceCard(stats: TradeStats, onAction: (HistoryAction) -> Unit) {
    TradingCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("PERFORMANCE", modifier = Modifier.weight(1f))
            IconButton(onClick = { onAction(HistoryAction.RESET_BALANCE) }) {
                Icon(Icons.Default.Refresh, contentDescription = "Reset balance", tint = TextSecondary)
            }
            IconButton(onClick = { onAction(HistoryAction.CLEAR) }) {
                Icon(Icons.Default.Delete, contentDescription = "Clear history", tint = TextSecondary)
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Metric(
                "NET PROFIT / LOSS",
                signedMoney(stats.netProfit),
                if (stats.netProfit >= 0) ProfitGreen else LossRed
            )
            Metric(
                "WIN RATE",
                "%.1f%%".format(Locale.US, stats.winRate),
                if (stats.winRate >= 55) ProfitGreen else AccentGold,
                Alignment.End
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            StatItem("Orders", stats.total.toString())
            StatItem("Wins", stats.wins.toString(), ProfitGreen)
            StatItem("Draws", stats.draws.toString(), TextSecondary)
            StatItem("Losses", stats.losses.toString(), LossRed)
            StatItem("Profit factor", stats.profitFactor?.let { "%.2f".format(Locale.US, it) } ?: "—")
        }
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
        TradeStatus.DRAW, TradeStatus.ACTIVE -> TextSecondary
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
        modifier = Modifier.size(36.dp).background(color.copy(alpha = 0.2f), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(if (call) "▲" else "▼", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = color)
    }
}
