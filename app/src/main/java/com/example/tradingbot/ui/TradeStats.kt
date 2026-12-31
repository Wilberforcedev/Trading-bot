package com.example.tradingbot.ui

import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeStatus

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
            TradeStatus.ACTIVE -> continue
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
