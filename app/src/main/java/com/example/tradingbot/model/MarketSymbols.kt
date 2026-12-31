package com.example.tradingbot.model

data class MarketSymbol(
    val code: String,
    val name: String,
    val isOtc: Boolean,
    val payoutRate: Double = 0.92,
    val basePrice: Double = 1.0500,
    val volatility: Double = 0.00015
)

object MarketSymbols {
    val ALL = listOf(
        MarketSymbol("EUR/USD", "Euro / US Dollar", false, basePrice = 1.0850, volatility = 0.00012),
        otc("AUD/CAD", "AUD / CAD", 0.8920, 0.00015),
        otc("AUD/CHF", "AUD / CHF", 0.5840, 0.00014),
        MarketSymbol("AUD/JPY", "AUD / JPY", false, payoutRate = 0.91, basePrice = 98.450, volatility = 0.025),
        otc("AUD/NZD", "AUD / NZD", 1.0760, 0.00013),
        otc("CAD/CHF", "CAD / CHF", 0.6540, 0.00014),
        otc("EUR/GBP", "EUR / GBP", 0.8560, 0.00011),
        otc("EUR/JPY", "EUR / JPY", 161.20, 0.035),
        otc("EUR/NZD", "EUR / NZD", 1.7750, 0.00022),
        otc("EUR/RUB", "EUR / RUB", 98.500, 0.040),
        otc("AAPL", "Apple Inc.", 185.50, 0.045),
        otc("TSLA", "Tesla Inc.", 215.30, 0.080),
        otc("AMZN", "Amazon.com", 178.20, 0.050),
        otc("MSFT", "Microsoft", 420.10, 0.060),
        otc("BA", "Boeing Company", 204.80, 0.065),
        otc("MCD", "McDonald's", 290.40, 0.035),
        otc("NFLX", "Netflix Inc.", 630.00, 0.090)
    )

    private fun otc(code: String, name: String, price: Double, volatility: Double) =
        MarketSymbol("$code OTC", "$name (OTC)", isOtc = true, basePrice = price, volatility = volatility)

    fun find(code: String): MarketSymbol = ALL.firstOrNull { it.code == code } ?: ALL.first()
}
