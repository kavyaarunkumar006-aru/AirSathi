"""Passwords and login tokens.

- Passwords are stored as PBKDF2-SHA256 hashes with a random salt (Python standard library), never as plain text.
- After login the app gets a JWT token (valid 30 days) and sends it as  Authorization: Bearer <token>.
"""
import base64
import datetime as dt
import hashlib
import hmac
import os
import secrets

import jwt

SECRET = os.environ.get("JWT_SECRET", "")
if not SECRET:
    if os.environ.get("DATABASE_URL", "").startswith("postgres"):
        # A real deployment without a secret would accept tokens anyone can forge: refuse to start.
        raise RuntimeError("JWT_SECRET is not set. Set it on the server (Render creates one from render.yaml).")
    SECRET = "dev-only-change-me"          # laptop / tests only (local SQLite)
ITER = 200_000


def hash_password(pw):
    salt = secrets.token_bytes(16)
    h = hashlib.pbkdf2_hmac("sha256", pw.encode(), salt, ITER)
    return f"pbkdf2${ITER}${base64.b64encode(salt).decode()}${base64.b64encode(h).decode()}"


def check_password(pw, stored):
    try:
        _, it, salt, h = stored.split("$")
        new = hashlib.pbkdf2_hmac("sha256", pw.encode(), base64.b64decode(salt), int(it))
        return hmac.compare_digest(new, base64.b64decode(h))
    except Exception:
        return False


def make_token(user_id, version=0, days=30):
    """`version` is users.token_version: raising it (on password reset) makes every older token invalid."""
    now = dt.datetime.now(dt.timezone.utc)
    return jwt.encode({"sub": str(user_id), "ver": int(version or 0), "iat": now, "exp": now + dt.timedelta(days=days)},
                      SECRET, algorithm="HS256")


def read_token(token):
    """Return (user id, token version), or (None, None) if the token is missing, wrong or expired."""
    try:
        d = jwt.decode(token, SECRET, algorithms=["HS256"])
        return int(d["sub"]), int(d.get("ver", 0))       # tokens from before this change count as version 0
    except Exception:
        return None, None
