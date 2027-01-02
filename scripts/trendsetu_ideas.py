#!/usr/bin/env python3
"""Test simple NIFTY intraday ideas on several years of 5 minute index candles.

Rules and pass criteria are fixed before seeing results: an idea passes only if it makes money
after costs in BOTH the older period and the newer (unseen) period.
Needs UPSTOX_ANALYTICS_TOKEN. The token is never printed or saved.
"""
import datetime as dt, math, os, random, statistics, sys

IST = dt.timezone(dt.timedelta(hours=5, minutes=30))
START = dt.date(2022, 1, 3)
SPLIT = dt.date(2025, 1, 1)
# Assumed option buying cost (charges, spread, time decay) expressed in index points per trade.
COST = 6.0
# SENSEX trades at about 3.2 times the NIFTY level, so point distances are scaled by this.
SCALE = 1.0
# (target, stop) in NIFTY points; when set it replaces each idea's own exit.
FIXED = None
EXIT_MIN = 15 * 60 + 10


def ema(values, n):
    out, k = [values[0]], 2 / (n + 1)
    for v in values[1:]:
        out.append(out[-1] + k * (v - out[-1]))
    return out


def trade(bars, i, side, stop, target):
    """Enter at the close of bar i. side is +1 (call) or -1 (put). Returns index points."""
    entry = bars[i]["c"]
    if FIXED:
        target, stop = entry + side * FIXED[0] * SCALE, entry - side * FIXED[1] * SCALE
    for b in bars[i + 1:]:
        # If stop and target fall in one candle the stop is assumed first. Gaps fill at the open.
        if (b["l"] if side > 0 else -b["h"]) <= side * stop:
            return side * ((min if side > 0 else max)(b["o"], stop) - entry)
        if target is not None and (b["h"] if side > 0 else -b["l"]) >= side * target:
            return side * (target - entry)
        if b["m"] + 5 >= EXIT_MIN:
            return side * (b["c"] - entry)
    return side * (bars[-1]["c"] - entry)


def opening_range(bars, prev):
    first = [b for b in bars if b["m"] < 9 * 60 + 30]
    if len(first) != 3:
        return None
    high, low = max(b["h"] for b in first), min(b["l"] for b in first)
    for i, b in enumerate(bars):
        if 9 * 60 + 30 <= b["m"] < 11 * 60 + 30:
            side = 1 if b["c"] > high else -1 if b["c"] < low else 0
            if side:
                stop = low if side > 0 else high
                return trade(bars, i, side, stop, b["c"] + 1.5 * (b["c"] - stop))
    return None


def pullback(bars, prev):
    closes = [b["c"] for b in prev[-100:] + bars]
    fast, slow = ema(closes, 9)[-len(bars):], ema(closes, 21)[-len(bars):]
    for i, b in enumerate(bars):
        if not 9 * 60 + 45 <= b["m"] < 14 * 60 + 30:
            continue
        for side in (1, -1):
            trend = side * (fast[i] - slow[i]) > 0
            touched = (b["l"] <= slow[i]) if side > 0 else (b["h"] >= slow[i])
            resumed = side * (b["c"] - fast[i]) > 0 and side * (b["c"] - b["o"]) > 0
            stop = b["l"] if side > 0 else b["h"]
            if trend and touched and resumed and side * (b["c"] - stop) > 0:
                return trade(bars, i, side, stop, b["c"] + 2 * (b["c"] - stop))
    return None


def trend_day(bars, prev):
    for i, b in enumerate(bars):
        if b["m"] + 5 == 10 * 60 + 15:
            seen = bars[:i + 1]
            high, low, opened = max(x["h"] for x in seen), min(x["l"] for x in seen), seen[0]["o"]
            move = (b["c"] - opened) / opened
            if abs(move) < 0.004 or high == low:
                return None
            side = 1 if move > 0 else -1
            position = (b["c"] - low) / (high - low)
            if (position if side > 0 else 1 - position) < 0.75:
                return None
            return trade(bars, i, side, (high + low) / 2, None)
    return None


def rsi(values, n=14):
    up = down = 0.0
    out = [50.0]
    for i in range(1, len(values)):
        d = values[i] - values[i - 1]
        up += (max(d, 0) - up) / n
        down += (max(-d, 0) - down) / n
        out.append(100 - 100 / (1 + up / down) if down else 100.0)
    return out


