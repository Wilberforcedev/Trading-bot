package com.example.tradingbot.engine

import com.example.tradingbot.model.BotConfig
import com.example.tradingbot.model.TradeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class StakePlanTest {
    @Test
    fun onlyStakeSettingsChangeThePlan() {
        val config = BotConfig()
        val original = StakePlan(config)
        assertEquals(original, StakePlan(config.copy(expirationSeconds = 120)))
        assertEquals(original, StakePlan(config.copy(selectedSymbol = "AUD/CAD")))
        val changed = StakePlan(config.copy(baseStake = 10.0))
        assertEquals(Stake(10.0, 1), changed.first)
        assertNotEquals(original, changed)
        assertNotEquals(original, StakePlan(config.copy(martingaleMultiplier = 1.5)))
        assertNotEquals(original, StakePlan(config.copy(maxMartingaleSteps = 3)))
    }

    @Test
    fun aLossCanReachHalfTheRemainingBalanceButCannotExceedIt() {
        val plan = StakePlan(5.0, 2.0, 3)
        val second = plan.next(plan.first, TradeStatus.LOST, 20.0)
        assertEquals(Stake(10.0, 2), second)
        assertEquals(plan.first, plan.next(plan.first, TradeStatus.LOST, 19.99))
        assertEquals(second, plan.next(second, TradeStatus.DRAW, 20.0))
        assertEquals(plan.first, plan.next(second, TradeStatus.WON, 29.2))
        assertEquals(plan.first, plan.next(Stake(20.0, 3), TradeStatus.LOST, 500.0))
    }
}
