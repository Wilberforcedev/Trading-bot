# Python demo strategies

Use Python 3.10–3.12 and run the commands below from `Sharon_trading_bot`.

## Offline replay

```sh
python test_on_historical_data.py
python -m unittest discover
```

Both commands use only the standard library. The report reads the one-minute files in `data_1m` by position. Two older headers label the close as the high, but their rows use the same order as the other exports.

The replay retains the original scoring for comparison with previous runs. It counts a lower expiry as a CALL win and a higher expiry as a PUT win. An order on the final candle expires against the first candle in the file. These conventions differ from the Android simulator. Do not use this report to estimate returns.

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
