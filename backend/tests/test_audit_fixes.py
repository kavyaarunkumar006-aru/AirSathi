"""Tests for the fixes from the December 2026 product audit (phase 1, "make it safe").
Run from the backend/ folder:   python -m tests.test_audit_fixes
"""
import datetime as dt
import os
import random
import sqlite3
import subprocess
import sys
import tempfile
from pathlib import Path

os.environ["SQLITE_PATH"] = str(Path(tempfile.mkdtemp()) / "test.db")
os.environ.pop("DATABASE_URL", None)
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from fastapi import HTTPException  # noqa: E402

from airsathi import advice, datajob, db, emailer, main, sources, views  # noqa: E402

ok = 0


def check(cond, msg):
    global ok
    if not cond:
        raise AssertionError(msg)
    ok += 1
    print("  ok -", msg)


def raises(code, f, *a, **k):
    try:
        f(*a, **k)
    except HTTPException as e:
        return e.status_code == code
    return False


db.init()
NOW = dt.datetime.now(datajob.IST).replace(tzinfo=None)
H0 = NOW.replace(minute=0, second=0, microsecond=0)


def fake_station(age_h):
    def f(location_id, hours=72):
        return {H0 - dt.timedelta(hours=age_h + k): {"pm25": 60 + random.random() * 5, "pm10": 120.0, "no2": 20.0, "so2": 5.0,
                                                     "o3": 30.0, "co": 0.6} for k in range(48)}
    return f


def fake_cams(lat, lon, past_days=2, forecast_days=3):
    return {H0 + dt.timedelta(hours=k): {"pm25": 40.0 + k * 0.5, "pm10": 90.0, "no2": 15.0, "so2": 4.0, "o3": 40.0, "co": 0.4}
            for k in range(-48, 72)}


sources.cams_hourly = fake_cams

print("C2: forecasts start from the present hour, never a past one")
sources.openaq_hourly = fake_station(18)                       # the audit's case: an 18-hour-old reading
log = datajob.process_station(views.BY_ID["hebbal"], NOW)
rows = db.query("SELECT * FROM forecasts WHERE station = 'hebbal' ORDER BY horizon")
check(log["tier"] == "recent" and len(rows) == 4, "18 h old reading -> 'recent' tier with 4 forecasts")
check(all(dt.datetime.fromisoformat(r["target"]) == H0 + dt.timedelta(hours=r["horizon"]) for r in rows),
      "every stored target = present hour + horizon (not reading time + horizon)")
lv = views.live_station("hebbal")
check(lv["forecast"] and all(f["target"] > NOW.isoformat() for f in lv["forecast"]), "station view shows no past hour")
check(all(f["confidence"] != "high" for f in lv["forecast"]), "an 18 h old reading never gives 'high' confidence")
check([f["h"] for f in lv["forecast"]] == [1, 6, 12, 24], "'in N h' counts from now")
old_width = {r["horizon"]: r["hi"] - r["lo"] for r in rows}
sources.openaq_hourly = fake_station(1)
datajob.process_station(views.BY_ID["hebbal"], NOW)
fresh = {r["horizon"]: r["hi"] - r["lo"] for r in db.query("SELECT * FROM forecasts WHERE station = 'hebbal'")}
check(all(old_width[h] >= fresh[h] for h in fresh) and any(old_width[h] > fresh[h] for h in fresh),
      "likely range is wider for an old reading than for a fresh one")
past = [{"aqi": 300, "target": (NOW - dt.timedelta(hours=2)).isoformat()}, {"aqi": 120, "target": (NOW + dt.timedelta(hours=3)).isoformat()},
        {"aqi": 400, "target": (NOW + dt.timedelta(hours=20)).isoformat()}]
check([f["aqi"] for f in datajob.upcoming(past, NOW)] == [120], "alerts consider only upcoming hours within 12 h")
v = main.advice("hebbal", mode="live", u=None)
check(v["worst_next12h"] is None or v["worst_next12h"]["target"] > NOW.isoformat(), "advice 'next 12 h' is never a past hour")

print("C3: nobody becomes admin by signing up")
tok = main.signup(main.SignUp(email="first@example.com", name="First", password="secret123"))["token"]
u = main.current_user("Bearer " + tok)
check(u["is_admin"] == 0, "the first account ever is NOT admin")
os.environ["ADMIN_EMAILS"] = "boss@example.com"
t2 = main.signup(main.SignUp(email="boss@example.com", name="Boss", password="secret123"))["token"]
check(main.current_user("Bearer " + t2)["is_admin"] == 0, "an address in ADMIN_EMAILS is NOT admin either")

print("C4: password reset limits and old sessions")
sent = []
emailer.send = lambda to, subject, body: sent.append(body)
main._hits.clear()
main.forgot(main.Forgot(email="first@example.com"))
code = sent[-1].split("code is ")[1][:6]
wrong = "000000" if code != "000000" else "111111"
results = [raises(400, main.reset, main.Reset(email="first@example.com", code=wrong, password="newpass123")) for _ in range(5)]
check(all(results), "5 wrong codes are refused")
check(raises(400, main.reset, main.Reset(email="first@example.com", code=code, password="newpass123")),
      "after 5 wrong tries the code is cancelled, even the right one fails")
main.forgot(main.Forgot(email="first@example.com"))
code = sent[-1].split("code is ")[1][:6]
new_tok = main.reset(main.Reset(email="first@example.com", code=code, password="newpass123"))["token"]
check(raises(401, main.current_user, "Bearer " + tok), "after a reset the OLD login token stops working")
check(main.current_user("Bearer " + new_tok)["id"] == u["id"], "the new token works")
check("token" in main.login(main.Login(email="first@example.com", password="newpass123")), "log-in with the new password works")
main._hits.clear()
for _ in range(main.LIMITS["login_email"][0]):
    raises(401, main.login, main.Login(email="first@example.com", password="wrong"))
