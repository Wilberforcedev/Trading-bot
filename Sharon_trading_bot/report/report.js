const byId = id => document.getElementById(id);
const samples = JSON.parse(byId("samples").textContent);
const plot = byId("plot");
const colors = { WON: "#55e2bd", LOST: "#ff8290", DRAW: "#cbd6e5" };
let expiry = 1;
let market = samples[0];
let selected = null;
let markers = [];

const utc = timestamp => new Date(timestamp * 1000).toISOString();
const clock = timestamp => utc(timestamp).slice(11, 16);
const price = value => value.toFixed(5);

function nameOf(sample) {
  const code = sample.file.split("_")[0];
  return code.replace(/^([A-Z]{3})([A-Z]{3})(OTC)?$/, (_, a, b, otc) =>
    a + "/" + b + (otc ? " OTC" : "")
  );
}

function dateOf(sample) {
  return new Date(sample.candles[0].timestamp * 1000).toLocaleDateString("en-GB", {
    day: "numeric", month: "short", year: "numeric", timeZone: "UTC"
  });
}

function visibleTrades() {
  const filter = byId("filter").value;
  return market.trades[expiry].filter(t => !filter || t.outcome === filter);
}

function textNode(tag, text, className = "") {
  const el = document.createElement(tag);
  el.textContent = text;
  el.className = className;
  return el;
}

function countOutcomes(trades) {
  const counts = { WON: 0, LOST: 0, DRAW: 0 };
  for (const trade of trades) counts[trade.outcome]++;
  return counts;
}

function renderOverview() {
  const trades = samples.flatMap(sample => sample.trades[expiry]);
  const counts = countOutcomes(trades);
  byId("total").textContent = trades.length;
  byId("wins").textContent = counts.WON;
  byId("losses").textContent = counts.LOST;
  byId("draws").textContent = counts.DRAW;
  byId("rate").textContent = trades.length ? (100 * counts.WON / trades.length).toFixed(2) + "%" : "—";

  byId("mix").replaceChildren();
  for (const [result, n] of Object.entries(counts)) {
    if (!n) continue;
    const part = textNode("span", "", result.toLowerCase());
    part.style.flexGrow = n;
    byId("mix").append(part);
  }
  for (const button of document.querySelectorAll("[data-expiry]")) {
    button.setAttribute("aria-pressed", Number(button.dataset.expiry) === expiry);
  }
}

function renderMarkets() {
  const query = byId("search").value.toLowerCase().replaceAll("/", "").trim();
  const list = byId("markets");
  list.replaceChildren();
  samples.forEach((sample, index) => {
    const name = nameOf(sample);
    const start = clock(sample.candles[0].timestamp);
    const label = dateOf(sample) + " · " + start;
    const keywords = [name, label, sample.file].join(" ").replaceAll("/", "").toLowerCase();
    if (!keywords.includes(query)) return;

    const button = document.createElement("button");
    button.setAttribute("aria-pressed", sample === market);
    button.dataset.market = index;
    const count = textNode("small", sample.trades[expiry].length + " trades");
    const line = textNode("span", "", "row");
    line.append(textNode("b", name), count);
    button.append(line, textNode("small", label));
    button.addEventListener("click", () => selectMarket(index));
    list.append(button);
  });
  byId("file-count").textContent = list.childElementCount;
  if (!list.childElementCount) list.append(textNode("p", "No matching datasets."));
}

function selectMarket(index) {
  market = samples[index];
  byId("mobile-market").value = index;
  for (const button of byId("markets").querySelectorAll("button")) {
    button.setAttribute("aria-pressed", Number(button.dataset.market) === index);
  }
  byId("filter").value = "";
  renderBalance();
  renderDetail();
}

