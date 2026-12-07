#!/usr/bin/env python3
"""
Gold extreme-value (EVT) move model.

Answers: "What is the chance gold moves at least $X up (or down) at any point in the next
15 / 60 minutes, given current market conditions?" — and checks whether those answers were
right on data the model never saw.

Method
  Moves      For each 5-min candle close C: biggest up move   = ln(max high / C)
                                            biggest down move = ln(C / min low)
             over the next H candles (15 min = 3, 60 min = 12). Up and down are modelled
             separately (rallies and plunges have different tails).
  Regime     Volatility of the last hour (std of the last 12 five-minute log returns),
             split into calm / normal / volatile terciles on the training data.
  EVT        Peaks over threshold: in each regime and direction, moves above the 85th
             percentile u are fitted with a Generalized Pareto Distribution (GPD), with the
             shape xi floored at 0 (price tails are never lighter than exponential):
                 P(move > x) = P(move > u) * GPD_sf(x - u; xi, sigma)        for x > u
             below u the empirical frequency is used.
  Baseline   Normal / Brownian model with the regime's 5-min volatility:
                 P(max excursion > x) = 2 * (1 - Phi(x / (sigma_5m * sqrt(H))))
  Test       Fit on the first --train share of the data, score on the rest:
             Brier score (lower = better) and calibration (predicted vs observed hit rate).

Usage
  python3 gold_evt.py ../data/xauusdt_5m_binance.csv --out ../results_evt
"""
import argparse
import os

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt  # noqa: E402
import numpy as np  # noqa: E402
import pandas as pd  # noqa: E402
from scipy import stats  # noqa: E402

HORIZONS = {"15 min": 3, "60 min": 12}
DOLLARS = [5, 10, 15, 20, 30, 40, 60]
REGIMES = ["calm", "normal", "volatile"]
TAIL_Q = 0.85


def load(path):
    df = pd.read_csv(path)
    tcol = "t" if "t" in df.columns else df.columns[0]
    df.index = pd.to_datetime(df[tcol], utc=True)
    df = df[["open", "high", "low", "close"]].astype(float).sort_index()
    return df[~df.index.duplicated()]


def features(df):
    out = pd.DataFrame(index=df.index)
    lr = np.log(df["close"]).diff()
    out["close"] = df["close"]
    out["ret5"] = lr
    out["vol1h"] = lr.rolling(12).std()
    for name, h in HORIZONS.items():
        fut_hi = df["high"][::-1].rolling(h).max()[::-1].shift(-1)   # max high of next h candles
        fut_lo = df["low"][::-1].rolling(h).min()[::-1].shift(-1)
        out[f"up_{h}"] = np.log(fut_hi / df["close"])
        out[f"dn_{h}"] = np.log(df["close"] / fut_lo)
    return out


class TailModel:
    """GPD tail per (regime, direction, horizon) + normal baseline."""

    def fit(self, tr):
        self.cuts = tr["vol1h"].quantile([1 / 3, 2 / 3]).values
        tr = tr.assign(regime=self.regime(tr["vol1h"]))
        self.params, self.sigma5 = {}, {}
        for g in REGIMES:
            sub = tr[tr.regime == g]
            self.sigma5[g] = sub["ret5"].std()
            for h in HORIZONS.values():
                for d in ("up", "dn"):
                    v = sub[f"{d}_{h}"].dropna().values
                    v = v[v > 0]
                    u = np.quantile(v, TAIL_Q)
                    exc = v[v > u] - u
                    xi, _, sc = stats.genpareto.fit(exc, floc=0)
                    if xi < 0:            # small-sample artefact: never lighter than exponential
                        xi, sc = 0.0, exc.mean()
                    self.params[(g, d, h)] = dict(u=u, pu=(v > u).mean(), xi=xi, scale=sc,
                                                  n=len(v), n_exc=len(exc), sample=np.sort(v))
        return self

    def regime(self, vol):
        r = np.where(vol <= self.cuts[0], "calm", np.where(vol <= self.cuts[1], "normal", "volatile"))
        return pd.Series(r, index=vol.index)

    def p_evt(self, g, d, h, x):
        p = self.params[(g, d, h)]
        x = np.asarray(x, dtype=float)
        emp = 1 - np.searchsorted(p["sample"], x, side="right") / len(p["sample"])
        tail = p["pu"] * stats.genpareto.sf(np.maximum(x - p["u"], 0), p["xi"], 0, p["scale"])
        return np.where(x > p["u"], tail, emp)

    def p_normal(self, g, h, x):
        s = self.sigma5[g] * np.sqrt(h)
        return np.minimum(1.0, 2 * stats.norm.sf(np.asarray(x) / s))


