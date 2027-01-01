package com.example.tradingbot.data

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.tradingbot.model.SignalType
import com.example.tradingbot.model.StrategyType
import com.example.tradingbot.model.Trade
import com.example.tradingbot.model.TradeStatus
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TradingDatabaseHelperTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "trading-test-${UUID.randomUUID()}.db"
    private var helper = TradingDatabaseHelper(context, name)

    @After
    fun deleteTestDatabase() {
        try {
            helper.close()
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun reopen() {
        helper.close()
        helper = TradingDatabaseHelper(context, name)
    }

    private fun order(id: String) = Trade(
        id = id,
        symbol = "EUR/USD",
        type = SignalType.CALL,
        stake = 10.0,
        entryPrice = 1.0,
        openTime = 1_700_000_000_000L,
        closeTime = 1_700_000_060_000L,
        status = TradeStatus.ACTIVE,
        martingaleStep = 2,
        strategy = StrategyType.PRICE_ACTION_TREND
    )

    @Test
    fun migrationKeepsVersionOneHistoryAndImportsZeroBalanceOnce() {
        // Freeze the previous schema so this test exercises onUpgrade, not onCreate.
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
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
            db.execSQL(
                """
                INSERT INTO trades VALUES (
                    'legacy', 'EUR/USD', 'CALL', 10, 1, 1.25,
                    1700000000000, 1700000060000, 'WON', 9, 2, 'PRICE_ACTION_TREND'
                )
                """.trimIndent()
            )
            db.version = 1
        }

        val migrated = helper.restore(0.0)
        assertEquals(0.0, migrated.balance, 0.0)
        assertEquals(listOf(order("legacy").settle(1.25, 0.9)), migrated.history)
        assertEquals(0, migrated.interrupted)
        reopen()
        assertEquals(migrated, helper.restore(1200.0))
        assertThrows(SQLiteException::class.java) { helper.openTrade(order("unfunded")) }
    }

    @Test
    fun onlyOneOrderCanBeOpenAndItMustBeFunded() {
        helper.restore(10.0)
        assertThrows(SQLiteException::class.java) {
            helper.openTrade(order("too-large").copy(stake = 10.01))
        }

        val first = order("first")
        helper.openTrade(first)
        assertThrows(SQLiteException::class.java) { helper.openTrade(order("second")) }
        assertEquals(10.0, helper.settle(first.settle(1.0, 0.9)), 0.0)
        val second = order("second")
        helper.openTrade(second)
        assertEquals(0.0, helper.settle(second.settle(0.75, 0.9)), 0.0)
        assertThrows(SQLiteException::class.java) { helper.openTrade(order("third")) }
    }

    @Test
    fun clearingHistoryKeepsTheOpenOrderAndResetWaitsForSettlement() {
        helper.restore(100.0)
        val previous = order("previous")
        helper.openTrade(previous)
        helper.settle(previous.settle(1.25, 0.9))

        val pending = order("pending")
        helper.openTrade(pending)
        helper.clearHistory()
        assertThrows(SQLiteException::class.java) { helper.resetBalance(500.0) }

        val loss = pending.settle(0.75, 0.9)
        assertEquals(99.0, helper.settle(loss), 0.0)
        helper.resetBalance(500.0)
        reopen()
        val saved = helper.restore(100.0)
        assertEquals(500.0, saved.balance, 0.0)
        assertEquals(listOf(loss), saved.history)
    }

    @Test
    fun restartCancelsAnInterruptedOrderOnceWithoutChangingTheBalance() {
        helper.restore(100.0)
        val pending = order("interrupted")
        helper.openTrade(pending)
        reopen()

        val restored = helper.restore(1200.0)
        assertEquals(1, restored.interrupted)
        assertEquals(100.0, restored.balance, 0.0)
        assertEquals(pending.copy(status = TradeStatus.CANCELLED), restored.history.single())
        assertThrows(SQLiteException::class.java) { helper.settle(pending.settle(1.25, 0.9)) }

        reopen()
        assertEquals(restored.copy(interrupted = 0), helper.restore(1200.0))
        helper.openTrade(order("replacement"))
    }

    @Test
    fun retryingACommittedSettlementCannotChangeTheBalanceTwice() {
        helper.restore(100.0)
        val pending = order("winner")
        helper.openTrade(pending)
        val wrongStake = pending.copy(stake = 30.0).settle(1.25, 0.9)
        assertThrows(SQLiteException::class.java) { helper.settle(wrongStake) }

        val win = pending.settle(1.25, 0.9)
        assertEquals(109.0, helper.settle(win), 0.0)
        reopen()

        assertEquals(109.0, helper.settle(win), 0.0)
        assertThrows(SQLiteException::class.java) { helper.settle(pending.settle(0.75, 0.9)) }
        val saved = helper.restore(100.0)
        assertEquals(109.0, saved.balance, 0.0)
        assertEquals(listOf(win), saved.history)
    }

    @Test
    fun fractionalPayoutsSurviveRepeatedSettlementAndRestart() {
        helper.restore(1.0)
        repeat(10) { index ->
            val pending = order("small-$index").copy(stake = 0.50)
            helper.openTrade(pending)
            helper.settle(pending.settle(1.25, 0.29))
        }
        reopen()
        val restored = helper.restore(1200.0)
        assertEquals(2.50, restored.balance, 0.0)
        assertTrue(restored.history.all { it.profitLoss == 0.15 })
        val last = order("last").copy(stake = restored.balance)
        helper.openTrade(last)
        assertEquals(0.0, helper.settle(last.settle(0.75, 0.29)), 0.0)
    }

    @Test
    fun failedBalanceWriteRollsBackTheTradeAndAllowsRetry() {
        helper.restore(100.0)
        val pending = order("retry")
        helper.openTrade(pending)
        val win = pending.settle(1.25, 0.9)
        val db = helper.writableDatabase
        db.execSQL(
            """
            CREATE TRIGGER reject_balance BEFORE UPDATE OF balance ON account
            BEGIN
                SELECT RAISE(ABORT, 'Simulated write failure');
            END
            """.trimIndent()
        )
        assertThrows(SQLiteException::class.java) { helper.settle(win) }
        db.execSQL("DROP TRIGGER reject_balance")

        // Calling restore here would cancel the trade before the retry.
        val sql = "SELECT status, close_price, profit_loss, balance FROM trades CROSS JOIN account"
        db.rawQuery(sql, null).use { row ->
            assertTrue(row.moveToFirst())
            assertEquals("ACTIVE", row.getString(0))
            assertTrue(row.isNull(1))
            assertEquals(0.0, row.getDouble(2), 0.0)
            assertEquals(100.0, row.getDouble(3), 0.0)
        }
        assertEquals(109.0, helper.settle(win), 0.0)
        assertEquals(listOf(win), helper.restore(100.0).history)
    }
}
