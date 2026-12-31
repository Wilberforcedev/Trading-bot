"""Random-forest signals for the demo candle feed."""

import logging
from datetime import datetime

from po_bot_indicators import CandleStrategy
from utils import run_demo

WARMUP = 40
TRAINING_WINDOW = 200
THRESHOLD = 0.60


def get_quotes(candles):
    from stock_indicators.indicators.common.quote import Quote

    quotes = []
    for candle in candles:
        timestamp = datetime.fromtimestamp(candle.timestamp)
        prices = dict(open=candle.open, close=candle.close, high=candle.high, low=candle.low)
        try:
            quote = Quote(date=timestamp, volume=None, **prices)
        except ValueError:
            # Some .NET locales expect a comma as the decimal separator.
            local = {key: str(value).replace(".", ",") for key, value in prices.items()}
            quote = Quote(date=timestamp, volume=None, **local)
        quotes.append(quote)
    return quotes


def feature_rows(quotes, start=WARMUP):
    from stock_indicators import indicators

    awesome = indicators.get_awesome(quotes)
    sar = indicators.get_parabolic_sar(quotes)
    cci = indicators.get_cci(quotes)
    macd = indicators.get_macd(quotes)

    for index in range(start, len(quotes)):
        oscillator = awesome[index].oscillator
        commodity_index = cci[index].cci
        line = macd[index]
        if None in (oscillator, commodity_index, line.macd, line.signal):
            continue
        yield index, [
            int(oscillator >= 0),
            int(bool(sar[index].is_reversal)),
            int(commodity_index <= 0),
            int(line.macd >= line.signal),
        ]


def choose_signal(put, call):
    if put > THRESHOLD:
        return "put"
    if call > THRESHOLD:
        return "call"
    return None


def ml_signal(candles):
    if len(candles) < WARMUP + 3:
        return None

    from sklearn.ensemble import RandomForestClassifier
    from sklearn.model_selection import train_test_split

    quotes = get_quotes(candles)
    recent = candles[-TRAINING_WINDOW:]
    features, labels = [], []
    for index, row in feature_rows(quotes[-TRAINING_WINDOW:]):
        if index + 1 == len(recent):
            break
        features.append(row)
        # Preserve the original classifier: class 1 means a non-rising close,
        # and the demo maps that class to CALL.
        labels.append(int(recent[index + 1].close <= recent[index].close))

    if len(features) < 2:
        return None
    train, test, targets, expected = train_test_split(
        features, labels, test_size=0.2, random_state=42
    )
    if len(set(targets)) < 2:
        return None

    # Inference uses the full history so long-running indicators keep their state.
    latest = next(feature_rows(quotes, start=len(quotes) - 1), None)
    if latest is None:
        return None
    _, current = latest

    model = RandomForestClassifier(n_estimators=400)
    model.fit(train, targets)
    put, call = model.predict_proba([current])[0]
    logging.info("Accuracy %.2f, PUT %.2f, CALL %.2f", model.score(test, expected), put, call)
    return choose_signal(put, call)


if __name__ == "__main__":
    run_demo(lambda page, symbol: CandleStrategy(page, symbol, ml_signal))
