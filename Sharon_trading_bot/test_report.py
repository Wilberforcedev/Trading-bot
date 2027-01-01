"""Check the data and file handling of the standalone HTML replay."""

import csv
import io
import json
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest.mock import patch

import replay_report
import test_on_historical_data as history


def embedded_samples(html):
    opening = '<script id="samples" type="application/json">'
    return json.loads(html.split(opening, 1)[1].split("</script>", 1)[0])


class ReportTests(unittest.TestCase):
    def test_offline_report_contains_every_expiry(self):
        html = replay_report.build_report()
        samples = embedded_samples(html)
        self.assertEqual(len(samples), 25)
        for expiry, expected in [("1", 274), ("2", 272), ("3", 261)]:
            total = sum(len(sample["trades"][expiry]) for sample in samples)
            self.assertEqual(total, expected)
        self.assertNotIn("/* script */", html)
        self.assertNotIn("/* styles */", html)
        self.assertNotIn("<script src=", html)
        self.assertIn('id="session-summary"', html)
        self.assertIn('id="download-csv"', html)

    def test_optional_balance_panel_includes_defaults_and_local_script(self):
        html = replay_report.build_report()
        self.assertRegex(html, r'<details [^>]*id="simulation">')
        self.assertIn("Simulate balance", html)
        self.assertIn("function simulateBalance(", html)
        defaults = {
            "initialDeposit": 1200, "baseStake": 1, "payoutPercent": 92,
            "stopLoss": 500, "takeProfit": 1000,
        }
        for field, value in defaults.items():
            self.assertRegex(html, rf'<input id="{field}" [^>]*value="{value}"')
        for field in ("balance", "profit", "drawdown", "orders", "status", "plot", "step", "reset", "worst"):
            self.assertIn(f'id="sim-{field}"', html)

    def test_report_has_unrounded_cli_fields_in_trade_order(self):
        filename = "AUDCADOTC_2024_2_2_18.csv"
        with (
            tempfile.TemporaryDirectory() as directory,
            patch.object(replay_report, "get_csv_files", return_value=[filename]),
            patch.object(history, "get_csv_files", return_value=[filename]),
            redirect_stdout(io.StringIO()),
        ):
            html = replay_report.build_report()
            sample, = embedded_samples(html)
            output = Path(directory) / "trades.csv"
            history.main(["--expiry", "2", "--csv", str(output)])
            with output.open(encoding="utf-8", newline="") as source:
                header, *rows = csv.reader(source)

        self.assertIn(",".join(header), html)
        expected = [
            [sample["file"], *(str(trade[field]) for field in header[1:])]
            for trade in sample["trades"]["2"]
        ]
        self.assertEqual(rows, expected)

    def test_filename_does_not_close_the_data_element(self):
        filename = "</script><script>alert(1)</script>"
        with patch.object(replay_report, "get_csv_files", return_value=[filename]), \
             patch.object(replay_report, "read_sample", return_value={"file": filename}):
            html = replay_report.build_report()
        self.assertNotIn(filename, html)
        self.assertEqual(embedded_samples(html), [{"file": filename}])

    def test_existing_file_is_untouched(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "report.html"
            path.write_text("saved report", encoding="utf-8")
            with patch.object(replay_report, "build_report", return_value="new"), \
                 redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                replay_report.main([str(path)])
            self.assertEqual(path.read_text(encoding="utf-8"), "saved report")
