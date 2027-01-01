package com.example.tradingbot.engine

import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.TradeStatus
import com.example.tradingbot.model.multiplyMoney
import com.example.tradingbot.model.roundMoney

internal data class Stake(val amount: Double, val step: Int = 1)

internal data class StakePlan(val base: Double, val multiplier: Double, val maxSteps: Int) {
    constructor(config: BotConfig) : this(
        config.baseStake, config.martingaleMultiplier, config.maxMartingaleSteps
    )

    val first = Stake(roundMoney(base))

    fun next(current: Stake, outcome: TradeStatus, balanceAfter: Double): Stake {
        return when (outcome) {
            TradeStatus.DRAW -> current
            TradeStatus.WON -> first
            TradeStatus.LOST -> {
                val amount = multiplyMoney(current.amount, multiplier)
                if (current.step < maxSteps && amount <= balanceAfter / 2) {
                    Stake(amount, current.step + 1)
                } else {
                    first
                }
            }
            TradeStatus.ACTIVE, TradeStatus.CANCELLED -> error("A stake can only advance after settlement.")
        }
    }
}
