"""Offline regression tests. No Chrome session or account is required."""

import base64
import csv
import json
import runpy
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

import test_on_historical_data as history
from po_bot import TrendStrategy, get_amounts, next_stake, trade_result
from po_bot_indicators import CandleStrategy
from po_bot_ml import choose_signal, feature_rows, ml_signal
from prices import Candle, Snapshot, crossover
from utils import DEMO_URL, DemoPage, market_updates, run_demo


def log_entry(payload):
    response = {"opcode": 2, "payloadData": base64.b64encode(json.dumps(payload).encode()).decode()}
    message = {"method": "Network.webSocketFrameReceived", "params": {"response": response}}
    return {"message": json.dumps({"message": message})}


def tick(timestamp, close):
    return Candle(timestamp, close, close, close, close)


class ReplayTests(unittest.TestCase):
    def test_crossovers_require_momentum(self):
        rising = [4, 4, 2, 4, 3, 4, 2, 3, 6]
        self.assertEqual(crossover(rising), "call")
        self.assertEqual(crossover([8 - price for price in rising]), "put")
        self.assertIsNone(crossover(rising[:-1]))
        self.assertIsNone(crossover(rising[:6] + [3, 2, 6]))
        self.assertIsNone(crossover([1] * 9))

    def test_empty_history(self):
        result = history.check_indicators([])
        self.assertEqual(result, (0, 0, 0, 0))
        self.assertEqual(result.win_percent, 0)

    def test_legacy_expiry_uses_the_first_price_after_the_last_candle(self):
        prices = [2] * 33 + [4, 4, 2, 4, 3, 4, 2, 3, 6]
        result = history.check_indicators([tick(i, price) for i, price in enumerate(prices)])
        self.assertEqual(result, (1, 1, 0, 0))

    def test_archived_report(self):
        files = [name for name in history.get_csv_files() if "_2024_2_" in name]
        self.assertEqual(len(files), 25)
        results = [history.check_indicators(history.get_quotes(name)) for name in files]
        self.assertEqual(tuple(map(sum, zip(*results))), (269, 156, 1, 112))

    def test_ml_features_skip_warmup_and_incomplete_values(self):
        indicators = Mock()
        indicators.get_awesome.return_value = [Mock(oscillator=1)] * 42
        indicators.get_parabolic_sar.return_value = [Mock(is_reversal=False)] * 42
        indicators.get_cci.return_value = [Mock(cci=-2)] * 42
        indicators.get_macd.return_value = [Mock(macd=3, signal=4)] * 41 + [Mock(macd=3, signal=None)]
        with patch.dict("sys.modules", stock_indicators=Mock(indicators=indicators)):
            self.assertEqual(list(feature_rows(range(42))), [(40, [1, 0, 1, 0])])

    def test_ml_threshold_is_strict(self):
        self.assertEqual(choose_signal(0.7, 0.3), "put")
        self.assertEqual(choose_signal(0.1, 0.9), "call")
        self.assertIsNone(choose_signal(0.6, 0.4))
        self.assertIsNone(ml_signal([]))


class FeedTests(unittest.TestCase):
    def test_skip_unrelated_messages_and_decode_both_price_layouts(self):
        entries = [
            {}, {"message": "invalid"}, log_entry([]), log_entry([["AUDCAD", 100, 1]]),
            log_entry([["EURUSD", "bad", 1]]), log_entry([["EURUSD", 100, "NaN"]]),
            log_entry([["EURUSD", 101, 1.5]]), log_entry([[102, "EURUSD", [2, 1, 3, 1]]]),
        ]
        self.assertEqual(list(market_updates(entries, "EUR/USD")), [
            tick(101, 1.5), Candle(102, 1, 2, 3, 1),
        ])

    def test_stock_alias_and_snapshot_order(self):
        snapshot = {
            "asset": "#AAPL_otc", "period": 60, "history": [[125, 3]],
            "candles": [[120, 2, 2, 2, 2], [60, 1, 1, 1, 1]],
        }
        entries = [log_entry(snapshot)]
        self.assertEqual(list(market_updates(entries, "Tesla OTC")), [])
        self.assertEqual(list(market_updates(entries, "Apple OTC")), [
            Snapshot("#AAPL_otc", 60, [(125, 3)], [tick(60, 1), tick(120, 2)])
        ])

    def test_candle_boundary_submits_once_and_never_replays_history(self):
        page = Mock()
        signal = Mock(return_value="put")
        strategy = CandleStrategy(page, "EUR/USD", signal)
        strategy.on_tick(tick(60, 1))
        strategy.on_snapshot(Snapshot("EURUSD", 60, [(180, 2)], [tick(60, 1)]))
        strategy.on_tick(tick(181, 4))
        signal.assert_not_called()
        strategy.on_tick(tick(240, 3))
        strategy.on_tick(tick(240, 3))
        signal.assert_called_once()
        self.assertEqual(signal.call_args.args[0][-1], Candle(180, 2, 3, 4, 2))
        page.place.assert_called_once_with("EUR/USD", "put")


