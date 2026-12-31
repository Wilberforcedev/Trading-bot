package com.example.tradingbot.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tradingbot.model.BacktestSummary
import com.example.tradingbot.ui.MainViewModel
import com.example.tradingbot.ui.components.NumberChoices
import com.example.tradingbot.ui.components.SectionTitle
import com.example.tradingbot.ui.components.StatItem
import com.example.tradingbot.ui.components.StrategySelector
import com.example.tradingbot.ui.components.TradingCard
import com.example.tradingbot.ui.signedMoney
import com.example.tradingbot.ui.theme.AccentCyan
import com.example.tradingbot.ui.theme.AccentGold
import com.example.tradingbot.ui.theme.BorderStroke
import com.example.tradingbot.ui.theme.LossRed
import com.example.tradingbot.ui.theme.PrimaryBlue
import com.example.tradingbot.ui.theme.ProfitGreen
import com.example.tradingbot.ui.theme.SurfaceElevated
import com.example.tradingbot.ui.theme.SurfaceVariantDark
import com.example.tradingbot.ui.theme.TextMuted
import com.example.tradingbot.ui.theme.TextPrimary
import com.example.tradingbot.ui.theme.TextSecondary
import java.util.Locale

private const val WIN_RATE_HIGHLIGHT = 55.0

@Composable
fun BacktestScreen(viewModel: MainViewModel) {
    val result by viewModel.backtestResult.collectAsState()
    val batch by viewModel.batchBacktestResults.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "settings") { BacktestForm(viewModel) }
        result?.let { summary ->
            item(key = "report") { BacktestResultCard(summary) }
        }
        if (batch.isNotEmpty()) {
            item(key = "batch") { BatchSummary(batch) }
            items(batch, key = { it.fileName }) { DatasetResult(it) }
        }
    }
}

@Composable
private fun BacktestForm(viewModel: MainViewModel) {
    val datasets by viewModel.availableDatasets.collectAsState()
    val selected by viewModel.selectedDataset.collectAsState()
    val running by viewModel.isBacktesting.collectAsState()
    val config by viewModel.botConfig.collectAsState()

    var strategy by rememberSaveable { mutableStateOf(config.strategy) }
    var fast by rememberSaveable { mutableIntStateOf(config.fastSmaPeriod) }
    var slow by rememberSaveable { mutableIntStateOf(config.slowSmaPeriod) }
    var expiry by rememberSaveable { mutableIntStateOf(1) }
    var martingale by rememberSaveable { mutableStateOf(true) }

    TradingCard {
        SectionTitle("HISTORICAL DATA BACKTESTER")
        Text(
            text = "Test a strategy on one of ${datasets.size} one-minute datasets or run them all.",
            fontSize = 12.sp,
            color = TextMuted,
            modifier = Modifier.padding(vertical = 6.dp)
        )
        DatasetPicker(datasets, selected, viewModel::setSelectedDataset)
        Spacer(Modifier.height(12.dp))
        Text("Strategy", fontSize = 11.sp, color = TextSecondary)
        Spacer(Modifier.height(6.dp))
        StrategySelector(strategy) { strategy = it }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column {
                Text("Fast SMA ($fast)", fontSize = 10.sp, color = TextMuted)
                NumberChoices(listOf(3, 5, 8), fast, AccentGold) { fast = it }
            }
            Column {
                Text("Slow SMA ($slow)", fontSize = 10.sp, color = TextMuted)
                NumberChoices(listOf(8, 14, 50), slow, AccentCyan) { slow = it }
            }
            Column {
                Text("Expiry", fontSize = 10.sp, color = TextMuted)
                NumberChoices(listOf(1, 2, 3), expiry, PrimaryBlue, suffix = "m") { expiry = it }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Simulate Martingale (%.1f×)".format(Locale.US, config.martingaleMultiplier),
                modifier = Modifier.weight(1f),
                fontSize = 12.sp,
                color = TextPrimary
            )
            Switch(
                checked = martingale,
                onCheckedChange = { martingale = it },
                colors = SwitchDefaults.colors(checkedThumbColor = ProfitGreen)
            )
        }

        RunButtons(
            running = running,
            hasSelection = selected.isNotEmpty(),
            datasetCount = datasets.size,
            onRun = { viewModel.runBacktest(selected, strategy, fast, slow, expiry, martingale) },
            onBatch = { viewModel.runBacktest(null, strategy, fast, slow, expiry, martingale) }
        )
    }
}

