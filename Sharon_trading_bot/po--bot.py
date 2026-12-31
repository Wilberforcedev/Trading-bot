"""CALL-only demo strategy with a 10-price SMA and a slow stochastic."""

import csv
from collections import deque
from datetime import datetime, timezone
from pathlib import Path

from utils import run_demo

STAKE_USD = 5
SMA_LEN = 10
STO_K_PERIOD = 14
STO_SMOOTH_K = 3
STO_SMOOTH_D = 3
STO_OVERSOLD = 10
TRADE_COOLDOWN = 59
CSV_FILE = Path("trades_log.csv")


def write_csv(path, timestamp, candle, signal="", traded=""):
    with path.open("a", newline="", encoding="utf-8") as output:
        writer = csv.writer(output)
        if output.tell() == 0:
            writer.writerow(["timestamp", "open", "high", "low", "close", "signal", "traded"])
        writer.writerow([
            timestamp.isoformat(), candle.open, candle.high, candle.low, candle.close,
            signal, traded,
        ])


class Stochastic:
    def __init__(self):
        self.prices = deque(maxlen=SMA_LEN)
        self.highs = deque(maxlen=STO_K_PERIOD)
        self.lows = deque(maxlen=STO_K_PERIOD)
        self.raw_k = deque(maxlen=STO_SMOOTH_K)
        self.slow_k = deque(maxlen=STO_SMOOTH_D)
        self.previous = None

    def update(self, candle):
        self.prices.append(candle.close)
        self.highs.append(candle.high)
        self.lows.append(candle.low)
        if len(self.highs) < STO_K_PERIOD:
            return False

        high, low = max(self.highs), min(self.lows)
        self.raw_k.append(0 if high == low else 100 * (candle.close - low) / (high - low))
        if len(self.raw_k) < STO_SMOOTH_K:
            return False

        k = sum(self.raw_k) / STO_SMOOTH_K
        self.slow_k.append(k)
        if len(self.slow_k) < STO_SMOOTH_D:
            return False

        d = sum(self.slow_k) / STO_SMOOTH_D
        previous = self.previous
        self.previous = k, d
        if previous is None or len(self.prices) < SMA_LEN:
            return False

        previous_k, previous_d = previous
        sma = sum(self.prices) / SMA_LEN
        return candle.close > sma and d <= STO_OVERSOLD and previous_k <= previous_d < k


class CallStrategy:
    def __init__(self, page, symbol, log_path=CSV_FILE):
        self.page = page
        self.log_path = log_path
        self.last_trade = None
        self.select_symbol(symbol)

    def select_symbol(self, symbol):
        self.symbol = symbol
        self.stochastic = Stochastic()
        self.last_tick = 0

    def on_snapshot(self, snapshot):
        # The original oscillator starts with incoming prices, not the snapshot.
        if snapshot.history:
            self.last_tick = max(self.last_tick, snapshot.history[-1][0])

    def on_tick(self, tick):
        if tick.timestamp <= self.last_tick:
            return
        self.last_tick = tick.timestamp
        write_csv(self.log_path, datetime.fromtimestamp(tick.timestamp, timezone.utc), tick)
        signal = self.stochastic.update(tick)
        now = datetime.now(timezone.utc)
        if not signal or now.second != 0:
            return
        if self.last_trade and (now - self.last_trade).total_seconds() < TRADE_COOLDOWN:
            return

        status = "FAIL"
        try:
            field = self.page.find("#put-call-buttons-chart-1 .block--bet-amount input[type=text]")
            field.clear()
            field.send_keys(str(STAKE_USD))
            if float(field.get_attribute("value")) != STAKE_USD:
                raise RuntimeError("Could not confirm the demo stake")
            self.page.place(self.symbol, "call")
            self.last_trade = now
            status = "YES"
        finally:
            write_csv(self.log_path, now, tick, "CALL", status)


if __name__ == "__main__":
    run_demo(CallStrategy)
