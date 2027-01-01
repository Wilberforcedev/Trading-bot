package com.example.tradingbot.ui

import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeStatus

internal val closedOutcomes = listOf(TradeStatus.WON, TradeStatus.LOST, TradeStatus.DRAW)

internal class TradeHistory(trades: List<Trade>) {
    private val closed = trades.filter { it.status in closedOutcomes }
    val markets = closed.map { it.symbol }.distinct().sorted()
    val closedCount = closed.size
    val cancelledCount = trades.count { it.status == TradeStatus.CANCELLED }
    val savedCount = closedCount + cancelledCount

    fun matching(market: String? = null, outcome: TradeStatus? = null): List<Trade> {
        if (market == null && outcome == null) return closed
        return closed.filter { trade ->
            (market == null || market == trade.symbol) && (outcome == null || outcome == trade.status)
        }
    }
}

internal fun balanceResetHint(accountReady: Boolean, botRunning: Boolean, hasOpenTrades: Boolean): String? =
    when {
        !accountReady -> "Balance reset is unavailable until the account loads."
        botRunning && hasOpenTrades -> "Pause the bot and wait for the open trade to close before resetting."
        botRunning -> "Pause the bot before resetting the balance."
        hasOpenTrades -> "Wait for the open trade to close before resetting the balance."
        else -> null
    }

internal data class TradeStats(
    val total: Int,
    val wins: Int,
    val draws: Int,
    val losses: Int,
    val netProfit: Double,
    val profitFactor: Double?
) {
    val winRate: Double get() = if (total == 0) 0.0 else 100.0 * wins / total
}

internal fun summarizeTrades(trades: List<Trade>): TradeStats {
    var wins = 0
    var draws = 0
    var losses = 0
    var grossWins = 0.0
    var grossLosses = 0.0
    var netProfit = 0.0

    for (trade in trades) {
        when (trade.status) {
            TradeStatus.WON -> {
                wins++
                grossWins += trade.profitLoss
            }
            TradeStatus.LOST -> {
                losses++
                grossLosses += trade.stake
            }
            TradeStatus.DRAW -> draws++
            TradeStatus.ACTIVE, TradeStatus.CANCELLED -> continue
        }
        netProfit += trade.profitLoss
    }

    return TradeStats(
        total = wins + losses + draws,
        wins = wins,
        draws = draws,
        losses = losses,
        netProfit = netProfit,
        profitFactor = if (grossLosses > 0) grossWins / grossLosses else null
    )
}
