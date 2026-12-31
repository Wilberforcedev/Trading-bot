"""Run the 3/8 SMA strategy on demo candles."""

import csv
import logging
from datetime import datetime
from pathlib import Path

from prices import Candle, crossover
from utils import run_demo

SAVE_CSV = False


def save_history(asset, period, candles):
    now = datetime.now()
    code = "".join(char for char in asset.upper() if char.isalnum())
    directory = Path(f"data_{period // 60}m")
    directory.mkdir(exist_ok=True)
    path = directory / f"{code}_{now.year}_{now.month}_{now.day}_{now.hour}.csv"
    with path.open("w", encoding="utf-8", newline="") as output:
        writer = csv.writer(output)
        writer.writerow(["", *Candle._fields])
        for index, candle in enumerate(candles):
            writer.writerow([index, *candle])
    logging.info("Saved %s", path)


def sma_signal(candles):
    return crossover([candle.close for candle in candles[-9:]])


class CandleStrategy:
    def __init__(self, page, symbol, signal=sma_signal, save_csv=False):
        self.page = page
        self.signal = signal
        self.save_csv = save_csv
        self.select_symbol(symbol)

    def select_symbol(self, symbol):
        self.symbol = symbol
        self.period = 0
        self.candles = []

    def on_snapshot(self, snapshot):
        if not snapshot.candles or snapshot.period <= 0:
            return
        self.period = snapshot.period
        self.candles = snapshot.candles.copy()
        last = self.candles[-1]
        self.candles.append(last._replace(timestamp=last.timestamp + self.period))
        for timestamp, price in snapshot.history:
            self.update(timestamp, price)
        if self.save_csv:
            save_history(snapshot.asset, self.period, self.candles)
        logging.info("Loaded %d candles for %s", len(self.candles), self.symbol)

    def update(self, timestamp, price):
        current = self.candles[-1]
        self.candles[-1] = current.update(price)
        if timestamp % self.period or timestamp <= current.timestamp:
            return False
        # The boundary price closes this candle and opens the next one.
        self.candles.append(Candle(timestamp, price, price, price, price))
        return True

    def on_tick(self, tick):
        if not self.candles or tick.timestamp < self.candles[-1].timestamp:
            return
        if self.update(tick.timestamp, tick.close):
            signal = self.signal(self.candles[:-1])
            if signal:
                self.page.place(self.symbol, signal)


if __name__ == "__main__":
    run_demo(lambda page, symbol: CandleStrategy(page, symbol, save_csv=SAVE_CSV))
