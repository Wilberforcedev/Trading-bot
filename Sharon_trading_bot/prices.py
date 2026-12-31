"""Prices shared by the Chrome feed and the historical replay."""

from math import isfinite
from typing import NamedTuple


class Candle(NamedTuple):
    timestamp: int
    open: float
    close: float
    high: float
    low: float

    def update(self, close):
        return self._replace(close=close, high=max(self.high, close), low=min(self.low, close))


def crossover(closes):
    """Confirm a strict 3/8 SMA crossover with three consecutive closes."""
    if len(closes) < 9:
        return None

    previous_fast = sum(closes[-4:-1]) / 3
    previous_slow = sum(closes[-9:-1]) / 8
    fast = sum(closes[-3:]) / 3
    slow = sum(closes[-8:]) / 8
    first, middle, last = closes[-3:]

    if previous_fast > previous_slow and fast < slow and first > middle > last:
        return "put"
    if previous_fast < previous_slow and fast > slow and first < middle < last:
        return "call"
    return None


def price(value):
    number = float(value)
    if not isfinite(number) or number <= 0:
        raise ValueError("Expected a positive price")
    return number


def parse_tick(packet):
    """Read either [asset, timestamp, ...] or [timestamp, asset, ...]."""
    first, second, *fields = packet
    try:
        timestamp = int(float(first))
        asset = second
    except (ValueError, TypeError):
        asset = first
        timestamp = int(float(second))

    # Some feeds put the OHLC values in a nested array after the header.
    values = []
    for field in fields:
        parts = field if isinstance(field, list) else [field]
        for value in parts:
            try:
                values.append(float(value))
            except (TypeError, ValueError):
                continue

    if not isinstance(asset, str) or timestamp <= 0 or not values:
        raise ValueError("Incomplete tick")
    close = price(values[0])
    opening = price(values[1]) if len(values) > 1 else close
    high = price(values[2]) if len(values) > 2 else max(opening, close)
    low = price(values[3]) if len(values) > 3 else min(opening, close)
    return asset, Candle(timestamp, opening, close, high, low)


class Snapshot(NamedTuple):
    asset: str
    period: int
    history: list[tuple[int, float]]
    candles: list[Candle]


def parse_snapshot(data):
    asset = data["asset"]
    if not isinstance(asset, str):
        raise ValueError("Missing asset name")
    history = [(int(float(ts)), price(value)) for ts, value in data.get("history", [])]
    candles = [
        Candle(int(float(ts)), price(opening), price(close), price(high), price(low))
        for ts, opening, close, high, low, *_ in reversed(data.get("candles", []))
    ]
    return Snapshot(asset, int(float(data.get("period", 0))), history, candles)
