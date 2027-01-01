"""Build a portable browser report from the same trades as the command-line replay."""

import argparse
import csv
import json
from pathlib import Path

from test_on_historical_data import DATA_DIR, EXPIRIES, MIN_CANDLES, get_csv_files, get_quotes, replay

TEMPLATE = Path(__file__).with_name("report")
DEFAULT_OUTPUT = Path("Sharon_Replay.html")


def read_sample(filename):
    candles = get_quotes(filename)
    if len(candles) < MIN_CANDLES:
        raise ValueError(f"{filename} needs at least {MIN_CANDLES} candles")

    return {
        "file": filename,
        "candles": [candle._asdict() for candle in candles],
        "trades": {
            minutes: [trade._asdict() for trade in replay(candles, minutes)]
            for minutes in EXPIRIES
        },
    }


def build_report():
    samples = [read_sample(name) for name in get_csv_files()]
    if not samples:
        raise ValueError(f"No candle files found in {DATA_DIR}")

    # Escape HTML delimiters even if a local filename contains markup.
    data = json.dumps(samples, separators=(",", ":"), allow_nan=False).replace("<", "\\u003c")
    html = (TEMPLATE / "index.html").read_text(encoding="utf-8")
    styles = (TEMPLATE / "report.css").read_text(encoding="utf-8")
    script = "\n".join(
        (TEMPLATE / name).read_text(encoding="utf-8") for name in ("balance.js", "report.js")
    )
    return html.replace("/* styles */", styles).replace("/* script */", script).replace("<!-- samples -->", data)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", nargs="?", type=Path, default=DEFAULT_OUTPUT)
    output = parser.parse_args(argv).output
    if output.suffix.lower() != ".html":
        parser.error("Choose an output filename ending in .html")
    if output.resolve().is_relative_to(DATA_DIR.resolve()):
        parser.error("Choose a location outside the candle directory")
    try:
        report = build_report()
        with output.open("x", encoding="utf-8") as destination:
            destination.write(report)
    except FileExistsError:
        parser.error(f"{output} already exists. Choose a new filename.")
    except (ValueError, OSError, csv.Error) as error:
        parser.error(str(error))
    print(f"Open {output.resolve()} in your browser.")


if __name__ == "__main__":
    main()
