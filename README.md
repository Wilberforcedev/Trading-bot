# Sharon Trading Bot

This repository contains an Android trading simulator and a set of Python demo strategies. They run independently. Both include the same 25 one-minute price files from February 2024.

## Android simulator

The app uses virtual funds and generates prices locally. Some markets start with a short history from the bundled CSV files. The app does not connect to a broker.

- **Terminal** lets you select a market, place a simulated CALL or PUT, or start the selected strategy. Only one order can be open at a time. Pausing the bot still lets an open order settle.
- **History** shows closed trades and their effect on the virtual balance. Clearing history and resetting the balance are separate actions.
- **Backtest** replays one file or the whole collection. You can cancel a run or expand a completed result to inspect the entry and expiry prices, stake, profit or loss and balance for each trade. Each file starts with a fresh balance. The largest drawdown is the biggest drop from a previous balance peak. Draws leave a losing streak unchanged.
- **Settings** controls the base stake, loss multiplier, step limit, expiry and strategy. The indicator threshold applies to both the terminal and the backtest. Changing the stake, multiplier or step limit resets the next stake without changing any open order.

The terminal and backtest use the same stake progression. A win resets the stake and a draw keeps it unchanged. After a loss, the next stake increases unless the step limit has been reached or the increase would use more than half the remaining balance. In either case the next order returns to the base stake. A backtest can also use a fixed stake.

Open the repository root in Android Studio, or install JDK 21 and Android SDK 36 and run the wrapper below. On Windows use `gradlew.bat`. The first run downloads Gradle 9.3.1 and the build dependencies.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The unit tests cover candle parsing, indicators, order settlement, stake progression, history totals and all 75 combinations of the bundled datasets and replay durations.

## Python scripts

The offline replay and tests use the Python standard library. From the repository root, run the following commands with Python 3.10–3.12.

```sh
python -m unittest discover -s Sharon_trading_bot
python Sharon_trading_bot/test_on_historical_data.py
python Sharon_trading_bot/replay_report.py
```

Open `Sharon_Replay.html` in a browser to compare expiry times, filter by outcome and follow each trade on a chart. The report includes the candle data and works offline. To export a trade log, run `python Sharon_trading_bot/test_on_historical_data.py --expiry 2 --csv replay_trades.csv`. Choose a new filename for each export.

The [Python guide](Sharon_trading_bot/README.md) covers the four browser demos and their dependencies. Launching a demo can submit orders automatically on the demo page. Importing a module or running the offline tests does not launch Chrome.

## Comparing the reports

For a like-for-like comparison, select **SMA Crossover** with periods 3 and 8, a fixed stake, enough virtual funds and the same expiry in both replays. Both require a strict crossover and three closing prices moving in the same direction. A CALL wins if the price rises, a PUT wins if it falls, and an unchanged price is a draw. Only one trade can be open at a time. Signals without a complete expiry are skipped.

The [shared reference](app/src/test/resources/sma_replay.csv) covers 25 files from February 2024. Each row in the table below is a separate run over the same files. The win rate includes draws in the total.

| Expiry | Trades | Wins | Losses | Draws |
| --- | ---: | ---: | ---: | ---: |
| 1 minute | 274 | 116 | 157 | 1 |
| 2 minutes | 272 | 113 | 153 | 6 |
| 3 minutes | 261 | 108 | 151 | 2 |

The Python flag `--legacy` reproduces the earlier one-minute report, including its reversed outcomes and end-of-file wraparound. Use it only to compare past runs. These historical counts do not establish profitability.

## Support the developer

[Donate via Telegram](https://t.me/willinh023) · Message @willinh023 for donation details.
