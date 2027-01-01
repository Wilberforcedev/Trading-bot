package com.example.tradingbot.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tradingbot.model.BacktestSummary
import com.example.tradingbot.model.BacktestTrade
import com.example.tradingbot.model.EntryBlock
import com.example.tradingbot.model.roundMoney
import com.example.tradingbot.ui.money
import com.example.tradingbot.ui.price
import com.example.tradingbot.ui.signedMoney
import com.example.tradingbot.ui.theme.AccentCyan
import com.example.tradingbot.ui.theme.AccentGold
import com.example.tradingbot.ui.theme.LossRed
import com.example.tradingbot.ui.theme.PrimaryBlue
import com.example.tradingbot.ui.theme.ProfitGreen
import com.example.tradingbot.ui.theme.SurfaceElevated
import com.example.tradingbot.ui.theme.TextPrimary
import com.example.tradingbot.ui.theme.TextSecondary
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val tradeTime = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss 'UTC'", Locale.US)
    .withZone(ZoneOffset.UTC)

@Composable
internal fun BatchSummary(results: List<BacktestSummary>) {
    if (results.isEmpty()) return
    val orders = results.sumOf { it.totalOrders }
    val wins = results.sumOf { it.wins }
    val profit = roundMoney(results.sumOf { it.netProfit })
    val stopped = results.count { it.stopReason != null }
    val winRate = if (orders == 0) "—" else "%.2f%%".format(Locale.US, 100.0 * wins / orders)

    TradingCard {
        SectionTitle("BATCH SUMMARY · ${results.size} DATASETS")
        ReportLine("Overall win rate", winRate)
        ReportLine("Combined net P&L", signedMoney(profit), profitColor(profit))
        ReportLine("Largest drawdown in one dataset", money(results.maxOf { it.maxDrawdown }), AccentGold)
        ReportLine("Longest loss streak", results.maxOf { it.longestLossStreak }.toString())
        ReportLine("Datasets stopped by account limits", "$stopped of ${results.size}")
        OrderCounts(orders, wins, results.sumOf { it.draws }, results.sumOf { it.losses })
        Spacer(Modifier.height(12.dp))
        Text(
            "Each dataset starts with a fresh balance. Tap a dataset to review its trades.",
            fontSize = 12.sp,
            color = TextSecondary
        )
    }
}

@Composable
internal fun DatasetResult(summary: BacktestSummary, expanded: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (expanded) PrimaryBlue.copy(alpha = 0.18f) else SurfaceElevated)
            .testTag("batch_dataset_${summary.fileName}")
            .clickable(
                onClickLabel = if (expanded) "Close report" else "View report",
                onClick = onToggle
            )
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(summary.symbol, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Text(summary.fileName, fontSize = 11.sp, color = TextSecondary)
            if (summary.stopReason != null) {
                Text("Stopped", fontSize = 11.sp, color = AccentGold)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = signedMoney(summary.netProfit),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = profitColor(summary.netProfit)
            )
            val record = if (summary.totalOrders == 0) "No trades" else "${summary.winRateLabel} wins"
            Text(record, fontSize = 11.sp, color = TextSecondary)
        }
        Icon(
            imageVector = Icons.Default.ArrowDropDown,
            contentDescription = null,
            modifier = Modifier.rotate(if (expanded) 180f else 0f),
            tint = TextSecondary
        )
    }
}

// Keep the log in the screen's lazy list so only the visible trades are composed.
internal fun LazyListScope.backtestReport(
    summary: BacktestSummary,
    showTrades: Boolean,
    onToggleLog: () -> Unit
) {
    val file = summary.fileName
    item(key = "report-$file") {
        ReportCard(summary, showTrades, onToggleLog)
    }
    if (!showTrades || summary.trades.isEmpty()) return

    itemsIndexed(
        items = summary.trades,
        key = { index, _ -> "trade-$file-$index" }
    ) { index, trade ->
        TradeLogEntry(index + 1, trade)
    }
    item(key = "close-log-$file") {
        TextButton(onClick = onToggleLog, modifier = Modifier.fillMaxWidth()) {
            Text("Hide trade log")
        }
    }
}

