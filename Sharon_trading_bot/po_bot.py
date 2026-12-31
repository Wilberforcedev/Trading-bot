"""Three-point momentum with a balance-based stake ladder on the demo page."""

import logging
import time
from datetime import datetime
from math import isfinite

from utils import run_demo

PERIOD = 60
MIN_PRICES = 460
MAX_PRICES = 1000
MARTINGALE_COEFFICIENT = 2.0

BALANCE = "header .balance-info-block__balance > span"
EXPIRY_MODE = "#put-call-buttons-chart-1 .block--expiration-inputs .control-buttons__wrapper svg"
CLOSED_TAB = "#bar-chart .right-widget-container .widget-slot__header .divider ul > li:nth-child(2)"
STAKE = "#put-call-buttons-chart-1 .block--bet-amount input[type=text]"
KEYPAD = "#modal-root .virtual-keyboard > div > div:nth-child({}) > div"
KEY_POSITIONS = (11, 7, 8, 9, 4, 5, 6, 1, 2, 3)


def get_amounts(balance):
    amount = min(balance, 20_000)
    amounts = []
    while amount >= 2 * MARTINGALE_COEFFICIENT:
        amount = int(amount / MARTINGALE_COEFFICIENT)
        amounts.append(amount)
    return [1, *reversed(amounts)]


def next_stake(current, amounts, result):
    if result == "win":
        return 1
    if result == "draw":
        return current
    if result != "loss":
        raise ValueError("Unknown trade result")
    if current not in amounts or current == amounts[-1]:
        return 1
    return amounts[amounts.index(current) + 1]


def trade_result(text):
    lines = text.splitlines()
    if len(lines) < 5 or not all(lines[3:5]):
        raise ValueError("Unrecognised closed trade")
    if lines[4] != "$0":
        return "win"
    return "draw" if lines[3] != "$0" else "loss"


def momentum(prices):
    now = prices[-1]
    previous = prices[-1 - PERIOD]
    earlier = prices[-1 - PERIOD * 2]
    if now < previous < earlier:
        return "put"
    if now > previous > earlier:
        return "call"
    return None


class TrendStrategy:
    def __init__(self, page, symbol):
        self.page = page
        self.pending_until = None
        self.select_symbol(symbol)

    def select_symbol(self, symbol):
        if self.pending_until is not None:
            raise RuntimeError("Asset changed with an unsettled demo trade")
        self.symbol = symbol
        self.prices = {}
        self.amounts = []

    def on_snapshot(self, snapshot):
        if snapshot.history:
            self.prices = dict(snapshot.history[-MAX_PRICES:])

    def balance(self):
        balance = float(self.page.find(BALANCE).text.replace(",", ""))
        if not isfinite(balance) or balance < 1:
            raise ValueError("Invalid or insufficient demo balance")
        return balance

    def enter_amount(self, field, amount):
        field.click()
        time.sleep(0.8)
        for digit in str(amount):
            self.page.find(KEYPAD.format(KEY_POSITIONS[int(digit)])).click()
            time.sleep(0.3)
        if int(field.get_attribute("value")) != amount:
            raise RuntimeError("The demo stake did not update")

    def settle(self):
        tab = self.page.find(CLOSED_TAB)
        if not tab.get_attribute("class"):
            tab.click()
        trades = self.page.find_all(".deals-list__item")
        if not trades:
            return False

        result = trade_result(trades[0].text)
        field = self.page.find(STAKE)
        current = int(field.get_attribute("value"))
        amount = next_stake(current, self.amounts, result)
        if amount != current:
            self.enter_amount(field, amount)
            if result == "win":
                self.amounts = get_amounts(self.balance())
        tab.click()
        logging.info("Last result: %s, next stake: %d", result, amount)
        return True

    def on_tick(self, tick):
        if self.prices and tick.timestamp <= next(reversed(self.prices)):
            return
        self.prices[tick.timestamp] = tick.close
        if len(self.prices) > MAX_PRICES:
            del self.prices[next(iter(self.prices))]
        if len(self.prices) < MIN_PRICES:
            return

        if self.pending_until is not None:
            if time.monotonic() < self.pending_until or not self.settle():
                return
            self.pending_until = None
        if datetime.now().second % 10:
            return

        signal = momentum(list(self.prices.values()))
        if not signal:
            return

        mode = self.page.find(EXPIRY_MODE)
        if "exp-mode-2.svg" in (mode.get_attribute("data-src") or ""):
            mode.click()
        if not self.amounts:
            self.amounts = get_amounts(self.balance())

        self.page.place(self.symbol, signal)
        self.pending_until = time.monotonic() + PERIOD + 5


if __name__ == "__main__":
    run_demo(TrendStrategy)
