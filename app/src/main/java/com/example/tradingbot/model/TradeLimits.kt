package com.example.tradingbot.model

enum class EntryBlock(val description: String) {
    LOSS_LIMIT("The loss limit has been reached."),
    PROFIT_TARGET("The profit target has been reached."),
    STAKE_EXCEEDS_LIMIT("Losing the next stake would exceed the loss limit."),
    INSUFFICIENT_BALANCE("The balance cannot cover the next stake.")
}

/** Both limits measure the change from the original deposit, even after a restart. */
internal class TradeLimits(initialDeposit: Double, stopLoss: Double, takeProfit: Double) {
    constructor(config: BotConfig) : this(config.initialDeposit, config.stopLoss, config.takeProfit)

    init {
        require(initialDeposit.isFinite() && initialDeposit >= 0.01) {
            "The starting balance must be at least one cent."
        }
        require(validLimit(stopLoss) && validLimit(takeProfit)) {
            "Use a positive amount for each limit, or zero to switch it off."
        }
    }

    private val deposit = roundMoney(initialDeposit)
    val lossFloor = if (stopLoss == 0.0) null else roundMoney(deposit - roundMoney(stopLoss))
    val profitTarget = if (takeProfit == 0.0) null else roundMoney(deposit + roundMoney(takeProfit))

    fun blockReason(balance: Double, stake: Double): EntryBlock? {
        if (!balance.isFinite() || !stake.isFinite() || stake < 0.01) return EntryBlock.INSUFFICIENT_BALANCE
        val available = roundMoney(balance)
        val amount = roundMoney(stake)
        return when {
            lossFloor != null && available <= lossFloor -> EntryBlock.LOSS_LIMIT
            profitTarget != null && available >= profitTarget -> EntryBlock.PROFIT_TARGET
            // A loss may reach the floor exactly, but it must never cross it.
            lossFloor != null && roundMoney(available - amount) < lossFloor -> EntryBlock.STAKE_EXCEEDS_LIMIT
            amount > available -> EntryBlock.INSUFFICIENT_BALANCE
            else -> null
        }
    }

    private fun validLimit(value: Double) = value.isFinite() && (value == 0.0 || value >= 0.01)
}