@Composable
private fun ReportCard(summary: BacktestSummary, showTrades: Boolean, onToggleLog: () -> Unit) {
    TradingCard {
        SectionTitle("BACKTEST REPORT · ${summary.symbol}")
        Text(summary.fileName, fontSize = 11.sp, color = TextSecondary)
        Spacer(Modifier.height(8.dp))
        ReportLine("Final balance", money(summary.simulatedBalance))
        ReportLine("Net P&L", signedMoney(summary.netProfit), profitColor(summary.netProfit))
        ReportLine("Maximum drawdown", money(summary.maxDrawdown), AccentGold)
        ReportLine("Longest loss streak", summary.longestLossStreak.toString())
        if (summary.totalOrders > 0) {
            ReportLine("Win rate", summary.winRateLabel)
            OrderCounts(summary.totalOrders, summary.wins, summary.draws, summary.losses)
        }
        summary.stopReason?.let { reason ->
            Text(
                text = "Stopped · ${reason.description}",
                color = if (reason == EntryBlock.PROFIT_TARGET) ProfitGreen else AccentGold,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp).testTag("backtest_stop_reason")
            )
        }
        Spacer(Modifier.height(12.dp))
        if (summary.trades.isEmpty()) {
            Text("No trades were placed in this run.", fontSize = 12.sp, color = TextSecondary)
        } else {
            OutlinedButton(
                modifier = Modifier.fillMaxWidth().testTag("toggle_backtest_trades"),
                onClick = onToggleLog
            ) {
                Text(if (showTrades) "Hide trade log" else "View trade log (${summary.trades.size})")
            }
        }
    }
}

@Composable
private fun OrderCounts(orders: Int, wins: Int, draws: Int, losses: Int) {
    if (orders > 0) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp).height(6.dp).clip(RoundedCornerShape(3.dp))) {
            if (wins > 0) Spacer(Modifier.weight(wins.toFloat()).background(ProfitGreen).height(6.dp))
            if (draws > 0) Spacer(Modifier.weight(draws.toFloat()).background(TextSecondary).height(6.dp))
            if (losses > 0) Spacer(Modifier.weight(losses.toFloat()).background(LossRed).height(6.dp))
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        StatItem("Orders", orders.toString())
        StatItem("Wins", wins.toString(), ProfitGreen)
        StatItem("Draws", draws.toString(), TextSecondary)
        StatItem("Losses", losses.toString(), LossRed)
    }
}

@Composable
private fun ReportLine(label: String, value: String, color: Color = TextPrimary) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 12.sp, color = TextSecondary)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun TradeLogEntry(number: Int, trade: BacktestTrade) {
    val color = profitColor(trade.profitLoss)
    TradingCard(padding = 12.dp, modifier = Modifier.testTag("backtest_trade_$number")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "#$number  ${trade.type.name} · ${trade.status.name}",
                modifier = Modifier.weight(1f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = color
            )
            Text(signedMoney(trade.profitLoss), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = color)
        }
        Spacer(Modifier.height(6.dp))
        TradePrice("Entry", trade.entryTime, trade.entryPrice)
        TradePrice("Expiry", trade.expiryTime, trade.closePrice)
        Spacer(Modifier.height(6.dp))
        ReportLine("Stake · Step ${trade.martingaleStep}", money(trade.stake))
        ReportLine("Balance after trade", money(trade.balanceAfter), AccentCyan)
    }
}

@Composable
private fun TradePrice(label: String, timestamp: Long, value: Double) {
    val time = tradeTime.format(Instant.ofEpochSecond(timestamp))
    ReportLine("$label · $time", price(value))
}

private val BacktestSummary.winRateLabel: String
    get() = "%.1f%%".format(Locale.US, winRate)

private fun profitColor(profit: Double): Color = when {
    profit > 0 -> ProfitGreen
    profit < 0 -> LossRed
    else -> TextSecondary
}
