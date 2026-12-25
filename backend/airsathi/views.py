"""Build what the app shows for one station, in Live mode (from the database) or Demo mode (from demo.json.gz).

Both modes return the SAME shape, so the app does not care where the numbers come from:
{station, mode, now: {ts, aqi, category, dominant, tier, label, age_h}, forecast: [{h, target, aqi, lo, hi, category, confidence}],
 plan_input: {future, history}}
"""
import datetime as dt
import functools
import gzip
import json
from pathlib import Path

from . import db
from .aqi import category
from .stations import BY_ID

DATA = Path(__file__).resolve().parents[1] / "data"
IST = dt.timezone(dt.timedelta(hours=5, minutes=30))
HORIZONS = [1, 6, 12, 24]

TIER_LABELS = {
    "live": "Live station data",
    "recent": "Last station reading",
    "estimate": "Estimated (CAMS model), not official CPCB AQI",
    "none": "No data available",
    "demo": "Demo mode: replay of real past forecasts",
}


def confidence(lead_h):
    """By hours between the reading a forecast starts from and its target (an old reading lowers confidence)."""
    return "high" if lead_h <= 6 else ("moderate" if lead_h <= 24 else "low")


def now_ist():
    return dt.datetime.now(IST).replace(tzinfo=None)


# ---------------- Demo mode ----------------
@functools.lru_cache(maxsize=1)
def demo_pack():
    with gzip.open(DATA / "demo.json.gz", "rt", encoding="utf-8") as f:
        return json.load(f)


def _band(v, bands=("low", "mid", "high")):
    return bands[0] if v < 60 else (bands[1] if v < 100 else bands[2])


def demo_periods():
    p = demo_pack()["periods"]
    out = []
    for k, v in p.items():
        t0 = dt.datetime.fromisoformat(v["t0"])
        out.append({"id": k, "label": v["label"], "note": v["note"],
                    "start": (t0 + dt.timedelta(hours=v["start_index"])).isoformat(),
                    "end": (t0 + dt.timedelta(hours=v["n"] - 1)).isoformat(), "hours": v["n"] - v["start_index"]})
    return out


@functools.lru_cache(maxsize=4)
def _default_index(period):
    """First hour (from 3 days into the period) at which the most stations have a reading and a forecast."""
    per = demo_pack()["periods"][period]
    best, best_n = per["start_index"] + 72, -1
    for i in range(per["start_index"] + 72, per["n"]):
        n = sum(1 for s in per["stations"].values() if s["obs"][i] is not None and s["f"]["24"][i] is not None)
        if n > best_n:
            best, best_n = i, n
        if n == len(per["stations"]):
            break
    return best