function renderDetail() {
  const first = market.candles[0].timestamp;
  const last = market.candles.at(-1).timestamp;
  byId("symbol").textContent = nameOf(market);
  const range = clock(first) + "–" + clock(last);
  byId("session").textContent = dateOf(market) + " · " + range + " · " + market.candles.length + " candles";

  const session = market.trades[expiry];
  const counts = countOutcomes(session);
  byId("session-summary").replaceChildren(
    "This session · ",
    textNode("span", counts.WON + (counts.WON === 1 ? " win" : " wins"), "won"), " · ",
    textNode("span", counts.LOST + (counts.LOST === 1 ? " loss" : " losses"), "lost"), " · ",
    counts.DRAW + (counts.DRAW === 1 ? " draw" : " draws")
  );

  const trades = visibleTrades();
  byId("log-count").textContent = trades.length + " of " + session.length;
  byId("download-csv").disabled = trades.length === 0;
  byId("empty").hidden = trades.length > 0;
  byId("orders").replaceChildren();
  for (const trade of trades) {
    const number = session.indexOf(trade) + 1;
    const row = document.createElement("tr");
    const action = textNode("button", "#" + number + "  " + trade.direction);
    const firstCell = document.createElement("td");
    firstCell.append(action);
    row.append(firstCell, textNode("td", clock(trade.entry_timestamp)),
      textNode("td", clock(trade.expiry_timestamp)), textNode("td", price(trade.entry_price)),
      textNode("td", price(trade.exit_price)), textNode("td", trade.outcome, trade.outcome.toLowerCase()));
    row.addEventListener("click", () => inspect(trade, false));
    byId("orders").append(row);
  }
  byId("orders").closest(".table-wrap").scrollTop = 0;
  inspect(trades[0] || null, false);
}

const dollars = new Intl.NumberFormat("en-US", { style: "currency", currency: "USD" });
const stopMessages = {
  LOSS_LIMIT: "The balance reached the loss limit.",
  PROFIT_TARGET: "The balance reached the profit target.",
  STAKE_EXCEEDS_LIMIT: "The next stake would risk more than the remaining loss limit.",
  INSUFFICIENT_BALANCE: "The remaining balance cannot cover the next stake."
};

function renderBalance() {
  const settings = {};
  for (const field of byId("sim-inputs").querySelectorAll("input")) {
    settings[field.id] = field.value === "" ? NaN : Number(field.value);
  }

  const trades = market.trades[expiry];
  const status = byId("sim-status");
  const values = byId("sim-values");
  let result;
  try {
    result = simulateBalance(trades, settings);
  } catch (error) {
    if (!(error instanceof RangeError)) throw error;
    values.hidden = true;
    byId("sim-curve").hidden = true;
    status.className = "lost";
    status.textContent = error.message;
    return;
  }

  values.hidden = false;
  byId("sim-balance").textContent = dollars.format(result.balance);
  const net = byId("sim-profit");
  net.textContent = dollars.format(result.netProfit);
  net.className = result.netProfit < 0 ? "lost" : result.netProfit > 0 ? "won" : "";
  byId("sim-drawdown").textContent = dollars.format(result.maxDrawdown);
  byId("sim-orders").textContent = result.orders + " of " + trades.length;
  status.className = "";
  status.textContent = stopMessages[result.stopReason] || "";
  drawBalance(result, trades);
}

function drawBalance({ balances, orders, netProfit, maxDrawdown }, trades) {
  byId("sim-curve").hidden = orders === 0;
  if (!orders) return;

  const low = Math.min(...balances);
  const high = Math.max(...balances);
  const x = i => 600 * i / orders;
  const y = price => high === low ? 51 : 7 + 88 * (high - price) / (high - low);
  const line = byId("sim-line");
  line.setAttribute("stroke", netProfit < 0 ? colors.LOST : netProfit > 0 ? colors.WON : colors.DRAW);
  line.setAttribute("points", balances.map((price, i) => x(i) + "," + y(price)).join(" "));
  for (const key of ["y1", "y2"]) byId("sim-start").setAttribute(key, y(balances[0]));

  let peak = balances[0];
  const drops = balances.map(balance => {
    peak = Math.max(peak, balance);
    return Math.round((peak - balance) * 100) / 100;
  });
  const slider = byId("sim-step");
  slider.max = orders;
  function show(index) {
    slider.value = index;
    const trade = trades[index - 1];
    const label = index ? "#" + index + " " + trade.direction + " · " + clock(trade.expiry_timestamp) + " UTC" : "Start";
    const text = label + " · " + dollars.format(balances[index]) + " · Drawdown " + dollars.format(drops[index]);
    byId("sim-point").textContent = text;
    slider.setAttribute("aria-valuetext", text);
    for (const key of ["x1", "x2"]) byId("sim-marker").setAttribute(key, x(index));
  }
  slider.oninput = () => show(Number(slider.value));
  byId("sim-worst").disabled = maxDrawdown === 0;
  byId("sim-worst").onclick = () => show(drops.indexOf(maxDrawdown));
  byId("sim-plot").onclick = event => {
    const { left, width } = event.currentTarget.getBoundingClientRect();
    if (width) show(Math.max(0, Math.min(orders, Math.round((event.clientX - left) / width * orders))));
  };
  show(orders);
}

