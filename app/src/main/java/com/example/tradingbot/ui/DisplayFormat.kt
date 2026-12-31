package com.example.tradingbot.ui

import java.util.Locale
import kotlin.math.abs

fun money(amount: Double): String {
    val sign = if (amount < 0) "-" else ""
    return sign + "$" + "%,.2f".format(Locale.US, abs(amount))
}

fun signedMoney(amount: Double): String = if (amount > 0) "+${money(amount)}" else money(amount)

fun price(value: Double): String = "%.5f".format(Locale.US, value)
