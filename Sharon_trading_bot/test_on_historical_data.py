"""Replay 3/8 SMA signals against the bundled one-minute candle files."""

import argparse
import csv
from collections import Counter
from decimal import Decimal
from pathlib import Path
from typing import NamedTuple

from prices import Candle, crossover, price

DATA_DIR = Path(__file__).resolve().parent / "data_1m"
MISLABELLED_EXPORTS = {"AUDCADOTC_2024_2_2_18.csv", "AUDCHFOTC_2024_2_2_18.csv"}
MIN_CANDLES = 40
FIRST_ENTRY = 35
EXPIRIES = (1, 2, 3)


class Trade(NamedTuple):
    entry_timestamp: int
    expiry_timestamp: int
    direction: str
    entry_price: float
    exit_price: float
    outcome: str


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


def get_quotes(filename, *, legacy=False):
    path = DATA_DIR / filename
    candles = []
    with path.open(newline="", encoding="utf-8-sig") as source:
        rows = csv.reader(source)
        header = [field.strip().lower() for field in next(rows, [])]
        # Only the February 2 exports put close before high despite the header.
        if path.name in MISLABELLED_EXPORTS and header[-3:] == ["high", "low", "close"]:
            header[-3:] = ["close", "high", "low"]
        if not all(header.count(name) == 1 for name in Candle._fields):
            raise ValueError(f"{path.name}: expected timestamp, open, close, high and low columns")
        columns = [header.index(name) for name in Candle._fields]
        for line, row in enumerate(rows, start=2):
            if not row:
                continue
            try:
                timestamp, opening, close, high, low = (row[i] for i in columns)
                seconds = float(timestamp)
                if not legacy and (not seconds.is_integer() or seconds <= 0):
                    raise ValueError("Expected a positive whole timestamp")
                candle = Candle(int(seconds), price(opening), price(close), price(high), price(low))
            except (IndexError, ValueError, OverflowError) as error:
                raise ValueError(f"{path.name}:{line}: invalid candle") from error
            if not legacy and candles and candle.timestamp != candles[-1].timestamp + 60:
                raise ValueError(f"{path.name}:{line}: expected consecutive 60-second candles")
            candles.append(candle)
    return candles


def sma_difference(closes, end):
    # Compare the means without rounding a division by three.
    return 8 * sum(closes[end - 3:end]) - 3 * sum(closes[end - 8:end])


def signal_at(closes, index):
    first, middle, last = closes[index - 2:index + 1]
    previous = sma_difference(closes, index)
    current = sma_difference(closes, index + 1)
    if first < middle < last and previous < 0 < current:
        return "CALL"
    if first > middle > last and previous > 0 > current:
        return "PUT"
    return None


def outcome(direction, entry, exit_price):
    if entry == exit_price:
        return "DRAW"
    won = exit_price > entry if direction == "CALL" else exit_price < entry
    return "WON" if won else "LOST"


def replay(quotes, expiry=1):
    """Yield settled trades. An expiry candle can also open the next trade."""
    if expiry not in EXPIRIES:
        raise ValueError("Expiry must be 1, 2 or 3 candles")
    if len(quotes) < MIN_CANDLES:
        return

    closes = [Decimal(str(quote.close)) for quote in quotes]
    index = FIRST_ENTRY
    while index + expiry < len(quotes):
        direction = signal_at(closes, index)
        if not direction:
            index += 1
            continue

        entry = quotes[index]
        closing = quotes[index + expiry]
        result = outcome(direction, entry.close, closing.close)
        yield Trade(
            entry.timestamp, closing.timestamp, direction, entry.close, closing.close, result
        )
        index += expiry


def legacy_result(quotes):
    """Reproduce the old reversed scoring and end-of-file wraparound."""
    closes = [quote.close for quote in quotes]
    wins = draws = losses = 0
    for index in range(41, len(closes)):
        signal = crossover(closes[index - 8:index + 1])
        if not signal:
            continue
        entry = closes[index]
        expiry = closes[(index + 1) % len(closes)]
        if entry == expiry:
            draws += 1
        elif (signal == "put" and entry < expiry) or (signal == "call" and entry > expiry):
            wins += 1
        else:
            losses += 1
    return Result(wins + draws + losses, wins, draws, losses)


def summarize(trades):
    counts = Counter(trade.outcome for trade in trades)
    return Result(counts.total(), counts["WON"], counts["DRAW"], counts["LOST"])


def check_indicators(quotes, expiry=1, *, legacy=False):
    if legacy:
        if expiry != 1:
            raise ValueError("Legacy replay only supports one-candle expiry")
        return legacy_result(quotes)
    return summarize(replay(quotes, expiry))


def report(name, result):
    print(f"{name} Orders: {result.orders} Wins: {result.wins} Draws: {result.draws} "
          f"Losses: {result.losses} Win percent: {result.win_percent} %")


def spreadsheet_filename(filename):
    # Spreadsheet programs may interpret a local filename as a formula.
    if filename.startswith(("\t", "\r", "\n")) or filename.lstrip().startswith(tuple("=+-@＝＋－＠")):
        return "'" + filename
    return filename


def run(expiry, legacy, output):
    if legacy:
        print("Legacy replay (reversed scoring and wraparound expiry)")
    else:
        print(f"Standard replay (3/8 SMA, {expiry}-candle expiry, one open trade at a time)")

    totals = Result(0, 0, 0, 0)
    export_rows = []
    for filename in get_csv_files():
        quotes = get_quotes(filename, legacy=legacy)
        if output:
            trades = list(replay(quotes, expiry))
            label = spreadsheet_filename(filename)
            export_rows.extend((label, *trade) for trade in trades)
            result = summarize(trades)
        else:
            result = check_indicators(quotes, expiry, legacy=legacy)
        report(filename, result)
        totals = Result(*(a + b for a, b in zip(totals, result)))
    print("---")
    report("All", totals)

    if output:
        with output.open("x", newline="", encoding="utf-8") as destination:
            writer = csv.writer(destination)
            writer.writerow(["filename", *Trade._fields])
            writer.writerows(export_rows)
        print(f"Saved {totals.orders} trades to {output}")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--expiry", type=int, choices=EXPIRIES, help="Expiry in candles (default 1)")
    parser.add_argument("--csv", type=Path, metavar="PATH", help="Save trades in a new CSV")
    parser.add_argument("--legacy", action="store_true", help="Replay the original report")
    args = parser.parse_args(argv)
    if args.legacy and (args.expiry is not None or args.csv):
        parser.error("--legacy runs the original report without --expiry or --csv")
    if args.csv:
        if args.csv.resolve().is_relative_to(DATA_DIR.resolve()):
            parser.error("Save the trade log outside the input directory")
        if args.csv.exists():
            parser.error(f"{args.csv} already exists. Choose a new output file.")
    try:
        run(args.expiry or 1, args.legacy, args.csv)
    except (ValueError, OSError, csv.Error) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
