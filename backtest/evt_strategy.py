#!/usr/bin/env python3
"""
Trading the gold EVT model: react to moves the model rates as extreme.

Signal   At each 5-min close (spot market hours only), take the last 15 minutes' move
         from S (close 15 min ago) to E (highest high / lowest low since). The EVT model —
         refitted every day on PAST data only (walk-forward) — gives the chance of a move
         that big in the regime that existed before it started. Below --p (1%) = extreme.
Rules    fade    enter against the move at the next 1-min open; stop beyond E (+$0.10);
                 target = 50% retracement of S->E. Skipped if price already passed the target.
         follow  enter with the move; stop = half the move's size; target = the move's size (2R).
Exit     stop / target, or after --hold minutes. One trade at a time. Cost --cost $/oz.
         Stops are checked before targets inside a candle (conservative).
P/L      reported in R and in $ per 1 oz (= per 0.01 lot on most MT5 gold contracts).

Usage
  python3 evt_strategy.py ../data/xauusdt_1m_binance.csv --rule fade
"""
import argparse
import os
import sys

import numpy as np
import pandas as pd

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gold_evt import TailModel, features  # noqa: E402
from orb_backtest import ET, stats  # noqa: E402


def market_open(t):
    d, h = t.dayofweek, t.hour
    return not (d == 5 or (d == 6 and h < 18) or (d == 4 and h >= 17))


def load_1m(path):
    df = pd.read_csv(path)
    df.index = pd.DatetimeIndex(pd.to_datetime(df["t"], utc=True)).tz_convert(ET)
    return df[["open", "high", "low", "close"]].astype(float).sort_index()


def simulate(m1, side, entry_t, stop, target, hold, cost):
    bars = m1[(m1.index >= entry_t) & (m1.index < entry_t + pd.Timedelta(minutes=hold))]
    if bars.empty:
        return None
    entry = bars["open"].iloc[0]
    sgn = 1 if side == "long" else -1
    risk = (entry - stop) * sgn
    reward = (target - entry) * sgn
    if risk <= 0.5 or reward <= 0:
        return None                      # stop too tight or target already passed
    for t, b in bars.iterrows():
        if (b["low"] <= stop) if side == "long" else (b["high"] >= stop):
            px, why = stop, "stop"
            break
        if (b["high"] >= target) if side == "long" else (b["low"] <= target):
            px, why = target, "target"
            break
    else:
        t, px, why = bars.index[-1], bars["close"].iloc[-1], "time"
    pnl = (px - entry) * sgn - cost
    return dict(entry_time=entry_t, side=side, entry=round(entry, 2), stop=round(stop, 2),
                target=round(target, 2), risk=round(risk, 2), exit=why, exit_time=t,
                usd=round(pnl, 2), R=round(pnl / risk, 3))


def run(m1, rule="fade", p_max=0.01, hold=60, cost=0.30, warmup_days=7):
    m5 = m1.resample("5min").agg({"open": "first", "high": "max", "low": "min", "close": "last"}).dropna()
    feat = features(m5)
    feat["S"] = feat["close"].shift(3)
    feat["hh"] = m5["high"].rolling(3).max()
    feat["ll"] = m5["low"].rolling(3).min()
    feat["vol_before"] = feat["vol1h"].shift(3)
    days = sorted(set(feat.index.date))
    trades, busy_until, signals = [], feat.index[0], 0
    for day in days[warmup_days:]:
        d0 = pd.Timestamp(day).tz_localize(ET)
        # fit on the past only: targets look 60 min ahead, so drop the last hour before today
        past = feat[(feat.index < d0 - pd.Timedelta(minutes=60))]
        past = past[[market_open(t) for t in past.index]].dropna()
        if len(past) < 2000:
            continue
        model = TailModel().fit(past)
        today = feat[(feat.index >= d0) & (feat.index < d0 + pd.Timedelta(days=1))]
        for t, r in today.iterrows():
            if t < busy_until or not market_open(t) or np.isnan(r["vol_before"]) or np.isnan(r["S"]):
                continue
            up = r["hh"] - r["S"]
            dn = r["S"] - r["ll"]
            if max(up, dn) <= 0:
                continue
            d = "up" if up >= dn else "dn"
            size = up if d == "up" else dn
            x = np.log1p(size / r["S"])
            g = model.regime(pd.Series([r["vol_before"]])).iloc[0]
            p = model.p_evt(g, d, 3, x).item()
            if p >= p_max:
                continue
            signals += 1
            E = r["hh"] if d == "up" else r["ll"]
            entry_t = t + pd.Timedelta(minutes=5)          # 5-min candle labelled by its open
            if rule == "fade":
                side = "short" if d == "up" else "long"
                stop = E + 0.10 if side == "short" else E - 0.10
                target = E - 0.5 * size if side == "short" else E + 0.5 * size
            else:
                side = "long" if d == "up" else "short"
                ref = r["close"]
                stop = ref - 0.5 * size if side == "long" else ref + 0.5 * size
                target = ref + size if side == "long" else ref - size
            tr = simulate(m1, side, entry_t, stop, target, hold, cost)
            if tr is None:
                continue
            tr.update(move_usd=round(size, 2), prob=round(p, 4), regime=g)
            trades.append(tr)
            busy_until = tr["exit_time"]
    return pd.DataFrame(trades), signals


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("csv")
    ap.add_argument("--rule", choices=["fade", "follow"], default="fade")
    ap.add_argument("--p", type=float, default=0.01, help="extreme = model probability below this")
    ap.add_argument("--hold", type=int, default=60, help="max minutes in a trade")
    ap.add_argument("--cost", type=float, default=0.30)
    ap.add_argument("--out", default="results_evt_strategy")
    a = ap.parse_args()
    tr, n = run(load_1m(a.csv), a.rule, a.p, a.hold, a.cost)
    os.makedirs(a.out, exist_ok=True)
    tr.to_csv(os.path.join(a.out, f"trades_{a.rule}.csv"), index=False)
    print(f"Extreme-move signals: {n}, trades taken: {len(tr)}")
    if len(tr):
        print(pd.Series(stats(tr["R"])).to_string())
        print(f"P/L per 1 oz (0.01 lot): ${tr['usd'].sum():.2f}")
        print(tr["exit"].value_counts().to_string())


if __name__ == "__main__":
    main()
