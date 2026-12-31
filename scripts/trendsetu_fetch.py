#!/usr/bin/env python3
"""Download NIFTY candles from Upstox into CSV files for the TrendSetu backtest.

Needs UPSTOX_ANALYTICS_TOKEN in the environment. The token is never printed or saved.
"""
import csv, datetime as dt, gzip, json, os, sys, time, urllib.error, urllib.parse, urllib.request

API = "https://api.upstox.com"
MASTER = "https://assets.upstox.com/market-quote/instruments/exchange/NSE.json.gz"
SPOT = "NSE_INDEX|Nifty 50"
OUT = sys.argv[1] if len(sys.argv) > 1 else "backtest-data"
TOKEN = os.environ.get("UPSTOX_ANALYTICS_TOKEN", "").strip()
MONTHS_BACK_DAYS = 180


def get(path):
    req = urllib.request.Request(API + path, headers={
        "Authorization": "Bearer " + TOKEN, "Accept": "application/json", "User-Agent": "trendsetu-backtest"})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                time.sleep(0.15)
                return json.load(r)["data"]
        except urllib.error.HTTPError as e:
            if e.code != 429 or attempt == 3:
                raise
            time.sleep(10 * (attempt + 1))


def q(key):
    return urllib.parse.quote(key, safe="")


def rows(candles):
    for c in candles:
        yield (int(dt.datetime.fromisoformat(c[0]).timestamp()), c[1], c[2], c[3], c[4], int(c[5]))


def v3(key, unit, n, start, end):
    """V3 history in 28 day chunks (the API allows one month for short intervals)."""
    out = {}
    while start <= end:
        stop = min(start + dt.timedelta(days=27), end)
        data = get(f"/v3/historical-candle/{q(key)}/{unit}/{n}/{stop}/{start}")
        for r in rows(data["candles"]):
            out[r[0]] = r
        start = stop + dt.timedelta(days=1)
    return out


def write(name, data):
    with open(os.path.join(OUT, name), "w", newline="") as f:
        csv.writer(f).writerows(data[k] for k in sorted(data))
    print(f"{name}: {len(data)} candles")


def options(master, spot3, start, end):
    """3 min candles of every NIFTY strike the index touched in each weekly expiry."""
    ist = dt.timezone(dt.timedelta(hours=5, minutes=30))
    days = {}
    for r in spot3.values():
        day = dt.datetime.fromtimestamp(r[0], ist).date()
        low, high = days.get(day, (r[3], r[2]))
        days[day] = (min(low, r[3]), max(high, r[2]))
    live = {}
    for i in master:
        if i.get("segment") == "NSE_FO" and i.get("instrument_type") in ("CE", "PE") and i.get("underlying_symbol") == "NIFTY":
            day = dt.datetime.fromtimestamp(i["expiry"] / 1000, ist).date()
            live.setdefault(day, []).append(i)
    try:
        old = {dt.date.fromisoformat(e) for e in get(f"/v2/expired-instruments/expiries?instrument_key={q(SPOT)}")}
    except urllib.error.HTTPError as e:
        print(f"Option history not available (HTTP {e.code}); premium backtest skipped")
        return
    previous, count = start - dt.timedelta(days=1), 0
    with open(os.path.join(OUT, "opt.csv"), "w", newline="") as f:
        out = csv.writer(f)
        for expiry in sorted(old | set(live)):
            if expiry < start:
                continue
            week = [d for d in days if previous < d <= min(expiry, end)]
            previous = expiry
            if not week:
                continue
            low = int(min(days[d][0] for d in week) // 50 * 50)
            high = int(max(days[d][1] for d in week) // 50 * 50) + 50
            expired = expiry in old
            contracts = live.get(expiry, [])
            if expired:
                contracts = get(f"/v2/expired-instruments/option/contract?instrument_key={q(SPOT)}&expiry_date={expiry}")
            for c in contracts:
                strike = int(c["strike_price"])
                if not low <= strike <= high:
                    continue
                key = q(c["instrument_key"])
                if expired:
                    path = f"/v2/expired-instruments/historical-candle/{key}/3minute/{max(week)}/{min(week)}"
                else:
                    path = f"/v3/historical-candle/{key}/minutes/3/{max(week)}/{min(week)}"
                for r in rows(get(path)["candles"]):
                    out.writerow([expiry.toordinal() - 719163, strike, c["instrument_type"], *r[:5]])
                    count += 1
            if expiry > end:
                break
    print(f"opt.csv: {count} candles")


def main():
    if not TOKEN:
        sys.exit("UPSTOX_ANALYTICS_TOKEN is not set")
    os.makedirs(OUT, exist_ok=True)
    today = dt.datetime.now(dt.timezone(dt.timedelta(hours=5, minutes=30))).date()
    end = today - dt.timedelta(days=1)
    start = end - dt.timedelta(days=MONTHS_BACK_DAYS)

    with urllib.request.urlopen(MASTER, timeout=120) as r:
        master = json.loads(gzip.decompress(r.read()))
    futures = sorted(
        (i for i in master if i.get("segment") == "NSE_FO" and i.get("instrument_type") == "FUT"
         and i.get("underlying_symbol") == "NIFTY"), key=lambda i: i["expiry"])
    current = futures[0]["instrument_key"]

    fut, first = {}, start
    try:
        expiries = sorted(get(f"/v2/expired-instruments/expiries?instrument_key={q(SPOT)}"))
        for e in expiries:
            day = dt.date.fromisoformat(e)
            if day < start or day > end:
                continue
            found = get(f"/v2/expired-instruments/future/contract?instrument_key={q(SPOT)}&expiry_date={e}")
            if not found:
                continue  # weekly option expiry, no future
            data = get(f"/v2/expired-instruments/historical-candle/{q(found[0]['instrument_key'])}/5minute/{day}/{first}")
            for r in rows(data["candles"]):
                fut[r[0]] = r
            first = day + dt.timedelta(days=1)
        print("Expired futures downloaded (Upstox Plus)")
    except urllib.error.HTTPError as e:
        print(f"Expired futures not available (HTTP {e.code}). Using the current contract only, "
              "so the test period is short and early volume is thin.")
        fut, first = {}, start
    fut.update(v3(current, "minutes", 5, first, end))
    if not fut:
        sys.exit("No futures candles received")

    fut_start = dt.datetime.fromtimestamp(min(fut), dt.timezone.utc).date()
    spot_start = fut_start - dt.timedelta(days=12)  # indicator warm-up
    write("fut5.csv", fut)
    spot = {n: v3(SPOT, "minutes", n, spot_start, end) for n in (3, 5, 15)}
    for n in (3, 5, 15):
        write(f"spot{n}.csv", spot[n])
    write("day.csv", v3(SPOT, "days", 1, spot_start - dt.timedelta(days=10), end))
    options(master, spot[3], fut_start, end)


if __name__ == "__main__":
    main()
