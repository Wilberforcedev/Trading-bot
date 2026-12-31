"""Chrome performance logs and demo-page controls."""

import base64
import json
import logging
import time
from pathlib import Path
from urllib.parse import urlsplit

from prices import Snapshot, parse_snapshot, parse_tick

DEMO_URL = "https://pocketoption.com/en/cabinet/demo-quick-high-low/"
COMPANIES = {
    "Apple OTC": "#AAPL_otc",
    "American Express OTC": "#AXP_otc",
    "Boeing Company OTC": "#BA_otc",
    "Johnson & Johnson OTC": "#JNJ_otc",
    "McDonald's OTC": "#MCD_otc",
    "Tesla OTC": "#TSLA_otc",
    "Amazon OTC": "AMZN_otc",
    "VISA OTC": "VISA_otc",
    "Netflix OTC": "NFLX_otc",
    "Alibaba OTC": "BABA_otc",
    "ExxonMobil OTC": "#XOM_otc",
    "FedEx OTC": "FDX_otc",
    "FACEBOOK INC OTC": "#FB_otc",
    "Pfizer Inc OTC": "#PFE_otc",
    "Intel OTC": "#INTC_otc",
    "TWITTER OTC": "TWITTER_otc",
    "Microsoft OTC": "#MSFT_otc",
    "Cisco OTC": "#CSCO_otc",
    "Citigroup Inc OTC": "CITI_otc",
}


def get_driver():
    from selenium import webdriver

    options = webdriver.ChromeOptions()
    options.set_capability("goog:loggingPrefs", {"performance": "ALL"})
    # Keep the demo login separate from the user's normal Chrome session.
    options.add_argument(f"--user-data-dir={Path.home() / '.sharon-trading-bot'}")
    return webdriver.Chrome(options=options)


def matches_asset(symbol, asset):
    if COMPANIES.get(symbol) == asset:
        return True
    return symbol.replace("/", "").replace(" ", "").upper() == asset.replace("_", "").upper()


def market_updates(entries, symbol):
    for entry in entries:
        try:
            message = json.loads(entry["message"])["message"]
            if message.get("method") != "Network.webSocketFrameReceived":
                continue
            response = message["params"]["response"]
            if response.get("opcode") != 2:
                continue
            data = json.loads(base64.b64decode(response["payloadData"]))
            if isinstance(data, dict) and ("history" in data or "candles" in data):
                update = parse_snapshot(data)
                asset = update.asset
            elif isinstance(data, list) and data and isinstance(data[0], list):
                asset, update = parse_tick(data[0])
            else:
                continue
        except (AttributeError, KeyError, TypeError, ValueError, OverflowError):
            # Performance logs also contain unrelated HTTP and binary messages.
            continue
        if matches_asset(symbol, asset):
            yield update


class DemoPage:
    def __init__(self, driver):
        self.driver = driver

    def find(self, selector):
        return self.driver.find_element("css selector", selector)

    def find_all(self, selector):
        return self.driver.find_elements("css selector", selector)

    def is_demo(self):
        url = urlsplit(self.driver.current_url)
        location = url._replace(query="", fragment="").geturl().rstrip("/")
        return location == DEMO_URL.rstrip("/")

    def current_symbol(self):
        if not self.is_demo():
            return None
        labels = self.find_all(".current-symbol")
        return labels[0].text.strip() if labels else None

    def place(self, symbol, signal):
        if signal not in ("call", "put") or self.current_symbol() != symbol:
            raise RuntimeError("Demo page or asset changed before the order")
        self.find(f".btn-{signal}").click()
        logging.info("%s %s", symbol, signal.upper())


def run_demo(make_strategy):
    """Start Chrome only when a strategy script is executed directly."""
    driver = get_driver()
    page = DemoPage(driver)
    try:
        driver.get(DEMO_URL)
        logging.basicConfig(level=logging.INFO, format="%(asctime)s %(message)s")
        strategy = None
        while True:
            time.sleep(0.1)
            selected = page.current_symbol()
            if not selected:
                if strategy is not None and not page.is_demo():
                    raise RuntimeError("Left the demo page")
                continue
            if strategy is None or selected != strategy.symbol:
                # Let the selector settle, then request fresh history for this asset.
                time.sleep(5)
                if page.current_symbol() != selected:
                    continue
                if strategy is None:
                    strategy = make_strategy(page, selected)
                else:
                    strategy.select_symbol(selected)
                driver.get_log("performance")
                driver.refresh()
                continue

            for update in market_updates(driver.get_log("performance"), selected):
                if isinstance(update, Snapshot):
                    strategy.on_snapshot(update)
                else:
                    strategy.on_tick(update)
    except KeyboardInterrupt:
        logging.info("Stopped")
    finally:
        driver.quit()