def macd_combo(bars, prev):
    """EMA 9/21 trend, MACD histogram turning that way, RSI on the same side. Stop: last 3 candles."""
    closes = [b["c"] for b in prev + bars]
    fast, slow = ema(closes, 9), ema(closes, 21)
    line = [a - b for a, b in zip(ema(closes, 12), ema(closes, 26))]
    hist = [a - b for a, b in zip(line, ema(line, 9))]
    strength = rsi(closes)
    for i, b in enumerate(bars):
        if not 9 * 60 + 45 <= b["m"] < 14 * 60 + 30 or i < 2:
            continue
        j = len(prev) + i
        for side in (1, -1):
            crossed = side * hist[j] > 0 and side * hist[j - 1] <= 0
            trend = side * (fast[j] - slow[j]) > 0
            momentum = side * (strength[j] - 50) > 5
            recent = bars[i - 2:i + 1]
            stop = min(x["l"] for x in recent) if side > 0 else max(x["h"] for x in recent)
            if crossed and trend and momentum and side * (b["c"] - stop) > 0:
                return trade(bars, i, side, stop, b["c"] + 2 * (b["c"] - stop))
    return None


def coin_toss(bars, prev):
    """Baseline: random side and time. A real idea must clearly beat this."""
    rng = random.Random(bars[0]["day"].toordinal())
    choices = [i for i, b in enumerate(bars) if 9 * 60 + 30 <= b["m"] < 14 * 60]
    if not choices:
        return None
    i = rng.choice(choices)
    side = rng.choice((1, -1))
    c = bars[i]["c"]
    return trade(bars, i, side, c - side * 30 * SCALE, c + side * 60 * SCALE)


IDEAS = [("Opening range breakout", opening_range), ("Trend pullback (EMA 9/21)", pullback),
         ("Trend day", trend_day), ("MACD + EMA + RSI", macd_combo), ("Random (baseline)", coin_toss)]


def stats(points):
    if len(points) < 2:
        return "too few trades", False
    net = [p - COST for p in points]
    mean = statistics.fmean(net)
    sd = statistics.stdev(net)
    t = mean / (sd / math.sqrt(len(net))) if sd else 0.0
    win = 100 * sum(p > 0 for p in points) / len(points)
    text = f"{len(points)} trades, {win:.0f}% win, {statistics.fmean(points):+.1f} pts, after cost {mean:+.1f} (t={t:.1f})"
    return text, mean > 0


def report(days):
    """days: list of (date, bars) oldest first."""
    lines = [f"Days {len(days)}: {days[0][0]} to {days[-1][0]}. Cost assumed {COST:.0f} pts/trade."]
    for name, idea in IDEAS:
        old, new, prev = [], [], []
        for date, bars in days:
            result = idea(bars, prev) if prev else None
            if result is not None:
                (old if date < SPLIT else new).append(result)
            prev = bars
        (a, ok_a), (b, ok_b) = stats(old), stats(new)
        lines += [name, f"  2022-24: {a}", f"  2025-26: {b}", f"  => {'PASS' if ok_a and ok_b else 'FAIL'}"]
    return "\n".join(lines)


def small_target(days):
    """Same entries, fixed small target."""
    global FIXED
    parts = []
    for stop in (30, 50):
        FIXED = (50, stop)
        parts.append(f"== Target 50, stop {stop} (NIFTY points, scaled for SENSEX)\n{report(days)}")
    FIXED = None
    return "\n".join(parts)


def download(key=None):
    from trendsetu_fetch import SPOT, TOKEN, v3
    if not TOKEN:
        sys.exit("UPSTOX_ANALYTICS_TOKEN is not set")
    end = dt.datetime.now(IST).date() - dt.timedelta(days=1)
    by_day = {}
    for ts, o, h, l, c, _ in sorted(v3(key or SPOT, "minutes", 5, START, end).values()):
        t = dt.datetime.fromtimestamp(ts, IST)
        by_day.setdefault(t.date(), []).append(
            {"day": t.date(), "m": t.hour * 60 + t.minute, "o": o, "h": h, "l": l, "c": c})
    # Short special sessions (e.g. Muhurat) are left out.
    return [(d, b) for d, b in sorted(by_day.items()) if len(b) >= 60]


if __name__ == "__main__":
    nifty = small_target(download())
    SCALE, COST = 3.2, 6.0 * 3.2
    sensex = small_target(download("BSE_INDEX|SENSEX"))
    text = f"NIFTY\n{nifty}\n\nSENSEX\n{sensex}"
    print(text)
    escaped = text.replace("%", "%25").replace("\n", "%0A")
    print(f"::notice title=TrendSetu ideas::{escaped}")
