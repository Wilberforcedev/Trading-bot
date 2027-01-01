package com.example.tradingbot

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.tradingbot.ui.MainViewModel
import com.example.tradingbot.ui.screens.BacktestScreen
import com.example.tradingbot.ui.screens.HistoryScreen
import com.example.tradingbot.ui.screens.SettingsScreen
import com.example.tradingbot.ui.screens.TerminalScreen
import com.example.tradingbot.ui.theme.PrimaryBlue
import com.example.tradingbot.ui.theme.SurfaceDark
import com.example.tradingbot.ui.theme.TextMuted
import com.example.tradingbot.ui.theme.TextPrimary
import com.example.tradingbot.ui.theme.TradingBotTheme

private enum class BotTab(val label: String, val title: String, val icon: ImageVector) {
    TERMINAL("Terminal", "SHARON TRADING BOT", Icons.Default.Home),
    HISTORY("History", "TRADE HISTORY", Icons.Default.List),
    BACKTEST("Backtest", "STRATEGY BACKTEST", Icons.Default.PlayArrow),
    SETTINGS("Settings", "BOT CONFIGURATION", Icons.Default.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TradingBotTheme { MainAppScreen() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen(viewModel: MainViewModel = viewModel()) {
    val notice by viewModel.accountMessage.collectAsState()
    var tab by rememberSaveable { mutableStateOf(BotTab.TERMINAL) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(tab.title, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SurfaceDark,
                    titleContentColor = TextPrimary
                )
            )
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth()) {
                notice?.let { message ->
                    Snackbar(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        action = {
                            TextButton(onClick = { viewModel.acknowledgeMessage(message) }) {
                                Text(if (message.canRetry) "Retry" else "Dismiss")
                            }
                        }
                    ) { Text(message.text) }
                }
                BotNavigation(tab) { tab = it }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                BotTab.TERMINAL -> TerminalScreen(viewModel)
                BotTab.HISTORY -> HistoryScreen(viewModel)
                BotTab.BACKTEST -> BacktestScreen(viewModel)
                BotTab.SETTINGS -> SettingsScreen(viewModel)
            }
        }
    }
}

@Composable
private fun BotNavigation(current: BotTab, onSelect: (BotTab) -> Unit) {
    val colors = NavigationBarItemDefaults.colors(
        selectedIconColor = Color.White,
        selectedTextColor = PrimaryBlue,
        unselectedIconColor = TextMuted,
        unselectedTextColor = TextMuted,
        indicatorColor = PrimaryBlue
    )
    NavigationBar(containerColor = SurfaceDark, tonalElevation = 0.dp) {
        BotTab.entries.forEach { tab ->
            val selected = tab == current
            NavigationBarItem(
                modifier = Modifier.testTag("tab_${tab.name.lowercase()}"),
                selected = selected,
                onClick = { onSelect(tab) },
                icon = { Icon(tab.icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
                label = {
                    Text(
                        tab.label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                    )
                },
                colors = colors
            )
        }
    }
}