def evaluate(model, te):
    te = te.assign(regime=model.regime(te["vol1h"])).dropna()
    rows, calib = [], []
    for name, h in HORIZONS.items():
        for d in ("up", "dn"):
            for usd in DOLLARS:
                x = np.log1p(usd / te["close"].values)
                hit = (te[f"{d}_{h}"].values >= x).astype(float)
                pe = np.empty(len(te)); pn = np.empty(len(te))
                for g in REGIMES:
                    m = (te["regime"] == g).values
                    pe[m] = model.p_evt(g, d, h, x[m])
                    pn[m] = model.p_normal(g, h, x[m])
                clim = np.full(len(te), hit.mean())
                rows.append(dict(horizon=name, direction="up" if d == "up" else "down", usd=usd,
                                 observed=hit.mean(), evt=pe.mean(), normal=pn.mean(),
                                 brier_evt=np.mean((pe - hit) ** 2), brier_normal=np.mean((pn - hit) ** 2),
                                 brier_base=np.mean((clim - hit) ** 2)))
                calib.append(pd.DataFrame(dict(evt=pe, normal=pn, hit=hit)))
    return pd.DataFrame(rows), pd.concat(calib, ignore_index=True)


def calibration_table(c, col, bins=(0, .01, .03, .06, .1, .2, .35, .5, 1)):
    cut = pd.cut(c[col], bins, include_lowest=True)
    t = c.groupby(cut, observed=True).agg(pred=(col, "mean"), obs=("hit", "mean"), n=("hit", "size"))
    return t[t.n >= 30]


def now_table(model, last):
    g = model.regime(pd.Series([last["vol1h"]]))[0]
    rows = []
    for name, h in HORIZONS.items():
        for usd in (10, 20, 30, 50):
            x = np.log1p(usd / last["close"])
            rows.append([name, f"${usd}", model.p_evt(g, "up", h, x).item(),
                         model.p_evt(g, "dn", h, x).item(), model.p_normal(g, h, x).item()])
    return g, pd.DataFrame(rows, columns=["horizon", "move", "up", "down", "normal"])


# ------------------------------------------------------------------ dashboard

BG, PANEL, FG, MUTED, GRID = "#0f1115", "#171a21", "#e6e8ee", "#8b93a7", "#262b36"
C_EVT, C_NORM, C_OBS = "#f5b942", "#5b8def", "#e6e8ee"
REG_COL = {"calm": "#1f3d2b", "normal": "#2a2f3a", "volatile": "#4a2026"}


def style(ax, title):
    ax.set_facecolor(PANEL)
    for s in ax.spines.values():
        s.set_color(GRID)
    ax.tick_params(colors=MUTED, labelsize=8)
    ax.grid(color=GRID, lw=0.6)
    ax.set_title(title, color=FG, fontsize=11, loc="left", pad=8, fontweight="bold")


