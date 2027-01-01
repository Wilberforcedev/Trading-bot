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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.StrategyType
import com.example.tradingbot.ui.MainViewModel
import com.example.tradingbot.ui.components.BatchSummary
import com.example.tradingbot.ui.components.DatasetResult
import com.example.tradingbot.ui.components.NumberChoices
import com.example.tradingbot.ui.components.SectionTitle
import com.example.tradingbot.ui.components.StrategySelector
import com.example.tradingbot.ui.components.TradingCard
import com.example.tradingbot.ui.components.backtestReport
import com.example.tradingbot.ui.money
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
import kotlin.math.roundToInt

@Composable
fun BacktestScreen(viewModel: MainViewModel) {
    val result by viewModel.backtestResult.collectAsState()
    val batch by viewModel.batchBacktestResults.collectAsState()
    val settings by viewModel.lastBacktestSettings.collectAsState()
    val error by viewModel.backtestError.collectAsState()
    var expandedFile by rememberSaveable(batch) { mutableStateOf<String?>(null) }
    var showTrades by rememberSaveable(result, batch, expandedFile) { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "settings") { BacktestForm(viewModel) }
        error?.let { message ->
            item(key = "error") {
                Text(message, modifier = Modifier.testTag("backtest_error"), color = LossRed, fontSize = 13.sp)
            }
        }
        settings?.let { description ->
            item(key = "run-settings") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionTitle("SETTINGS USED")
                    Text(description, fontSize = 12.sp, color = TextSecondary)
                }
            }
        }
        result?.let { summary ->
            backtestReport(summary, showTrades) { showTrades = !showTrades }
        }
        if (batch.isNotEmpty()) {
            item(key = "batch") { BatchSummary(batch) }
            batch.forEach { summary ->
                val expanded = summary.fileName == expandedFile
                item(key = summary.fileName) {
                    DatasetResult(summary, expanded) {
                        expandedFile = if (expanded) null else summary.fileName
                    }
                }
                if (expanded) {
                    backtestReport(summary, showTrades) { showTrades = !showTrades }
                }
            }
        }
    }
}

@Composable
private fun BacktestForm(viewModel: MainViewModel) {
    val datasets by viewModel.availableDatasets.collectAsState()
    val selected by viewModel.selectedDataset.collectAsState()
    val running by viewModel.isBacktesting.collectAsState()
    val progress by viewModel.backtestProgress.collectAsState()
    val config by viewModel.botConfig.collectAsState()

    var strategy by rememberSaveable { mutableStateOf(config.strategy) }
    var fast by rememberSaveable { mutableIntStateOf(config.fastSmaPeriod) }
    var slow by rememberSaveable { mutableIntStateOf(config.slowSmaPeriod) }
    var expiry by rememberSaveable { mutableIntStateOf(1) }
    var martingale by rememberSaveable { mutableStateOf(true) }
    val invalidPeriods = strategy == StrategyType.SMA_CROSSOVER && fast >= slow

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
            if (strategy == StrategyType.SMA_CROSSOVER) {
                Column {
                    Text("Fast SMA ($fast)", fontSize = 10.sp, color = TextMuted)
                    NumberChoices(listOf(3, 5, 8), fast, AccentGold) { fast = it }
                }
                Column {
                    Text("Slow SMA ($slow)", fontSize = 10.sp, color = TextMuted)
                    NumberChoices(listOf(8, 14, 50), slow, AccentCyan) { slow = it }
                }
            }
            Column {
                Text("Expiry", fontSize = 10.sp, color = TextMuted)
                NumberChoices(listOf(1, 2, 3), expiry, PrimaryBlue, suffix = "m") { expiry = it }
            }
        }

        if (invalidPeriods) {
            Text("Choose a fast SMA shorter than the slow SMA.", fontSize = 12.sp, color = LossRed)
        }
        if (strategy == StrategyType.ML_ENSEMBLE) {
            Text(
                text = "Minimum indicator score · ${(config.mlThreshold * 100).roundToInt()}%",
                modifier = Modifier.padding(top = 8.dp),
                fontSize = 12.sp,
                color = TextSecondary
            )
        }
        MartingaleOption(config, martingale) { martingale = it }

        if (running) {
            RunProgress(progress, viewModel::cancelBacktest)
        } else {
            RunButtons(selected, datasets.size, valid = !invalidPeriods) { file ->
                viewModel.runBacktest(file, strategy, fast, slow, expiry, martingale)
            }
        }
    }
}

@Composable
private fun MartingaleOption(config: BotConfig, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val stake = money(config.baseStake)
    val detail = if (enabled) {
        val factor = "%.1f×".format(Locale.US, config.martingaleMultiplier)
        "Base $stake · $factor · Up to ${config.maxMartingaleSteps} steps"
    } else {
        "Fixed stake $stake"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text("Simulate Martingale", fontSize = 12.sp, color = TextPrimary)
            Text(detail, fontSize = 11.sp, color = TextSecondary)
        }
        Switch(
            checked = enabled,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = ProfitGreen)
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
private fun RunProgress(progress: Float, onCancel: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Running · ${(progress * 100).roundToInt()}%", fontSize = 12.sp, color = TextSecondary)
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.testTag("cancel_backtest_button"),
            shape = RoundedCornerShape(10.dp)
        ) { Text("Cancel") }
    }
}

@Composable
private fun RunButtons(selected: String, datasetCount: Int, valid: Boolean, onRun: (String?) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val buttonSize = Modifier.weight(1f).heightIn(min = 44.dp)
        Button(
            onClick = { onRun(selected) },
            enabled = valid && selected.isNotEmpty(),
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
            onClick = { onRun(null) },
            enabled = valid && datasetCount > 0,
            shape = shape,
            modifier = buttonSize.testTag("run_batch_backtest_button"),
            contentPadding = PaddingValues(8.dp)
        ) {
            Text("Batch (All $datasetCount)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}
