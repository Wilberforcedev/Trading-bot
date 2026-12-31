package com.example.tradingbot.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.content.contentValuesOf
import androidx.core.database.getDoubleOrNull
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.StrategyType
import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeStatus

internal class TradingDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context, "trading_bot.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE trades (
                id TEXT PRIMARY KEY,
                symbol TEXT NOT NULL,
                type TEXT NOT NULL,
                stake REAL NOT NULL,
                entry_price REAL NOT NULL,
                close_price REAL,
                open_time INTEGER NOT NULL,
                close_time INTEGER NOT NULL,
                status TEXT NOT NULL,
                profit_loss REAL NOT NULL,
                martingale_step INTEGER NOT NULL,
                strategy TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Missing trades migration from $oldVersion to $newVersion")
    }

    fun insertTrade(trade: Trade) {
        val row = contentValuesOf(
            "id" to trade.id,
            "symbol" to trade.symbol,
            "type" to trade.type.name,
            "stake" to trade.stake,
            "entry_price" to trade.entryPrice,
            "close_price" to trade.closePrice,
            "open_time" to trade.openTime,
            "close_time" to trade.closeTime,
            "status" to trade.status.name,
            "profit_loss" to trade.profitLoss,
            "martingale_step" to trade.martingaleStep,
            "strategy" to trade.strategy.name
        )
        writableDatabase.replaceOrThrow("trades", null, row)
    }

    fun getAllTrades(): List<Trade> {
        val query = "SELECT * FROM trades ORDER BY close_time DESC"
        return readableDatabase.rawQuery(query, null).use { cursor ->
            buildList(cursor.count) {
                while (cursor.moveToNext()) add(cursor.readTrade())
            }
        }
    }

    fun clearAllTrades() {
        writableDatabase.delete("trades", null, null)
    }
}

private fun Cursor.readTrade(): Trade {
    fun text(name: String) = getString(getColumnIndexOrThrow(name))
    fun number(name: String) = getDouble(getColumnIndexOrThrow(name))

    return Trade(
        id = text("id"),
        symbol = text("symbol"),
        type = SignalType.valueOf(text("type")),
        stake = number("stake"),
        entryPrice = number("entry_price"),
        closePrice = getDoubleOrNull(getColumnIndexOrThrow("close_price")),
        openTime = getLong(getColumnIndexOrThrow("open_time")),
        closeTime = getLong(getColumnIndexOrThrow("close_time")),
        status = TradeStatus.valueOf(text("status")),
        profitLoss = number("profit_loss"),
        martingaleStep = getInt(getColumnIndexOrThrow("martingale_step")),
        strategy = storedStrategy(text("strategy"))
    )
}

internal fun storedStrategy(name: String?): StrategyType =
    StrategyType.entries.find { it.name == name } ?: StrategyType.SMA_CROSSOVER