check(raises(429, main.login, main.Login(email="first@example.com", password="newpass123")), "too many log-in attempts -> 429")
main._hits.clear()
for _ in range(main.LIMITS["forgot_email"][0]):
    main.forgot(main.Forgot(email="first@example.com"))
check(raises(429, main.forgot, main.Forgot(email="first@example.com")), "too many reset-code requests -> 429")
main._hits.clear()

print("M16: no secret, no start")
env = {k: v for k, v in os.environ.items() if k != "JWT_SECRET"}
env["DATABASE_URL"] = "postgresql://user:pw@localhost/none"
r = subprocess.run([sys.executable, "-c", "import airsathi.auth"], cwd=str(Path(__file__).resolve().parents[1]),
                   env=env, capture_output=True, text=True)
check(r.returncode != 0 and "JWT_SECRET is not set" in r.stderr, "production database without JWT_SECRET refuses to start")
env["JWT_SECRET"] = "x" * 40
r = subprocess.run([sys.executable, "-c", "import airsathi.auth"], cwd=str(Path(__file__).resolve().parents[1]),
                   env=env, capture_output=True, text=True)
check(r.returncode == 0, "with JWT_SECRET set it starts")

print("C5: no advice card both recommends cloth and says cloth does not work")
contradiction = 0
for a in range(0, 501, 7):
    for age, conds in [(30, []), (8, []), (70, ["lung"]), (30, ["heart", "pregnant", "outdoor_worker", "athlete"])]:
        for seed in range(12):
            card = advice.personal_advice(a, age, conds, "en", seed)
            if not card:
                continue
            says_cloth = any(w in x["text"].lower() for x in card["actions"] for w in ("cloth", "scarf", "scarves"))
            tip_no_cloth = card["tip"] and card["tip"]["id"] == "tip_cloth"
            contradiction += bool(says_cloth and tip_no_cloth)
check(contradiction == 0, "no card at any AQI, age, condition or tip rotation contains both messages")

print("H4: the alert level a person chose is used on screen too")
me_tok = main.signup(main.SignUp(email="mum@example.com", name="Mum", password="secret123", age=40))["token"]
mu = main.current_user("Bearer " + me_tok)
m = main.member_add(main.MemberIn(name="Ajji", age=72, station="hebbal", alert_threshold=60), mu)
card = advice.personal_advice(107, 72, [], "en", 0, chosen=60)
check(card["threshold"] == 60 and card["alert"] and card["doctor"], "chosen level 60 -> warning shown at AQI 107")
check(advice.personal_advice(107, 72, [], "en", 0)["threshold"] == 101, "without a choice the default (101) applies")
check(advice.personal_advice(300, 30, [], "en", 0, chosen=400)["threshold"] == 201, "a chosen level can never be above the default")
ra = main.advice("hebbal", mode="demo", period="spring", member_id=m["id"], u=mu)
check(ra["advice_now"]["threshold"] == 60, "the advice route uses the member's chosen level")

print("H5: diary never stores a demo AQI")
d = main.diary_add(main.DiaryIn(member_id=m["id"], symptoms=["cough"], mode="demo", period="spring"), mu)
check(d["aqi"] == views.live_station("hebbal")["now"]["aqi"], "diary in Demo mode stores the live AQI")

print("H2: a phone can be removed from alerts")
main.device_add(main.Device(token="phone-1"), mu)
main.device_add(main.Device(token="phone-2"), main.current_user("Bearer " + new_tok))
main.device_remove(main.DeviceOut(token="phone-2"), mu)              # someone else's phone: must stay
main.device_remove(main.DeviceOut(token="phone-1"), mu)
left = {r["token"] for r in db.query("SELECT token FROM devices")}
check("phone-1" not in left and "phone-2" in left, "log-out removes only your own phone")

print("Migration: an existing database gets the new columns and keeps its data")
old_path = Path(tempfile.mkdtemp()) / "old.db"
c = sqlite3.connect(old_path)
c.execute("CREATE TABLE users (id INTEGER PRIMARY KEY AUTOINCREMENT, email TEXT UNIQUE NOT NULL, name TEXT NOT NULL, "
          "pw_hash TEXT NOT NULL, is_admin INTEGER NOT NULL DEFAULT 0, lang TEXT NOT NULL DEFAULT 'en', created_at TEXT NOT NULL, "
          "reset_code TEXT, reset_expires TEXT)")
c.execute("INSERT INTO users (email, name, pw_hash, is_admin, created_at) VALUES ('old@example.com', 'Old', 'x', 1, 'then')")
c.commit()
c.close()
saved = db.SQLITE_PATH
db.SQLITE_PATH = old_path
db.init()
db.init()                                                            # running twice is harmless
row = db.one("SELECT * FROM users WHERE email = 'old@example.com'")
check(row and row["is_admin"] == 1 and row["token_version"] == 0 and row["reset_attempts"] == 0,
      "old users table gains token_version and reset_attempts; existing admin row is untouched")
db.SQLITE_PATH = saved

print("C6: the website credits the method that is really used")
web = (Path(__file__).resolve().parents[2] / "web" / "index.html").read_text(encoding="utf-8")
check("Forecasts by the CSH-AQI model" not in web and "CAMS model trend" in web, "no false CSH-AQI claim for live forecasts")

print(f"\nALL {ok} AUDIT-FIX CHECKS PASSED")
