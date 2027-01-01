"""Replay each recorded session with a fixed virtual stake and optional balance limits."""

import argparse
import csv
from dataclasses import dataclass
from decimal import Decimal, InvalidOperation, ROUND_HALF_UP
from typing import Iterable

from test_on_historical_data import EXPIRIES, MIN_CANDLES, Trade, get_csv_files, get_quotes, replay

CENT = Decimal("0.01")
MAX_AMOUNT = Decimal("1000000")


def money(value: str) -> Decimal:
    try:
        amount = Decimal(value)
    except InvalidOperation as error:
        raise argparse.ArgumentTypeError("Enter an amount, for example 25.50") from error
    if not amount.is_finite() or not 0 <= amount <= MAX_AMOUNT or amount != amount.quantize(CENT):
        raise argparse.ArgumentTypeError("Enter 0 to 1000000 with at most two decimal places")
    return amount.quantize(CENT)


@dataclass(frozen=True)
class FixedStake:
    deposit: Decimal = Decimal("1200")
    stake: Decimal = Decimal("1")
    payout: int = 92
    stop_loss: Decimal = Decimal("500")
    take_profit: Decimal = Decimal("1000")

    def __post_init__(self):
        if self.deposit < CENT or self.stake < CENT:
            raise ValueError("The deposit and stake must be at least one cent")
        if not 0 <= self.payout <= 100:
            raise ValueError("Payout must be a whole percentage from 0 to 100")
        if self.stop_loss < 0 or self.take_profit < 0:
            raise ValueError("Limits cannot be negative")

    def stop_reason(self, balance: Decimal) -> str | None:
        change = balance - self.deposit
        if self.stop_loss and change <= -self.stop_loss:
            return "LOSS_LIMIT"
        if self.take_profit and change >= self.take_profit:
            return "PROFIT_TARGET"
        if self.stop_loss and change - self.stake < -self.stop_loss:
            return "STAKE_EXCEEDS_LIMIT"
        if balance < self.stake:
            return "INSUFFICIENT_BALANCE"
        return None


@dataclass(frozen=True)
class Result:
    orders: int
    balance: Decimal
    net_profit: Decimal
    max_drawdown: Decimal
    stop_reason: str | None


def simulate(trades: Iterable[Trade], plan: FixedStake) -> Result:
    win = (plan.stake * plan.payout / 100).quantize(CENT, rounding=ROUND_HALF_UP)
    profit = {"WON": win, "LOST": -plan.stake, "DRAW": Decimal(0)}
    balance = peak = plan.deposit
    drawdown = Decimal(0)
    orders = 0
    reason = plan.stop_reason(balance)
    if not reason:
        for trade in trades:
            balance += profit[trade.outcome]
            orders += 1
            peak = max(peak, balance)
            drawdown = max(drawdown, peak - balance)
            reason = plan.stop_reason(balance)
            if reason:
                break
    return Result(orders, balance, balance - plan.deposit, drawdown, reason)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.ArgumentDefaultsHelpFormatter)
    parser.add_argument("--expiry", type=int, choices=EXPIRIES, default=1, help="Expiry in minutes")
    parser.add_argument("--deposit", type=money, default="1200", help="Starting balance per session")
    parser.add_argument("--stake", type=money, default="1", help="Fixed stake per trade")
    parser.add_argument("--payout", type=int, default=92, help="Win payout as a whole percentage")
    parser.add_argument("--stop-loss", type=money, default="500", help="Maximum net loss, 0 to disable")
    parser.add_argument("--take-profit", type=money, default="1000", help="Net profit target, 0 to disable")
    parser.add_argument("--session", help="Replay a single CSV by its filename")
    args = parser.parse_args(argv)

    files = get_csv_files()
    if not files:
        parser.error("No candle files found")
    if args.session:
        if args.session not in files:
            parser.error("Choose a CSV filename in data_1m")
        files = [args.session]

    try:
        plan = FixedStake(args.deposit, args.stake, args.payout, args.stop_loss, args.take_profit)
        print(f"Fixed stake ${plan.stake:.2f} · Deposit ${plan.deposit:.2f} · "
              f"{plan.payout}% payout · {args.expiry} min · Each session starts fresh")
        print(f"{'Session':32} {'Trades':>6} {'Balance':>12} {'Net':>12} {'Drawdown':>12}  End reason")
        for name in files:
            candles = get_quotes(name)
            if len(candles) < MIN_CANDLES:
                raise ValueError(f"{name} needs at least {MIN_CANDLES} candles")
            result = simulate(replay(candles, args.expiry), plan)
            reason = result.stop_reason.replace("_", " ").lower() if result.stop_reason else "end of data"
            print(f"{name:32} {result.orders:6} {result.balance:12.2f} "
                  f"{result.net_profit:+12.2f} {result.max_drawdown:12.2f}  {reason}")
    except (ValueError, OSError, csv.Error) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
