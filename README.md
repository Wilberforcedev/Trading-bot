# Sharon Trading Bot

This repository contains an Android trading simulator and a set of Python demo strategies. They run independently. Both include the same 25 one-minute price files from February 2024.

## Android simulator

The app uses virtual funds and generates prices locally. Some markets start with a short history from the bundled CSV files. The app does not connect to a broker.

- **Terminal** lets you select a market, place a simulated CALL or PUT, or start the selected strategy. Only one order can be open at a time. Pausing the bot still lets an open order settle.
- **History** shows closed trades and their effect on the virtual balance. Clearing history and resetting the balance are separate actions.
- **Backtest** replays one file or the whole collection. Each file starts with a fresh balance.
- **Settings** controls the base stake, loss multiplier, step limit, expiry and strategy. The indicator ensemble uses a weighted score. Its threshold applies to the terminal.

Open the repository root in Android Studio. For a command-line build, use JDK 21, Android SDK 36 and Gradle 9.3.1. Run from the repository root.

```sh
gradle :app:testDebugUnitTest :app:assembleDebug
```

The unit tests cover candle parsing, indicators, order settlement, stake progression, history totals and a replay of the bundled AUD/CAD sample.

## Python scripts

The offline replay and tests use the Python standard library. From the repository root, run the following commands with Python 3.10–3.12.

```sh
python -m unittest discover -s Sharon_trading_bot
python Sharon_trading_bot/test_on_historical_data.py
```

The [Python guide](Sharon_trading_bot/README.md) covers the four browser demos and their dependencies. Launching a demo can submit orders automatically on the demo page. Importing a module or running the offline tests does not launch Chrome.

## Comparing the reports

The Android and Python backtests have different rules. Android reads the column headers and counts a rising CALL or falling PUT as a win. Python uses the original export positions and historical scoring, which reverses those outcomes and wraps the final expiry to the first row. Two older CSV files also have inconsistent column headers. Use the replay to compare code changes against earlier runs.

## Support the developer

[Donate via Telegram](https://t.me/willinh023) · Message @willinh023 for donation details.