@Composable
private fun DatasetPicker(datasets: List<String>, selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Text("Historical dataset", fontSize = 11.sp, color = TextSecondary)
    Spacer(Modifier.height(4.dp))
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(SurfaceVariantDark)
                .border(1.dp, BorderStroke, shape)
                .clickable(enabled = datasets.isNotEmpty()) { expanded = true }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = selected.ifEmpty { if (datasets.isEmpty()) "No datasets available" else "Choose CSV file…" },
                modifier = Modifier.weight(1f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = "Choose dataset", tint = TextSecondary)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(SurfaceElevated)
        ) {
            datasets.forEach { fileName ->
                DropdownMenuItem(
                    text = { Text(fileName, fontSize = 12.sp, color = TextPrimary) },
                    onClick = {
                        onSelect(fileName)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun RunButtons(
    running: Boolean,
    hasSelection: Boolean,
    datasetCount: Int,
    onRun: () -> Unit,
    onBatch: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val buttonSize = Modifier.weight(1f).heightIn(min = 44.dp)
        Button(
            onClick = onRun,
            enabled = !running && hasSelection,
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
            shape = shape,
            modifier = buttonSize.testTag("run_backtest_button"),
            contentPadding = PaddingValues(8.dp)
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Run Dataset", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        OutlinedButton(
            onClick = onBatch,
            enabled = !running && datasetCount > 0,
            shape = shape,
            modifier = buttonSize.testTag("run_batch_backtest_button"),
            contentPadding = PaddingValues(8.dp)
        ) {
            Text("Batch (All $datasetCount)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
    if (running) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    }
}

@Composable
private fun BatchSummary(results: List<BacktestSummary>) {
    val orders = results.sumOf { it.totalOrders }
    val wins = results.sumOf { it.wins }
    val losses = results.sumOf { it.losses }
    val draws = results.sumOf { it.draws }
    val profit = results.sumOf { it.netProfit }
    val winRate = if (orders == 0) 0.0 else 100.0 * wins / orders

    TradingCard {
        SectionTitle("BATCH BACKTEST SUMMARY (${results.size} DATASETS)")
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("OVERALL WIN RATE", fontSize = 10.sp, color = TextMuted)
                Text(
                    text = "%.2f%%".format(Locale.US, winRate),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (winRate >= WIN_RATE_HIGHLIGHT) ProfitGreen else AccentGold
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("SIMULATED PROFIT", fontSize = 10.sp, color = TextMuted)
                Text(
                    text = signedMoney(profit),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = profitColor(profit)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Orders $orders · Wins $wins · Losses $losses · Draws $draws",
            fontSize = 11.sp,
            color = TextSecondary
        )
    }
}

@Composable
private fun DatasetResult(summary: BacktestSummary) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceElevated, RoundedCornerShape(10.dp))
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(summary.symbol, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Text(summary.fileName, fontSize = 10.sp, color = TextMuted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${summary.winRateLabel} (${summary.wins}W / ${summary.losses}L)",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (summary.winRate >= WIN_RATE_HIGHLIGHT) ProfitGreen else TextPrimary
            )
            Text(
                text = signedMoney(summary.netProfit),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = profitColor(summary.netProfit)
            )
        }
    }
}

@Composable
private fun BacktestResultCard(result: BacktestSummary) {
    val highlighted = result.winRate >= WIN_RATE_HIGHLIGHT
    val badgeColor = if (highlighted) ProfitGreen else LossRed
    TradingCard(borderColor = if (highlighted) ProfitGreen.copy(alpha = 0.5f) else BorderStroke) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                SectionTitle("BACKTEST REPORT")
                Text(
                    text = "${result.symbol} · ${result.fileName}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
            Text(
                text = "${result.winRateLabel} WIN",
                modifier = Modifier
                    .background(badgeColor.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = badgeColor
            )
        }
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(
            progress = { (result.winRate / 100).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            color = if (highlighted) ProfitGreen else AccentGold,
            trackColor = SurfaceVariantDark
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
        ) {
            StatItem("Orders", result.totalOrders.toString())
            StatItem("Wins", result.wins.toString(), ProfitGreen)
            StatItem("Draws", result.draws.toString(), TextSecondary)
            StatItem("Losses", result.losses.toString(), LossRed)
            StatItem("Net Profit", signedMoney(result.netProfit), profitColor(result.netProfit))
        }
    }
}

private val BacktestSummary.winRateLabel: String
    get() = "%.1f%%".format(Locale.US, winRate)

private fun profitColor(profit: Double): Color = if (profit >= 0) ProfitGreen else LossRed
