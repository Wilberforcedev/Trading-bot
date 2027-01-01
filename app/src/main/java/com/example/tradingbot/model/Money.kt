package com.example.tradingbot.model

import java.math.BigDecimal
import java.math.RoundingMode

internal fun roundMoney(value: Double): Double =
    BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()

// Multiply before rounding. For example, a 29% payout on $0.50 is exactly $0.145.
internal fun multiplyMoney(amount: Double, factor: Double): Double =
    BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(factor))
        .setScale(2, RoundingMode.HALF_UP).toDouble()
