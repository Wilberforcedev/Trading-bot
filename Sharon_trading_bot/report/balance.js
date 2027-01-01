"use strict";

function simulateBalance(trades, { initialDeposit, baseStake, payoutPercent, stopLoss, takeProfit }) {
  function cents(value, label, min = 0) {
    const amount = Math.round(value * 100);
    if (!Number.isFinite(value) || value < min || value > 1000000 || amount / 100 !== value) {
      throw new RangeError(`${label} must be $${min} to $1,000,000 with up to two decimal places.`);
    }
    return amount;
  }

  const start = cents(initialDeposit, "Starting balance", 0.01);
  const stake = cents(baseStake, "Fixed stake", 0.01);
  const loss = cents(stopLoss, "Stop loss");
  const target = cents(takeProfit, "Profit target");
  if (!Number.isInteger(payoutPercent) || payoutPercent < 0 || payoutPercent > 100) {
    throw new RangeError("Payout must be a whole percentage from 0 to 100.");
  }

  const win = Math.floor((stake * payoutPercent + 50) / 100);
  let balance = start;
  let peak = start;
  let maxDrawdown = 0;
  const balances = [start / 100];

  function checkLimits() {
    if (loss && balance <= start - loss) return "LOSS_LIMIT";
    if (target && balance >= start + target) return "PROFIT_TARGET";
    if (loss && balance - stake < start - loss) return "STAKE_EXCEEDS_LIMIT";
    if (balance < stake) return "INSUFFICIENT_BALANCE";
    return null;
  }

  let stopReason = checkLimits();
  for (const { outcome } of trades) {
    if (stopReason) break;
    if (outcome === "WON") balance += win;
    else if (outcome === "LOST") balance -= stake;
    else if (outcome !== "DRAW") throw new RangeError("Unrecognized trade result.");

    balances.push(balance / 100);
    peak = Math.max(peak, balance);
    maxDrawdown = Math.max(maxDrawdown, peak - balance);
    stopReason = checkLimits();
  }

  return {
    balance: balance / 100, netProfit: (balance - start) / 100,
    maxDrawdown: maxDrawdown / 100, orders: balances.length - 1, stopReason, balances
  };
}
