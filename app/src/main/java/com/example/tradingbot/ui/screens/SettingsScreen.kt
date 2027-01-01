package com.example.tradingbot.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.ui.MainViewModel
import com.example.tradingbot.ui.components.NumberChoices
import com.example.tradingbot.ui.components.SectionTitle
import com.example.tradingbot.ui.components.StrategySelector
import com.example.tradingbot.ui.components.TradingCard
import com.example.tradingbot.ui.money
import com.example.tradingbot.ui.theme.AccentGold
import com.example.tradingbot.ui.theme.PrimaryBlue
import com.example.tradingbot.ui.theme.TextPrimary
import com.example.tradingbot.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val saved by viewModel.botConfig.collectAsState()
    val ready by viewModel.accountReady.collectAsState()
    var draft by remember(saved) { mutableStateOf(saved) }
    var showSaved by remember { mutableStateOf(false) }

    fun edit(config: BotConfig) {
        draft = config
        showSaved = false
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { StakeSettings(draft, ::edit) }
        item {
            StrategySettings(draft, ::edit, showSaved, ready) {
                viewModel.updateConfig(draft)
                showSaved = true
            }
        }
        item { StrategyGuide() }
    }
}

@Composable
private fun StakeSettings(config: BotConfig, onChange: (BotConfig) -> Unit) {
    val progression = remember(config.baseStake, config.martingaleMultiplier, config.maxMartingaleSteps) {
        generateSequence(config.baseStake) { stake -> stake * config.martingaleMultiplier }
            .take(config.maxMartingaleSteps)
            .joinToString(transform = ::money)
    }
    TradingCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle("MONEY MANAGEMENT & MARTINGALE")
            Setting("Base stake · ${money(config.baseStake)}") {
                NumberChoices(listOf(1, 2, 5, 10, 25), config.baseStake.toInt(), PrimaryBlue, prefix = "$") {
                    onChange(config.copy(baseStake = it.toDouble()))
                }
            }
            Setting("Multiplier after a loss") {
                NumberChoices(
                    options = listOf(1.5, 2.0, 2.2, 2.5),
                    selected = config.martingaleMultiplier,
                    accent = AccentGold,
                    suffix = "x"
                ) { onChange(config.copy(martingaleMultiplier = it)) }
            }
            Setting("Maximum steps") {
                NumberChoices(listOf(3, 5, 7, 10), config.maxMartingaleSteps, PrimaryBlue) {
                    onChange(config.copy(maxMartingaleSteps = it))
                }
            }
            Text("Stake by step · $progression", fontSize = 11.sp, color = AccentGold)
        }
    }
}

@Composable
private fun StrategySettings(
    config: BotConfig,
    onChange: (BotConfig) -> Unit,
    showSaved: Boolean,
    ready: Boolean,
    onSave: () -> Unit
) {
    TradingCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle("TRADING STRATEGY")
            StrategySelector(config.strategy) { onChange(config.copy(strategy = it)) }
            Setting("Trade duration") {
                NumberChoices(listOf(30, 60, 120, 300), config.expirationSeconds, PrimaryBlue, suffix = "s") {
                    onChange(config.copy(expirationSeconds = it))
                }
            }
            Setting("Indicator score threshold · ${(config.mlThreshold * 100).roundToInt()}%") {
                Slider(
                    value = config.mlThreshold,
                    onValueChange = { onChange(config.copy(mlThreshold = it)) },
                    valueRange = 0.50f..0.80f,
                    steps = 5
                )
            }
            Button(
                onClick = onSave,
                enabled = ready,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().height(44.dp).testTag("save_settings_button")
            ) {
                Text(
                    if (showSaved) "SETTINGS SAVED" else "SAVE BOT CONFIGURATION",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun Setting(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 12.sp, color = TextPrimary)
        content()
    }
}

@Composable
private fun StrategyGuide() {
    TradingCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("HOW THE SIMULATOR WORKS")
            Text(
                "A CALL wins when the price rises by expiry. A PUT wins when it falls. " +
                    "If the price is unchanged, the simulator returns the stake.",
                fontSize = 12.sp, color = TextSecondary
            )
            Text(
                "A win resets the stake. A draw keeps it unchanged. After a loss, the simulator " +
                    "resets if you reach the last step or the increase would take more than half " +
                    "your remaining balance. Saving a new stake, multiplier or step limit restarts " +
                    "the sequence for the next order.",
                fontSize = 12.sp, color = TextSecondary
            )
            Text(
                "The indicator score combines the Awesome Oscillator, Parabolic SAR, CCI and MACD. " +
                    "The slider sets the minimum score for the terminal and backtests.",
                fontSize = 12.sp, color = TextSecondary
            )
        }
    }
}