function csvFilename(filename) {
  // A local filename could otherwise be evaluated as a spreadsheet formula.
  if (/^[\t\r\n]|^\s*[=+@＝＋－＠-]/u.test(filename)) filename = "'" + filename;
  return /[",\r\n]/.test(filename) ? '"' + filename.replaceAll('"', '""') + '"' : filename;
}

function csvPrice(value) {
  // Match Python's float formatting, independently of the chart's five decimals.
  if (value < 0.0001 || value >= 1e16) {
    return value.toExponential().replace(/e-(\d)$/, "e-0$1");
  }
  return Number.isInteger(value) ? value.toFixed(1) : String(value);
}

function tradesCsv(filename, trades) {
  const file = csvFilename(filename);
  const rows = ["filename,entry_timestamp,expiry_timestamp,direction,entry_price,exit_price,outcome"];
  for (const trade of trades) {
    rows.push([
      file, trade.entry_timestamp, trade.expiry_timestamp, trade.direction,
      csvPrice(trade.entry_price), csvPrice(trade.exit_price), trade.outcome
    ].join(","));
  }
  return rows.join("\r\n") + "\r\n";
}

function downloadTrades() {
  const trades = visibleTrades();
  if (!trades.length) return;

  const session = market.file.replace(/\.csv$/i, "").replace(/[^a-zA-Z0-9_-]+/g, "-").slice(0, 100);
  const filter = byId("filter").value.toLowerCase() || "all";
  const blob = new Blob([tradesCsv(market.file, trades)], { type: "text/csv;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = `Sharon-${session}-${expiry}min-${filter}.csv`;
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function inspect(trade, scroll = true) {
  selected = trade;
  const trades = visibleTrades();
  const position = trades.indexOf(trade);
  byId("previous").disabled = position <= 0;
  byId("next").disabled = position < 0 || position === trades.length - 1;
  const selection = byId("selection");
  selection.replaceChildren();
  if (trade) {
    const number = market.trades[expiry].indexOf(trade) + 1;
    selection.append(
      textNode("strong", "#" + number + "  " + trade.direction),
      textNode("span", clock(trade.entry_timestamp) + "  " + price(trade.entry_price) + " → " +
        clock(trade.expiry_timestamp) + "  " + price(trade.exit_price)),
      textNode("strong", trade.outcome, trade.outcome.toLowerCase())
    );
  } else {
    selection.textContent = "No trades in this view";
  }

  Array.from(byId("orders").rows).forEach((row, index) => {
    row.classList.toggle("active", index === position);
    row.querySelector("button").setAttribute("aria-pressed", index === position);
    if (scroll && index === position) {
      const tableView = row.closest(".table-wrap");
      tableView.scrollTop = row.offsetTop - tableView.clientHeight / 2;
    }
  });
  drawChart();
}

function drawChart() {
  const ctx = plot.getContext("2d");
  const width = plot.clientWidth;
  const height = plot.clientHeight;
  const ratio = window.devicePixelRatio || 1;
  plot.width = Math.round(width * ratio);
  plot.height = Math.round(height * ratio);
  ctx.scale(ratio, ratio);

  const candles = market.candles;
  const left = 4, right = width - 71, top = 12, bottom = height - 27;
  const slot = (right - left) / candles.length;
  const x = i => left + (i + 0.5) * slot;
  const showCandles = slot > 2;
  const lowest = Math.min(...candles.map(c => showCandles ? Math.min(c.low, c.open, c.close) : c.close));
  const highest = Math.max(...candles.map(c => showCandles ? Math.max(c.high, c.open, c.close) : c.close));
  const margin = Math.max((highest - lowest) * 0.1, 0.00001);
  const min = lowest - margin, max = highest + margin;
  const y = p => bottom - (p - min) / (max - min) * (bottom - top);
  const indexOfTime = ts => (ts - candles[0].timestamp) / 60;

  function line(x1, y1, x2, y2, color) {
    ctx.strokeStyle = color;
    ctx.beginPath();
    ctx.moveTo(x1, y1);
    ctx.lineTo(x2, y2);
    ctx.stroke();
  }

  ctx.fillStyle = "#9dafc7";
  ctx.font = "11px system-ui";
  ctx.textAlign = "right";
  for (let i = 0; i <= 4; i++) {
    const level = min + (max - min) * i / 4;
    line(left, y(level), right, y(level), "#26354b");
    ctx.fillText(price(level), width - 2, y(level) + 4);
  }
  const timeLabels = width < 540 ? 4 : 7;
  for (let i = 0; i < timeLabels; i++) {
    const index = Math.round(i * (candles.length - 1) / (timeLabels - 1));
    ctx.textAlign = i === 0 ? "left" : i === timeLabels - 1 ? "right" : "center";
    ctx.fillText(clock(candles[index].timestamp), x(index), height - 6);
  }

  if (showCandles) {
    candles.forEach((c, index) => {
      const color = c.close >= c.open ? "#399f91" : "#cc6071";
      line(x(index), y(c.high), x(index), y(c.low), color);
      ctx.fillStyle = color;
      ctx.fillRect(x(index) - slot * 0.32, Math.min(y(c.open), y(c.close)),
        slot * 0.64, Math.max(1, Math.abs(y(c.open) - y(c.close))));
    });
  } else {
    // At phone widths candles are less than two pixels apart.
    ctx.beginPath();
    candles.forEach((c, i) => ctx.lineTo(x(i), y(c.close)));
    ctx.strokeStyle = "#637796";
    ctx.stroke();
  }

  function average(period, color) {
    ctx.beginPath();
    ctx.strokeStyle = color;
    ctx.lineWidth = 1.45;
    for (let end = period; end <= candles.length; end++) {
      const sum = candles.slice(end - period, end).reduce((total, c) => total + c.close, 0);
      ctx.lineTo(x(end - 1), y(sum / period));
    }
    ctx.stroke();
  }
  average(8, "#81b8ff");
  average(3, "#ffc977");

  markers = visibleTrades().map(trade => ({
    trade, x: x(indexOfTime(trade.entry_timestamp)), y: y(trade.entry_price)
  }));
  for (const marker of markers) {
    const active = marker.trade === selected;
    if (active) {
      ctx.setLineDash([3, 4]);
      line(marker.x, top, marker.x, bottom, "#d0dff6");
      ctx.setLineDash([]);
      ctx.fillStyle = "#ffffff";
      ctx.beginPath();
      ctx.arc(marker.x, marker.y, 8, 0, Math.PI * 2);
      ctx.fill();
    }
    ctx.fillStyle = colors[marker.trade.outcome];
    ctx.strokeStyle = "#091524";
    ctx.beginPath();
    ctx.arc(marker.x, marker.y, active ? 6 : 4, 0, Math.PI * 2);
    ctx.fill();
    ctx.stroke();
  }
}

plot.addEventListener("click", event => {
  let nearest = null;
  let distance = Infinity;
  for (const marker of markers) {
    const delta = Math.hypot(event.offsetX - marker.x, event.offsetY - marker.y);
    if (delta < distance) {
      nearest = marker;
      distance = delta;
    }
  }
  if (nearest) inspect(nearest.trade);
});

function step(delta) {
  const trades = visibleTrades();
  const trade = trades[trades.indexOf(selected) + delta];
  if (trade) inspect(trade);
}

byId("previous").onclick = () => step(-1);
byId("next").onclick = () => step(1);
byId("filter").onchange = renderDetail;
byId("sim-inputs").oninput = renderBalance;
byId("sim-reset").onclick = () => {
  for (const field of byId("sim-inputs").querySelectorAll("input")) field.value = field.defaultValue;
  renderBalance();
};
byId("download-csv").onclick = downloadTrades;
byId("search").oninput = renderMarkets;
for (const option of document.querySelectorAll("[data-expiry]")) {
  option.onclick = () => {
    expiry = Number(option.dataset.expiry);
    renderOverview();
    renderMarkets();
    renderBalance();
    renderDetail();
  };
}
samples.forEach((sample, index) => {
  const label = nameOf(sample) + " · " + dateOf(sample) + " · " + clock(sample.candles[0].timestamp);
  byId("mobile-market").add(new Option(label, index));
});
byId("mobile-market").onchange = event => selectMarket(Number(event.target.value));
renderOverview();
renderMarkets();
selectMarket(0);
new ResizeObserver(drawChart).observe(plot);
