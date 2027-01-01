# Python demo strategies

Use Python 3.10–3.12 and run the commands below from `Sharon_trading_bot`.

## Offline replay

The following commands use only the Python standard library.

```sh
python test_on_historical_data.py
python test_on_historical_data.py --expiry 2 --csv replay_trades.csv
python replay_report.py
python -m unittest discover
```

Open `Sharon_Replay.html` in a browser to explore the 25 bundled datasets. Change the expiry, pick a session and select a trade in the log or on the chart. The summary covers all files at that expiry. The chart shows the selected session’s wins, losses and draws. Select **Download CSV** to save just the trades shown in the log. The file name identifies the session, expiry and filter. A filter with no matches disables the button.

- `--expiry` accepts 1, 2 or 3 minutes and defaults to 1.
- `--csv PATH` exports every session at the selected expiry, with one row per settled trade. Entry and expiry times are Unix seconds in UTC.
- `python replay_report.py another_run.html` writes the interactive report to a new file. Both exports refuse to overwrite files or write inside the input directory.
- `python test_on_historical_data.py --legacy` reproduces the original one-minute summary. It keeps the original warm-up, reversed scoring and wraparound to the first candle for a final entry. Run this option on its own when checking older reports.

### Simulate a balance

Open **Simulate balance** in the report. The settings apply to one complete session at a time. Each trade uses the same stake. A win adds the stake multiplied by the payout percentage, a loss subtracts the stake and a draw leaves the balance unchanged. Payouts round half up to the nearest cent.

The chart starts at the deposit. Tap the line or move the slider to inspect the balance after each order. **Show largest drop** finds the first trade with the largest drawdown from an earlier peak. **Reset inputs** restores the defaults. The original trade log and its CSV export stay available even when the balance simulation stops early.

For the same calculation in a terminal, run this example from `Sharon_trading_bot`.

```sh
python simulate_balance.py --session AUDCADOTC_2024_2_2_18.csv --expiry 3 --deposit 1200 --stake 1 --payout 92 --stop-loss 2 --take-profit 10
```

The first two trades lose $1 each. The simulation stops at $1,198 because it has reached the $2 loss limit. The profit target and loss limit are measured from the starting deposit. An order that could take the balance below the minimum is skipped and the run stops. Use zero to disable either limit.

Omit `--session` to run all files with a fresh balance for each. The default deposit is $1,200 with a $1 stake, 92% payout, $500 loss limit, $1,000 profit target and one-minute expiry. Amounts accept up to two decimal places. Payouts use whole percentages from 0 to 100.

### How a trade is counted

Each file starts a fresh session. The replay reads columns by name and corrects the two mislabelled 2 February headers for AUD/CAD OTC and AUD/CHF OTC in memory. It checks that timestamps are one minute apart. The bundled CSV files stay unchanged.

The strategy needs at least 40 candles and can first enter at candle 36. It compares the 3-period and 8-period simple moving averages. A crossover must move strictly from one side to the other, with the last three closing prices moving in the same direction. Equal averages alone never trigger an order.

A rising price wins a CALL and a falling price wins a PUT. A tie counts as a draw. The strategy can enter again on the expiry candle. It skips signals without enough data to settle. Win rate is wins divided by all completed trades, including draws. The trade-count report is independent of the optional virtual balance calculation.

## Browser demos

Install Chrome, then run `python -m pip install -r requirements.txt`. The random forest also needs the .NET runtime used by `stock-indicators`.

Each script opens a separate Chrome profile at `~/.sharon-trading-bot`. It can click order buttons automatically on the Pocket Option demo page. Check the selected account, asset, stake and expiry before starting. Use a demo account only. Run one script at a time and press Ctrl+C to stop it.

| Command | Behaviour |
| --- | --- |
| `python po_bot.py` | Compares prices 60 ticks apart and adjusts the demo stake after a closed trade. The initial stake comes from the page. |
| `python po_bot_indicators.py` | Checks a 3/8 moving-average crossover and three consecutive closes. Set `SAVE_CSV` to `True` to save snapshots by asset and hour. |
| `python po_bot_ml.py` | Fits a 400-tree random forest on up to 200 candles. The original model maps a non-rising close to CALL and a rising close to PUT. It requires a probability above 60%. |
| `python po--bot.py` | Places CALL orders with a fixed $5 demo stake when the stochastic and moving-average conditions agree. Appends UTC prices and order attempts to `trades_log.csv`. |

The browser scripts depend on the site's page structure and message format. If a control changes or an order fails, inspect the account and trade history before restarting. The offline tests do not check the website.
