"""Tests for the values the app's Home screen shows next to the AQI (batch 2):
PM2.5 for one hour, and the time of the last real station reading.
Run from the backend/ folder:   python -m tests.test_home_screen
"""
import datetime as dt
import os
import sys
import tempfile
from pathlib import Path

os.environ["SQLITE_PATH"] = str(Path(tempfile.mkdtemp()) / "test.db")
os.environ.pop("DATABASE_URL", None)
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from airsathi import db, views  # noqa: E402

ok = 0


def check(cond, msg):
    global ok
    if not cond:
        raise AssertionError(msg)
    ok += 1
    print("  ok -", msg)


db.init()
now = views.now_ist()
hour = now.replace(minute=0, second=0, microsecond=0)
utc = dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")


def put_now(st, ts, aqi, tier):
    db.upsert("station_now", ["station"], {"station": st, "ts": ts.isoformat(), "aqi": aqi, "dominant": None, "tier": tier,
                                            "label": views.TIER_LABELS[tier], "data_age_h": None, "updated_at": utc})


def put_hour(st, ts, source, pm25, aqi):
    db.execute("INSERT INTO hourly (station, ts, source, pm25, aqi) VALUES (?,?,?,?,?)", (st, ts.isoformat(), source, pm25, aqi))


print("live station: PM2.5 comes from the station's own hour")
put_hour("silkboard", hour, "station", 41.6, 88)
put_hour("silkboard", hour, "cams_corr", 30.0, 120)
put_now("silkboard", hour, 88, "live")
v = views.live_station("silkboard")["now"]
check(v["pm25_hour"] == {"value": 42, "ts": hour.isoformat(), "source": "station"}, "station PM2.5, rounded, with its hour")
check(v["station_last_ts"] == hour.isoformat(), "last station reading is this hour")

print("station silent for 2 days: model PM2.5 for this hour, and when the station last reported")
old = hour - dt.timedelta(hours=40)
put_hour("hebbal", old, "station", 55.0, 101)
put_hour("hebbal", old + dt.timedelta(hours=1), "station", None, None)      # an hour with no valid AQI is not counted
put_hour("hebbal", hour, "cams_corr", 28.8, 151)
put_now("hebbal", hour, 151, "estimate")
v = views.live_station("hebbal")["now"]
check(v["pm25_hour"]["source"] == "cams" and v["pm25_hour"]["value"] == 29, "estimate tier uses the CAMS PM2.5 for this hour")
check(v["station_last_ts"] == old.isoformat(), "last valid station hour is 40 h ago")

print("station never reported")
put_hour("madikeri", hour, "cams_corr", 20.2, 70)
put_now("madikeri", hour, 70, "estimate")
v = views.live_station("madikeri")["now"]
check(v["station_last_ts"] is None, "no station reading at all gives null")
check(v["pm25_hour"]["value"] == 20, "model PM2.5 is still shown")

print("no data at all: fields are missing or null, never an error")
put_now("mysuru", hour, None, "none")
v = views.live_station("mysuru")["now"]
check(v.get("pm25_hour") is None and v.get("station_last_ts") is None, "nothing to show, nothing invented")

print(f"\nALL {ok} HOME-SCREEN CHECKS PASSED")