class DemoTests(unittest.TestCase):
    def test_page_must_still_be_on_the_same_demo_asset(self):
        driver = Mock()
        page = DemoPage(driver)
        driver.current_url = "https://example.org/en/cabinet/demo-quick-high-low/"
        with self.assertRaises(RuntimeError):
            page.place("EUR/USD", "call")
        driver.current_url = DEMO_URL
        driver.find_elements.return_value = [Mock(text="AUD/CAD")]
        with self.assertRaises(RuntimeError):
            page.place("EUR/USD", "call")
        driver.find_element.assert_not_called()

    def test_browser_closed_on_navigation_error(self):
        with patch("utils.get_driver") as start:
            start.return_value.get.side_effect = RuntimeError("Offline")
            with self.assertRaisesRegex(RuntimeError, "Offline"):
                run_demo(TrendStrategy)
            start.return_value.quit.assert_called_once()

    def test_stake_progression(self):
        amounts = get_amounts(24)
        self.assertEqual(amounts, [1, 3, 6, 12])
        self.assertEqual(get_amounts(30_000), get_amounts(20_000))
        self.assertEqual(next_stake(3, amounts, "loss"), 6)
        self.assertEqual(next_stake(12, amounts, "loss"), 1)
        self.assertEqual(next_stake(3, amounts, "draw"), 3)
        self.assertEqual(next_stake(3, amounts, "win"), 1)
        self.assertEqual(trade_result("pair\ntime\nstake\n$0\n$0"), "loss")
        self.assertEqual(trade_result("pair\ntime\nstake\n$1\n$0"), "draw")
        self.assertEqual(trade_result("pair\ntime\nstake\n$1\n$1"), "win")
        with self.assertRaises(ValueError):
            trade_result("missing details")

    def test_pending_trade_blocks_another_order(self):
        page = Mock()
        page.find.return_value.text = "1,200"
        page.find.return_value.get_attribute.return_value = ""
        strategy = TrendStrategy(page, "EUR/USD")
        strategy.on_snapshot(Snapshot("EURUSD", 60, [(i, i) for i in range(1, 461)], []))
        with patch("po_bot.datetime") as clock:
            clock.now.return_value.second = 10
            strategy.on_tick(tick(461, 461))
            strategy.on_tick(tick(462, 462))
        page.place.assert_called_once_with("EUR/USD", "call")
        with self.assertRaisesRegex(RuntimeError, "unsettled"):
            strategy.select_symbol("GBP/USD")

    def test_stochastic_waits_for_a_bullish_crossover(self):
        script = runpy.run_path(str(Path(__file__).with_name("po--bot.py")))
        oscillator = script["Stochastic"]()
        for i in range(18):
            self.assertFalse(oscillator.update(Candle(i, 100, 100, 200, 100)))
        self.assertTrue(oscillator.update(Candle(18, 100, 101, 200, 100)))
        self.assertFalse(oscillator.update(Candle(19, 101, 102, 200, 100)))

    def test_stochastic_ignores_duplicate_prices_and_writes_one_header(self):
        script = runpy.run_path(str(Path(__file__).with_name("po--bot.py")))
        page = Mock()
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "log.csv"
            strategy = script["CallStrategy"](page, "EUR/USD", path)
            for i in range(1, 31):
                strategy.on_tick(tick(i, 1))
                strategy.on_tick(tick(i, 1))
            with path.open() as source:
                rows = list(csv.reader(source))
        self.assertEqual(len(rows), 31)
        self.assertEqual(rows[0][0], "timestamp")
        page.place.assert_not_called()


if __name__ == "__main__":
    unittest.main()
