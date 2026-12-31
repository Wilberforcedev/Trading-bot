"""Replay the original 3/8 SMA report against the bundled one-minute files."""

import csv
from pathlib import Path
from typing import NamedTuple

from prices import Candle, crossover, price

TIMEFRAME = 1  # minutes
EXPIRATION = 1  # candles
DATA_DIR = Path(__file__).resolve().parent / f"data_{TIMEFRAME}m"


class Result(NamedTuple):
    orders: int
    wins: int
    draws: int
    losses: int

    @property
    def win_percent(self):
        return round(100 * self.wins / self.orders, 2) if self.orders else 0.0


def get_csv_files():
    return sorted(path.name for path in DATA_DIR.glob("*.csv"))


def get_quotes(filename):
    candles = []
    with (DATA_DIR / filename).open(newline="", encoding="utf-8-sig") as source:
        rows = csv.reader(source)
        next(rows, None)
        # Two archived headers mislabel the prices. The rows all use the
        # original export order: index, timestamp, open, close, high, low.
        for line, row in enumerate(rows, start=2):
            if not row:
                continue
            try:
                _, timestamp, opening, close, high, low = row
                candles.append(Candle(
                    int(float(timestamp)), price(opening), price(close), price(high), price(low)
                ))
            except (ValueError, OverflowError) as error:
                raise ValueError(f"{filename}:{line}: invalid candle") from error
    return candles


def check_indicators(quotes):
    closes = [quote.close for quote in quotes]
    wins = draws = losses = 0
    for index in range(41, len(closes)):
        signal = crossover(closes[index - 8:index + 1])
        if not signal:
            continue
        # Match the historical script's negative indexing at the end of a file.
        # This wraps expiry back to the start and is only for reproducing its report.
        entry = closes[index]
        expiry = closes[(index + EXPIRATION) % len(closes)]
        if entry == expiry:
            draws += 1
        elif (signal == "put" and entry < expiry) or (signal == "call" and entry > expiry):
            wins += 1
        else:
            losses += 1
    return Result(wins + draws + losses, wins, draws, losses)


def report(name, result):
    print(f"{name} Orders: {result.orders} Wins: {result.wins} Draws: {result.draws} "
          f"Losses: {result.losses} Win percent: {result.win_percent} %")


def main():
    totals = Result(0, 0, 0, 0)
    for filename in get_csv_files():
        result = check_indicators(get_quotes(filename))
        report(filename, result)
        totals = Result(*(a + b for a, b in zip(totals, result)))
    print("---")
    report("All", totals)


if __name__ == "__main__":
    main()