def dashboard(feat, model, split_t, res, calib, now_reg, now_tab, path):
    fig = plt.figure(figsize=(14, 10), facecolor=BG)
    gs = fig.add_gridspec(3, 2, height_ratios=[1.05, 1, 0.9], hspace=0.45, wspace=0.18)
    fig.suptitle("Gold (XAUUSD perp) · Extreme-value move model", color=FG, fontsize=16,
                 fontweight="bold", x=0.06, ha="left", y=0.975)
    fig.text(0.06, 0.94, f"Binance gold perpetual, 5-min candles, {feat.index[0]:%d %b} – {feat.index[-1]:%d %b %Y}. "
             f"Fitted on {feat.index[0]:%d %b}–{split_t:%d %b}, tested on {split_t:%d %b}–{feat.index[-1]:%d %b} (unseen).",
             color=MUTED, fontsize=9)

    # 1. price with regimes
    ax = fig.add_subplot(gs[0, :])
    style(ax, "Price and volatility regime")
    reg = model.regime(feat["vol1h"].ffill().bfill())
    blocks = (reg != reg.shift()).cumsum()
    for _, b in reg.groupby(blocks):
        ax.axvspan(b.index[0], b.index[-1], color=REG_COL[b.iloc[0]], lw=0)
    ax.plot(feat.index, feat["close"], color=FG, lw=0.9)
    ax.axvline(split_t, color=C_EVT, ls="--", lw=1)
    ax.text(split_t, ax.get_ylim()[1], "  test period →", color=C_EVT, fontsize=8, va="top")
    for i, g in enumerate(REGIMES):
        ax.scatter([], [], color=REG_COL[g], marker="s", s=60, label=g)
    ax.legend(loc="lower left", frameon=False, labelcolor=MUTED, fontsize=8, ncol=3)
    ax.set_ylabel("$", color=MUTED)

    # 2. tail curves, 60 min down moves
    ax = fig.add_subplot(gs[1, 0])
    style(ax, "Chance of a ≥$X drop within 60 min")
    te = feat[feat.index >= split_t].dropna().assign(regime=lambda d: model.regime(d["vol1h"]))
    xs = np.arange(2, 81, 1.0)
    price = feat["close"].iloc[-1]
    for g, col in zip(REGIMES, ["#5fd38d", "#c9ced9", "#ff6b6b"]):
        lx = np.log1p(xs / price)
        ax.plot(xs, model.p_evt(g, "dn", 12, lx), color=col, lw=2, label=f"{g} · EVT")
        ax.plot(xs, model.p_normal(g, 12, lx), color=col, lw=1, ls="--", alpha=0.7)
        sub = te[te.regime == g]
        if len(sub) > 50:
            obs = [(sub["dn_12"] >= np.log1p(x / sub["close"])).mean() for x in xs[::6]]
            ax.scatter(xs[::6], obs, color=col, s=14, zorder=3)
    ax.set_yscale("log"); ax.set_ylim(1e-4, 1)
    ax.set_xlabel("drop size ($)", color=MUTED, fontsize=8)
    ax.text(0.98, 0.97, "solid = EVT   dashed = normal   dots = actual (test)", transform=ax.transAxes,
            ha="right", va="top", color=MUTED, fontsize=7.5)
    ax.legend(loc="lower left", frameon=False, labelcolor=MUTED, fontsize=8)

    # 3. calibration
    ax = fig.add_subplot(gs[1, 1])
    style(ax, "Calibration on unseen data (perfect = diagonal)")
    ax.plot([0, 0.6], [0, 0.6], color=MUTED, lw=0.8, ls=":")
    for col, c, lab in [("evt", C_EVT, "EVT"), ("normal", C_NORM, "Normal")]:
        t = calibration_table(calib, col)
        ax.plot(t.pred, t.obs, "o-", color=c, lw=2, ms=5, label=lab)
    ax.set_xlabel("predicted probability", color=MUTED, fontsize=8)
    ax.set_ylabel("actual hit rate", color=MUTED, fontsize=8)
    ax.legend(frameon=False, labelcolor=MUTED, fontsize=9, loc="upper left")

    # 4. right now table
    ax = fig.add_subplot(gs[2, 0])
    ax.set_facecolor(PANEL); ax.axis("off")
    ax.set_title(f"Right now · regime: {now_reg.upper()} · price ${price:,.2f}", color=FG, fontsize=11,
                 loc="left", fontweight="bold", pad=8)
    cells = [[r.horizon, r.move, f"{r.up:.1%}", f"{r.down:.1%}", f"{r.normal:.1%}"] for r in now_tab.itertuples()]
    tb = ax.table(cellText=cells, colLabels=["Within", "Move", "Up (EVT)", "Down (EVT)", "Normal says"],
                  loc="center", cellLoc="center")
    tb.auto_set_font_size(False); tb.set_fontsize(9); tb.scale(1, 1.35)
    for (r, c), cell in tb.get_celld().items():
        cell.set_edgecolor(GRID)
        cell.set_facecolor("#1d212a" if r else "#262b36")
        cell.get_text().set_color(FG if r else C_EVT)

    # 5. scorecard
    ax = fig.add_subplot(gs[2, 1])
    ax.set_facecolor(PANEL); ax.axis("off")
    ax.set_title("Test scorecard (moves ≥ $20)", color=FG, fontsize=11, loc="left", fontweight="bold", pad=8)
    r20 = res[res.usd == 20]
    cells = [[f"{r.horizon} {r.direction}", f"{r.observed:.1%}", f"{r.evt:.1%}", f"{r.normal:.1%}",
              "tie" if abs(r.brier_evt - r.brier_normal) < 0.01 * r.brier_normal
              else ("EVT" if r.brier_evt < r.brier_normal else "Normal")] for r in r20.itertuples()]
    tb = ax.table(cellText=cells, colLabels=["Move", "Actual", "EVT avg", "Normal avg", "More accurate"],
                  loc="center", cellLoc="center")
    tb.auto_set_font_size(False); tb.set_fontsize(9); tb.scale(1, 1.35)
    for (r, c), cell in tb.get_celld().items():
        cell.set_edgecolor(GRID)
        cell.set_facecolor("#1d212a" if r else "#262b36")
        cell.get_text().set_color(FG if r else C_EVT)

    fig.text(0.06, 0.015, "Probabilities describe price noise, not direction. Not a trading signal on its own; "
             "30 days of data, crypto-venue gold perpetual (trades weekends).", color=MUTED, fontsize=8)
    fig.savefig(path, dpi=130, facecolor=BG)
    plt.close(fig)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("csv")
    ap.add_argument("--train", type=float, default=0.7, help="share of data used for fitting")
    ap.add_argument("--out", default="results_evt")
    a = ap.parse_args()

    feat = features(load(a.csv))
    split_t = feat.index[int(len(feat) * a.train)]
    tr = feat[feat.index < split_t].dropna()
    te = feat[feat.index >= split_t]
    model = TailModel().fit(tr)
    res, calib = evaluate(model, te)
    full = TailModel().fit(feat.dropna())                    # refit on everything for "right now"
    now_reg, now_tab = now_table(full, feat.iloc[-1])

    os.makedirs(a.out, exist_ok=True)
    lines = [f"Data: {len(feat):,} candles {feat.index[0]} -> {feat.index[-1]}; train until {split_t}",
             f"Volatility regime cut-offs (1h std of 5-min log returns): {model.cuts.round(6).tolist()}", "",
             "GPD tail fits (training data):"]
    for (g, d, h), p in model.params.items():
        lines.append(f"  {g:8s} {d} {h*5:>2}m  u={p['u']*1e4:6.1f}bp  P(>u)={p['pu']:.2f}  xi={p['xi']:+.3f}  "
                     f"scale={p['scale']*1e4:5.1f}bp  exceedances={p['n_exc']}")
    pd.set_option("display.width", 140)
    lines += ["", "Test results (average probability vs actual frequency; Brier: lower is better):",
              res.round(4).to_string(index=False), "",
              "Brier (lower = better): EVT better in "
              f"{int((res.brier_evt < res.brier_normal * 0.99).sum())}, normal better in "
              f"{int((res.brier_normal < res.brier_evt * 0.99).sum())}, tie (<1%) in the rest of {len(res)}", "",
              f"Right now: regime {now_reg}, price {feat['close'].iloc[-1]:.2f}", now_tab.round(4).to_string(index=False)]
    txt = "\n".join(lines)
    open(os.path.join(a.out, "summary.txt"), "w").write(txt + "\n")
    res.to_csv(os.path.join(a.out, "test_results.csv"), index=False)
    dashboard(feat, model, split_t, res, calib, now_reg, now_tab, os.path.join(a.out, "gold_evt_dashboard.png"))
    print(txt)


if __name__ == "__main__":
    main()
