"""Shared examples for the Android backtest, fixed-stake CLI and HTML report."""

import csv
import io
import json
import shutil
import subprocess
import unittest
from contextlib import redirect_stderr, redirect_stdout
from decimal import Decimal
from pathlib import Path

import simulate_balance as simulator
from test_on_historical_data import get_quotes, replay

HERE = Path(__file__).resolve().parent
FIXTURE = HERE.parent / "app/src/test/resources/balance_cases.csv"


def scenarios():
    with FIXTURE.open(newline="", encoding="utf-8") as source:
        for row in csv.DictReader(source):
            trades = replay(get_quotes(row["filename"]), int(row["expiry"]))
            yield row, list(trades)


class BalanceTests(unittest.TestCase):
    def test_replays_match_expected_balances_and_stops(self):
        for case, trades in scenarios():
            with self.subTest(case=case):
                plan = simulator.FixedStake(
                    deposit=Decimal(case["deposit"]),
                    stake=Decimal(case["stake"]),
                    payout=int(case["payout"]),
                    stop_loss=Decimal(case["stop_loss"]),
                    take_profit=Decimal(case["take_profit"]),
                )
                result = simulator.simulate(trades, plan)
                self.assertEqual(result.orders, int(case["orders"]))
                self.assertEqual(result.balance, Decimal(case["balance"]))
                self.assertEqual(result.net_profit, Decimal(case["net_profit"]))
                self.assertEqual(result.max_drawdown, Decimal(case["max_drawdown"]))
                self.assertEqual(result.stop_reason or "END", case["stop_reason"])

    @unittest.skipUnless(shutil.which("node"), "Node.js is needed to run the browser calculator")
    def test_report_calculator_matches_the_same_cases(self):
        inputs = []
        expected = []
        for row, trades in scenarios():
            inputs.append([[t._asdict() for t in trades], {
                "initialDeposit": float(row["deposit"]),
                "baseStake": float(row["stake"]),
                "payoutPercent": int(row["payout"]),
                "stopLoss": float(row["stop_loss"]),
                "takeProfit": float(row["take_profit"]),
            }])
            expected.append({
                "orders": int(row["orders"]),
                "balance": float(row["balance"]),
                "netProfit": float(row["net_profit"]),
                "maxDrawdown": float(row["max_drawdown"]),
                "stopReason": None if row["stop_reason"] == "END" else row["stop_reason"],
            })

        script = (HERE / "report/balance.js").read_text(encoding="utf-8")
        script += """
const cases = JSON.parse(require("node:fs").readFileSync(0, "utf8"));
console.log(JSON.stringify(cases.map(([trades, plan]) => simulateBalance(trades, plan))));
"""
        output = subprocess.check_output(["node", "-e", script], text=True, input=json.dumps(inputs))
        results = json.loads(output)
        for result, (trades, plan) in zip(results, inputs):
            balances = result.pop("balances")
            self.assertEqual(len(balances), result["orders"] + 1)
            self.assertLessEqual(result["orders"], len(trades))
            self.assertEqual(balances[0], plan["initialDeposit"])
            self.assertEqual(balances[-1], result["balance"])
            worst = max(max(balances[:i + 1]) - value for i, value in enumerate(balances))
            self.assertEqual(round(worst, 2), result["maxDrawdown"])
        self.assertEqual(results, expected)

    def test_invalid_inputs_are_rejected(self):
        bad_arguments = [
            ("--stake", "0"), ("--stake", "NaN"), ("--stake", "1.999"),
            ("--deposit", "0"), ("--deposit", "1000001"),
            ("--payout", "101"), ("--payout", "25.5"), ("--payout", "-1"),
            ("--stop-loss", "-5"), ("--take-profit", "Infinity"),
            ("--session", "missing.csv"),
        ]
        for option, value in bad_arguments:
            with self.subTest(option=option, value=value), redirect_stderr(io.StringIO()):
                with self.assertRaises(SystemExit) as error:
                    simulator.main([option, value])
                self.assertEqual(error.exception.code, 2)

    def test_session_selection_is_limited_to_the_requested_file(self):
        with redirect_stdout(io.StringIO()) as capture:
            simulator.main(["--session", "AUDCADOTC_2024_2_2_18.csv", "--take-profit", "1.84"])
        output = capture.getvalue()
        self.assertEqual(output.count(".csv"), 1)
        self.assertIn("1201.84", output)
        self.assertIn("profit target", output)