def demo_index(period, at=None):
    """Hour index into a period for a simulated time (default: 3 days after the period starts)."""
    per = demo_pack()["periods"][period]
    t0 = dt.datetime.fromisoformat(per["t0"])
    if at is None:
        return _default_index(period)
    i = int((dt.datetime.fromisoformat(at) - t0).total_seconds() // 3600)
    return max(per["start_index"], min(per["n"] - 1, i))


def demo_station(st, period="spring", at=None):
    pack = demo_pack()
    per = pack["periods"][period]
    s = per["stations"][st]
    i = demo_index(period, at)
    t0 = dt.datetime.fromisoformat(per["t0"])
    ts = t0 + dt.timedelta(hours=i)
    # newest observed AQI at or before the simulated hour (a missing hour falls back to the last valid one, up to 24 h)
    j, aqi = i, None
    while j >= max(0, i - 24) and aqi is None:
        aqi = s["obs"][j]
        j -= 1
    age = i - (j + 1)
    fc = []
    for h in HORIZONS:
        v = s["f"][str(h)][i]
        if v is None:
            continue
        lo_e, hi_e, _ = pack["ranges"][str(h)][_band(v)]
        fc.append({"h": h, "target": (ts + dt.timedelta(hours=h)).isoformat(), "aqi": round(v),
                   "lo": max(0, round(v + lo_e)), "hi": min(500, round(v + hi_e)), "category": category(v),
                   "confidence": confidence(h), "method": "CSH-AQI"})
    hist = [(t0 + dt.timedelta(hours=k), s["pm25"][k], s["pm10"][k]) for k in range(max(0, i - 28 * 24), i + 1)]
    return {
        "station": BY_ID[st], "mode": "demo", "period": period, "period_label": per["label"],
        "now": {"ts": ts.isoformat(), "aqi": aqi, "category": category(aqi), "dominant": s["dom"][j + 1] if aqi is not None else None,
                "tier": "demo", "label": TIER_LABELS["demo"], "age_h": age},
        "forecast": fc, "plan_input": {"future": None, "history": hist, "now": ts},
    }


# ---------------- Live mode ----------------
STALE_H = 2        # the hourly job should run every hour; GitHub often starts it hours late


def cams_lookup(stations, since):
    """Corrected CAMS AQI per (station, hour) from `since` on: {(station, ts): aqi}."""
    marks = ",".join("?" for _ in stations)
    rows = db.query(f"SELECT station, ts, aqi FROM hourly WHERE source = 'cams_corr' AND ts >= ? AND station IN ({marks})",
                    (since, *stations))
    return {(r["station"], r["ts"]): r["aqi"] for r in rows if r["aqi"] is not None}


def catch_up(st, now_view, now, cams, updated_at):
    """If the hourly job last ran STALE_H+ hours ago (GitHub started it late), compute this hour's AQI the way the job would:
    estimate tier: the corrected CAMS AQI for this hour; live/recent tier: last station AQI + CAMS change since then.
    `updated_at` is when the job last wrote this station (UTC). Returns a new 'now', or the old one when nothing better exists."""
    ts, aqi, tier = now_view.get("ts"), now_view.get("aqi"), now_view.get("tier")
    if not ts or aqi is None or not updated_at or tier not in ("estimate", "live", "recent"):
        return now_view
    ran = dt.datetime.fromisoformat(updated_at)
    if ran.tzinfo is None:
        ran = ran.replace(tzinfo=dt.timezone.utc)
    late_h = (dt.datetime.now(dt.timezone.utc) - ran).total_seconds() / 3600
    if late_h < STALE_H:
        return now_view
    hour_now = now.replace(minute=0, second=0, microsecond=0)
    c_now = cams.get((st, hour_now.isoformat()))
    if c_now is None:
        return now_view
    if tier == "estimate":
        v = c_now
    else:
        c0 = cams.get((st, ts))
        if c0 is None:
            return now_view
        v = max(0, min(500, aqi + (c_now - c0)))
    v = round(v)
    return {**now_view, "ts": hour_now.isoformat(), "aqi": v, "category": category(v), "dominant": None,
            "label": f"Forecast for this hour (CAMS model). Last data update {round(late_h)} h ago", "forecast_now": True,
            "based_on_ts": ts}


def station_extras(st, now_view, hour_now):
    """Two facts the app shows next to the AQI:
    pm25_hour: PM2.5 (ug/m3) for one hour, from the station for live/recent readings, else the CAMS estimate for this hour.
      The AQI is a 24 h (8 h for ozone/CO) average, so this shows what the air is like right now.
    station_last_ts: the newest hour with a valid station AQI (any age), so the app can say "no station readings since ..."."""
    last = db.one("SELECT MAX(ts) AS ts FROM hourly WHERE station = ? AND source = 'station' AND aqi IS NOT NULL", (st,))
    out = {"station_last_ts": last["ts"] if last else None, "pm25_hour": None}
    if now_view.get("tier") in ("live", "recent") and not now_view.get("forecast_now"):
        r = db.one("SELECT ts, pm25 FROM hourly WHERE station = ? AND source = 'station' AND ts = ?", (st, now_view["ts"]))
        if r and r["pm25"] is not None:
            out["pm25_hour"] = {"value": round(r["pm25"]), "ts": r["ts"], "source": "station"}
            return out
    r = db.one("SELECT ts, pm25 FROM hourly WHERE station = ? AND source = 'cams_corr' AND ts = ?", (st, hour_now.isoformat()))
    if r and r["pm25"] is not None:
        out["pm25_hour"] = {"value": round(r["pm25"]), "ts": r["ts"], "source": "cams"}
    return out


def live_station(st):
    row = db.one("SELECT * FROM station_now WHERE station = ?", (st,))
    now = now_ist()
    if not row:
        return {"station": BY_ID[st], "mode": "live",
                "now": {"ts": None, "aqi": None, "category": None, "dominant": None, "tier": "none",
                        "label": TIER_LABELS["none"], "age_h": None},
                "forecast": [], "plan_input": {"future": None, "history": [], "now": now}}
    fc = []
    hour_now = now.replace(minute=0, second=0, microsecond=0)
    for f in db.query("SELECT * FROM forecasts WHERE station = ? ORDER BY horizon", (st,)):
        target = dt.datetime.fromisoformat(f["target"])
        if target <= now:                                     # safety net: never show an hour that has passed
            continue
        h = max(1, round((target - hour_now).total_seconds() / 3600))           # hours from now, for "in 6 h"
        lead = (target - dt.datetime.fromisoformat(f["origin"])).total_seconds() / 3600   # hours from the reading used
        fc.append({"h": h, "target": f["target"], "aqi": f["aqi"], "lo": f["lo"], "hi": f["hi"],
                   "category": category(f["aqi"]), "confidence": confidence(lead) if f["method"] != "cams" else "low",
                   "method": f["method"], "lead_h": round(lead)})
    since = (now - dt.timedelta(days=28)).isoformat()
    hist = [(dt.datetime.fromisoformat(r["ts"]), r["pm25"], r["pm10"])
            for r in db.query("SELECT ts, pm25, pm10 FROM hourly WHERE station = ? AND source = 'station' AND ts >= ? ORDER BY ts",
                              (st, since))]
    future = [(dt.datetime.fromisoformat(r["ts"]), r["pm25"], r["pm10"])
              for r in db.query("SELECT ts, pm25, pm10 FROM hourly WHERE station = ? AND source = 'cams_corr' AND ts > ? ORDER BY ts",
                                (st, now.isoformat()))]
    age = None
    if row["ts"]:
        age = round((now - dt.datetime.fromisoformat(row["ts"])).total_seconds() / 3600, 1)
    now_view = {"ts": row["ts"], "aqi": row["aqi"], "category": category(row["aqi"]), "dominant": row["dominant"],
                "tier": row["tier"], "label": row["label"], "age_h": age, "updated_at": row["updated_at"]}
    if row["ts"]:
        now_view = catch_up(st, now_view, now, cams_lookup([st], row["ts"]), row["updated_at"])
    now_view.update(station_extras(st, now_view, hour_now))
    return {
        "station": BY_ID[st], "mode": "live", "now": now_view,
        "forecast": fc, "plan_input": {"future": future or None, "history": hist, "now": now},
    }


def public(view):
    """Drop internal fields before sending to the app."""
    v = dict(view)
    v.pop("plan_input", None)
    return v
