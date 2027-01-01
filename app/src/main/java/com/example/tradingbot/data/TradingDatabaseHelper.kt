package com.example.tradingbot.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.content.contentValuesOf
import androidx.core.database.getDoubleOrNull
import androidx.core.database.sqlite.transaction
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.StrategyType
import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeStatus
import com.example.tradingbot.model.roundMoney

internal data class AccountSnapshot(val balance: Double, val history: List<Trade>, val interrupted: Int)

internal class TradingDatabaseHelper(context: Context, name: String = "trading_bot.db") :
    SQLiteOpenHelper(context, name, null, 2) {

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
        createAccountTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createAccountTable(db)
    }

    private fun createAccountTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE account (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                balance REAL NOT NULL CHECK (balance >= 0)
            )
            """.trimIndent()
        )
        // Version 1 stored completed trades only.
        db.execSQL("CREATE UNIQUE INDEX one_active_trade ON trades(status) WHERE status = 'ACTIVE'")
    }

    fun restore(initialBalance: Double): AccountSnapshot = writableDatabase.transaction {
        // The old balance can be zero. History may have been cleared or the balance reset.
        execSQL("INSERT OR IGNORE INTO account(id, balance) VALUES (1, ?)", arrayOf(roundMoney(initialBalance)))

        // The simulator did not run while the process was stopped. There is no closing quote.
        val interrupted = update(
            "trades", contentValuesOf("status" to TradeStatus.CANCELLED.name),
            "status = 'ACTIVE'", null
        )
        val history = rawQuery("SELECT * FROM trades ORDER BY open_time DESC", null).use { cursor ->
            buildList(cursor.count) {
                while (cursor.moveToNext()) add(cursor.readTrade())
            }
        }
        AccountSnapshot(readBalance(), history, interrupted)
    }

    fun openTrade(trade: Trade) {
        require(trade.status == TradeStatus.ACTIVE && trade.stake.isFinite() && trade.stake > 0)
        val row = contentValuesOf(
            "id" to trade.id,
            "symbol" to trade.symbol,
            "type" to trade.type.name,
            "stake" to trade.stake,
            "entry_price" to trade.entryPrice,
            "open_time" to trade.openTime,
            "close_time" to trade.closeTime,
            "status" to trade.status.name,
            "profit_loss" to 0.0,
            "martingale_step" to trade.martingaleStep,
            "strategy" to trade.strategy.name
        )
        writableDatabase.transaction {
            if (trade.stake > readBalance()) throw SQLiteException("Stake exceeds the saved balance")
            insertOrThrow("trades", null, row)
        }
    }

    fun settle(trade: Trade): Double = writableDatabase.transaction {
        require(trade.status in setOf(TradeStatus.WON, TradeStatus.LOST, TradeStatus.DRAW))
        require(trade.closePrice != null && trade.profitLoss.isFinite())
        val saved = rawQuery("SELECT * FROM trades WHERE id = ?", arrayOf(trade.id)).use {
            if (it.moveToFirst()) it.readTrade() else null
        }
        // A retry can arrive after a successful commit. Never apply the payout twice.
        if (saved == trade) return@transaction readBalance()
        val entry = trade.copy(status = TradeStatus.ACTIVE, closePrice = null, profitLoss = 0.0)
        if (saved != entry) throw SQLiteException("Trade does not match the open order")

        val result = contentValuesOf(
            "status" to trade.status.name,
            "close_price" to trade.closePrice,
            "profit_loss" to trade.profitLoss
        )
        val changed = update("trades", result, "id = ? AND status = 'ACTIVE'", arrayOf(trade.id))
        if (changed != 1) throw SQLiteException("Order is no longer open")
        val updated = roundMoney(readBalance() + trade.profitLoss)
        execSQL("UPDATE account SET balance = ? WHERE id = 1", arrayOf(updated))
        updated
    }

    fun clearHistory() {
        writableDatabase.delete("trades", "status <> 'ACTIVE'", null)
    }

    fun resetBalance(amount: Double) {
        require(amount.isFinite() && amount >= 0.01)
        val changed = writableDatabase.update(
            "account", contentValuesOf("balance" to roundMoney(amount)),
            "id = 1 AND NOT EXISTS (SELECT 1 FROM trades WHERE status = 'ACTIVE')", null
        )
        if (changed != 1) throw SQLiteException("The account is missing or has an open trade")
    }

    private fun SQLiteDatabase.readBalance(): Double {
        return rawQuery("SELECT balance FROM account WHERE id = 1", null).use {
            if (!it.moveToFirst()) throw SQLiteException("Missing simulator account")
            val amount = it.getDouble(0)
            if (!amount.isFinite()) throw SQLiteException("Invalid simulator balance")
            roundMoney(amount)
        }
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
