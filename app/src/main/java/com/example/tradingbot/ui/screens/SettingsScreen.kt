package com.example.tradingbot.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.TradeLimits
import com.example.tradingbot.model.multiplyMoney
import com.example.tradingbot.model.roundMoney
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

private val limitAmounts = listOf(0.0, 5.0, 10.0, 25.0, 50.0, 100.0, 250.0, 500.0, 1_000.0)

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

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { StakeSettings(draft, ::edit) }
            item { BalanceLimitSettings(draft, ::edit) }
            item { StrategySettings(draft, ::edit) }
            item { StrategyGuide() }
        }
        Button(
            onClick = {
                viewModel.updateConfig(draft)
                showSaved = true
            },
            enabled = ready,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .heightIn(min = 48.dp)
                .testTag("save_settings_button")
        ) {
            Text(
                if (showSaved && draft == saved) "SETTINGS SAVED" else "SAVE BOT CONFIGURATION",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun BalanceLimitSettings(config: BotConfig, onChange: (BotConfig) -> Unit) {
    val limits = TradeLimits(config)
    TradingCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("VIRTUAL BALANCE LIMITS")
            Text("Starting deposit · ${money(config.initialDeposit)}", color = TextSecondary, fontSize = 12.sp)
            LimitPicker(
                label = "Stop loss",
                amount = config.stopLoss,
                preview = "Minimum balance · ${limits.lossFloor?.let(::money) ?: "Off"}",
                tag = "stop_loss"
            ) { onChange(config.copy(stopLoss = it)) }
            LimitPicker(
                label = "Take profit",
                amount = config.takeProfit,
                preview = "Target balance · ${limits.profitTarget?.let(::money) ?: "Off"}",
                tag = "take_profit"
            ) { onChange(config.copy(takeProfit = it)) }
            Text(
                "The bot pauses and new orders are blocked at the target or if a loss on the next " +
                    "order would put the balance below the minimum. An open order still settles normally.",
                fontSize = 12.sp,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun LimitPicker(
    label: String,
    amount: Double,
    preview: String,
    tag: String,
    onSelect: (Double) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    fun amountLabel(value: Double) = if (value == 0.0) "Off" else money(value).removeSuffix(".00")

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Text(preview, fontSize = 11.sp, color = TextSecondary)
        }
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier
                    .widthIn(min = 100.dp)
                    .heightIn(min = 48.dp)
                    .testTag("${tag}_menu")
                    .semantics {
                        contentDescription = label
                        stateDescription = amountLabel(amount)
                    },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(amountLabel(amount), fontSize = 13.sp, color = TextPrimary)
                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = TextSecondary)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 320.dp)
            ) {
                limitAmounts.forEach { value ->
                    val active = amount == value
                    DropdownMenuItem(
                        text = { Text(amountLabel(value)) },
                        modifier = Modifier.testTag("${tag}_${value.toInt()}").semantics { selected = active },
                        trailingIcon = { if (active) Icon(Icons.Default.Check, contentDescription = null) },
                        onClick = {
                            onSelect(value)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun StakeSettings(config: BotConfig, onChange: (BotConfig) -> Unit) {
    val progression = remember(config.baseStake, config.martingaleMultiplier, config.maxMartingaleSteps) {
        generateSequence(roundMoney(config.baseStake)) { stake -> multiplyMoney(stake, config.martingaleMultiplier) }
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
private fun StrategySettings(config: BotConfig, onChange: (BotConfig) -> Unit) {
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
