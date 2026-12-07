#!/usr/bin/env python3
"""
Run every gold strategy on the same 1-minute data and draw one comparison dashboard.

Usage
  python3 compare_real.py ../data/xauusdt_1m_binance.csv --out ../results_real
P/L is in $ per 1 oz traded (= per 0.01 lot on most MT5 gold contracts), after --cost.
"""
import argparse
import os
import sys

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt  # noqa: E402
import pandas as pd  # noqa: E402

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import crt_backtest  # noqa: E402
import evt_strategy  # noqa: E402
import fvg_sweep_backtest  # noqa: E402
import orb_backtest  # noqa: E402
from orb_backtest import ET, load_bars  # noqa: E402

BG, PANEL, FG, MUTED, GRID = "#0f1115", "#171a21", "#e6e8ee", "#8b93a7", "#262b36"
COLORS = ["#f5b942", "#5fd38d", "#5b8def", "#ff6b6b", "#c084fc", "#2dd4bf", "#f472b6"]


def ts(date, hhmm):
    return pd.Timestamp(f"{date} {hhmm}").tz_localize(ET)


def collect(csv, cost):
    bars = load_bars(csv, "UTC")
    m1 = evt_strategy.load_1m(csv)
    out = {}

    tr, _ = orb_backtest.run(bars, None, None, cost=cost)
    t = tr.dropna(subset=["trail_after_2R"])
    out["9:30 ORB (trail after 2R)"] = pd.DataFrame(
        {"time": [ts(d, e) for d, e in zip(t.date, t.entry_time)], "R": t.trail_after_2R,
         "usd": t.trail_after_2R * t.risk})

    for name, mode in [("Silver Bullet FVG (liquidity TP)", "liquidity"), ("Silver Bullet FVG (2R TP)", "rr")]:
        t = fvg_sweep_backtest.run(bars, None, None, cost=cost, target_mode=mode).dropna(subset=["R"])
        out[name] = pd.DataFrame({"time": [ts(d, f) for d, f in zip(t.date, t.fvg_time)], "R": t.R,
                                  "usd": t.R * t.risk})

    t = crt_backtest.run(bars, cost=cost)
    t = t.dropna(subset=["R"]) if "R" in t else t.iloc[0:0]
    out["CRT robot"] = pd.DataFrame({"time": [ts(d, m) for d, m in zip(t.date, t.mss_time)], "R": t.R,
                                     "usd": t.R * t.risk})

    for rule in ("fade", "follow"):
        t, _ = evt_strategy.run(m1, rule=rule, cost=cost)
        out[f"EVT extreme move ({rule})"] = pd.DataFrame({"time": t.entry_time, "R": t.R, "usd": t.usd})
    return out, bars


def summary(df):
    if df.empty:
        return dict(trades=0, win=0, usd=0, R=0, pf=0, dd=0)
    w, l = df.usd[df.usd > 0].sum(), -df.usd[df.usd <= 0].sum()
    eq = df.usd.cumsum()
    return dict(trades=len(df), win=(df.usd > 0).mean(), usd=df.usd.sum(), R=df.R.sum(),
                pf=w / l if l > 0 else float("inf"), dd=(eq - eq.cummax()).min())


def dashboard(out, bars, path):
    fig = plt.figure(figsize=(14, 9.5), facecolor=BG)
    gs = fig.add_gridspec(2, 1, height_ratios=[1.25, 1], hspace=0.3)
    fig.suptitle("Gold strategies · real-data backtest", color=FG, fontsize=16, fontweight="bold",
                 x=0.06, ha="left", y=0.97)
    fig.text(0.06, 0.935, f"Binance gold perpetual, 1-min candles, {bars.index[0]:%d %b} – {bars.index[-1]:%d %b %Y} "
             "(weekends excluded). P/L per 0.01 lot (1 oz), after $0.30 cost per trade.", color=MUTED, fontsize=9)

    ax = fig.add_subplot(gs[0])
    ax.set_facecolor(PANEL)
    for s in ax.spines.values():
        s.set_color(GRID)
    ax.tick_params(colors=MUTED, labelsize=8)
    ax.grid(color=GRID, lw=0.6)
    ax.set_title("Account growth per 0.01 lot ($)", color=FG, fontsize=11, loc="left", fontweight="bold")
    ax.axhline(0, color=MUTED, lw=0.8)
    start = bars.index[0]
    for (name, df), c in zip(out.items(), COLORS):
        if df.empty:
            continue
        df = df.sort_values("time")
        x = [start] + list(df.time)
        y = [0] + list(df.usd.cumsum())
        ax.step(x, y, where="post", color=c, lw=2, label=f"{name}  ({df.usd.sum():+.0f}$)")
    ax.legend(frameon=False, labelcolor=FG, fontsize=8.5, loc="upper left")

    ax = fig.add_subplot(gs[1])
    ax.set_facecolor(PANEL)
    ax.axis("off")
    ax.set_title("Scorecard", color=FG, fontsize=11, loc="left", fontweight="bold")
    rows = []
    for name, df in out.items():
        s = summary(df)
        rows.append([name, s["trades"], f"{s['win']:.0%}", f"{s['usd']:+.2f}", f"{s['R']:+.2f}",
                     f"{s['pf']:.2f}" if s["pf"] != float("inf") else "∞", f"{s['dd']:.2f}"])
    tb = ax.table(cellText=rows, colLabels=["Strategy", "Trades", "Win rate", "P/L $ (0.01 lot)",
                                            "Total R", "Profit factor", "Max drawdown $"],
                  loc="upper center", cellLoc="center", colWidths=[0.3, 0.08, 0.09, 0.14, 0.1, 0.12, 0.14])
    tb.auto_set_font_size(False)
    tb.set_fontsize(9)
    tb.scale(1, 1.6)
    for (r, c), cell in tb.get_celld().items():
        cell.set_edgecolor(GRID)
        cell.set_facecolor("#1d212a" if r else "#262b36")
        txt = cell.get_text()
        txt.set_color("#f5b942" if r == 0 else FG)
        if r and c == 3:
            txt.set_color("#5fd38d" if not txt.get_text().startswith("-") else "#ff6b6b")
    fig.text(0.06, 0.03, "About 20 trading days in a falling, volatile month: far too few trades to prove an edge "
             "either way. Use as a first look, not a verdict.", color=MUTED, fontsize=8.5)
    fig.savefig(path, dpi=130, facecolor=BG)
    plt.close(fig)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("csv")
    ap.add_argument("--cost", type=float, default=0.30)
    ap.add_argument("--out", default="results_real")
    a = ap.parse_args()
    out, bars = collect(a.csv, a.cost)
    os.makedirs(a.out, exist_ok=True)
    rows = []
    for name, df in out.items():
        df.to_csv(os.path.join(a.out, name.split(" (")[0].replace(" ", "_").replace(":", "") +
                               ("_" + name.split("(")[1].rstrip(")").replace(" ", "_") if "(" in name else "") + ".csv"),
                  index=False)
        rows.append(dict(strategy=name, **summary(df)))
    print(pd.DataFrame(rows).round(3).to_string(index=False))
    dashboard(out, bars, os.path.join(a.out, "gold_strategies_real_backtest.png"))


if __name__ == "__main__":
    main()
