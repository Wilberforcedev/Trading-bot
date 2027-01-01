"""Offline checks for replay timing, prices and reported outcomes."""

import csv
import io
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest.mock import patch

import test_on_historical_data as history
from prices import Candle


# The last three prices confirm a CALL at the first eligible index, 35.
RISING = [2] * 27 + [4, 4, 2, 4, 3, 4, 2, 3, 6]


def quotes(prices):
    return [Candle(60 * i, price, price, price, price) for i, price in enumerate(prices, 1)]


class ReplayTests(unittest.TestCase):
    def test_empty_and_short_history(self):
        result = history.check_indicators([])
        self.assertEqual(result, (0, 0, 0, 0))
        self.assertEqual(result.win_percent, 0)
        self.assertEqual(history.check_indicators(quotes(RISING + [7] * 3)).orders, 0)

    def test_direction_and_outcome_at_first_possible_entry(self):
        for exit_price, outcome in [(7, "WON"), (6, "DRAW"), (5, "LOST")]:
            prices = RISING + [exit_price] * 4
            for direction, series in [("CALL", prices), ("PUT", [8 - p for p in prices])]:
                with self.subTest(direction=direction, outcome=outcome):
                    candles = quotes(series)
                    trade, = history.replay(candles)
                    self.assertEqual(trade.direction, direction)
                    self.assertEqual(trade.outcome, outcome)
                    self.assertEqual(trade.entry_timestamp, candles[35].timestamp)
                    self.assertEqual(trade.expiry_timestamp, candles[36].timestamp)

    def test_no_entry_before_index_35(self):
        self.assertEqual(list(history.replay(quotes(RISING[1:] + [7] * 5))), [])

    def test_second_signal_can_enter_at_expiry_but_never_before(self):
        candles = quotes(RISING + [2, 1, 1, 1, 1])
        first, second = history.replay(candles, expiry=2)
        self.assertEqual((first.direction, second.direction), ("CALL", "PUT"))
        self.assertEqual(first.expiry_timestamp, second.entry_timestamp)
        longer, = history.replay(candles, expiry=3)
        self.assertEqual(longer.entry_timestamp, first.entry_timestamp)
        self.assertEqual(longer.expiry_timestamp, candles[38].timestamp)

    def test_legacy_alone_wraps_expiry_back_to_start(self):
        candles = quotes([2] * 6 + RISING)
        self.assertEqual(history.check_indicators(candles), (0, 0, 0, 0))
        self.assertEqual(history.check_indicators(candles, legacy=True), (1, 1, 0, 0))
        self.assertEqual(history.check_indicators(quotes([2] * 6 + RISING + [7]), 2).orders, 0)

    def test_equal_averages_do_not_trigger_a_crossover(self):
        ties = {"AUDCAD_2024_2_5_11.csv": [98, 99], "EURCAD_2024_2_5_11.csv": [64]}
        for name, indexes in ties.items():
            candles = history.get_quotes(name)
            entries = {trade.entry_timestamp for trade in history.replay(candles)}
            for index in indexes:
                self.assertNotIn(candles[index].timestamp, entries)

    def test_each_market_and_expiry_matches_the_android_fixture(self):
        fixture = Path(__file__).resolve().parents[1] / "app/src/test/resources/sma_replay.csv"
        with fixture.open(newline="") as source:
            rows = list(csv.reader(source))[1:]
        self.assertEqual(len(rows), 75)
        for name, expiry, *expected in rows:
            with self.subTest(name=name, expiry=expiry):
                trades = list(history.replay(history.get_quotes(name), int(expiry)))
                totals = history.summarize(trades)
                actual = [
                    totals.orders, sum(t.direction == "CALL" for t in trades),
                    totals.wins, totals.draws, totals.losses,
                    trades[0].entry_timestamp, trades[-1].expiry_timestamp,
                ]
                self.assertEqual(actual, list(map(int, expected)))

    def test_archived_report(self):
        files = [name for name in history.get_csv_files() if "_2024_2_" in name]
        self.assertEqual(len(files), 25)
        samples = [history.get_quotes(name) for name in files]
        totals = {1: (274, 116, 1, 157), 2: (272, 113, 6, 153), 3: (261, 108, 2, 151)}
        for expiry, expected in totals.items():
            with self.subTest(expiry=expiry):
                results = [history.check_indicators(sample, expiry) for sample in samples]
                self.assertEqual(tuple(map(sum, zip(*results))), expected)
        legacy = [history.check_indicators(sample, legacy=True) for sample in samples]
        self.assertEqual(tuple(map(sum, zip(*legacy))), (269, 156, 1, 112))


class CandleFileTests(unittest.TestCase):
    def test_two_february_exports_with_mislabelled_headers(self):
        prices = {"AUDCADOTC_2024_2_2_18.csv": 0.89946, "AUDCHFOTC_2024_2_2_18.csv": 0.67054}
        for name, close in prices.items():
            self.assertEqual(history.get_quotes(name)[0].close, close)

    def test_correctly_labelled_prices_with_or_without_index(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "prices.csv"
            for prefix, index in [("", ""), (",", "0,")]:
                path.write_text(f"{prefix}timestamp,open,high,low,close\n{index}60,2,4,1,3\n")
                self.assertEqual(history.get_quotes(path), [Candle(60, 2, 3, 4, 1)])

    def test_gap_duplicate_reverse_and_fractional_seconds_rejected(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "prices.csv"
            for timestamp in [240, 120, 60, 180.1]:
                with self.subTest(timestamp=timestamp):
                    path.write_text(
                        f"timestamp,open,high,low,close\n120,1,1,1,1\n{timestamp},1,1,1,1\n"
                    )
                    with self.assertRaisesRegex(ValueError, "prices.csv:3:"):
                        history.get_quotes(path)


class ReportTests(unittest.TestCase):
    def test_trade_log_matches_console_and_preserves_existing_files(self):
        filename = "AUDCADOTC_2024_2_2_18.csv"
        with (
            tempfile.TemporaryDirectory() as folder,
            patch.object(history, "get_csv_files", return_value=[filename]),
        ):
            output = Path(folder) / "trades.csv"
            args = ["--expiry", "2", "--csv", str(output)]
            with redirect_stdout(io.StringIO()) as console:
                history.main(args)
            self.assertIn("Standard replay", console.getvalue())
            self.assertIn("All Orders: 15 Wins: 6 Draws: 0 Losses: 9", console.getvalue())
            with output.open(newline="") as source:
                rows = list(csv.DictReader(source))
            self.assertEqual(len(rows), 15)
            self.assertEqual(rows[0]["filename"], filename)
            self.assertEqual(rows[0]["direction"], "PUT")
            self.assertEqual(rows[0]["entry_price"], "0.89649")
            for row in rows:
                self.assertEqual(int(row["expiry_timestamp"]) - int(row["entry_timestamp"]), 120)
            self.assertEqual(sum(row["outcome"] == "WON" for row in rows), 6)
            output.write_text("keep me")
            with redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                history.main(args)
            self.assertEqual(output.read_text(), "keep me")

    def test_spreadsheet_formulas_in_filenames_are_exported_as_text(self):
        for filename in ["=1+2.csv", "+1.csv", "   -12.csv", "@quotes.csv", "\tprice.csv", "＝1.csv"]:
            with self.subTest(filename=filename):
                self.assertEqual(history.spreadsheet_filename(filename), "'" + filename)
        self.assertEqual(history.spreadsheet_filename("EUR,USD.csv"), "EUR,USD.csv")

    def test_legacy_mode_is_labelled(self):
        archive = [name for name in history.get_csv_files() if "_2024_2_" in name]
        with (
            patch.object(history, "get_csv_files", return_value=archive),
            redirect_stdout(io.StringIO()) as console,
        ):
            history.main(["--legacy"])
        self.assertIn("Legacy replay", console.getvalue())
        self.assertIn("All Orders: 269 Wins: 156 Draws: 1 Losses: 112", console.getvalue())

    def test_invalid_mode_expiry_and_output_location(self):
        with (
            tempfile.TemporaryDirectory() as folder,
            patch.object(history, "DATA_DIR", Path(folder)),
            redirect_stderr(io.StringIO()),
        ):
            path = Path(folder) / "trades.csv"
            invalid = [
                ["--expiry", "0"],
                ["--expiry", "4"],
                ["--legacy", "--expiry", "2"],
                ["--legacy", "--csv", "test.csv"],
                ["--csv", str(path)],
            ]
            for args in invalid:
                with self.subTest(args=args), self.assertRaises(SystemExit):
                    history.main(args)
            self.assertFalse(path.exists())


if __name__ == "__main__":
    unittest.main()
