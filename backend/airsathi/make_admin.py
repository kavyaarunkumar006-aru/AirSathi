"""Give (or take away) admin rights for an existing account. Nobody becomes admin by signing up.

Render's free plan has no shell, so do it in one of two ways:
1. Neon dashboard > SQL Editor:   UPDATE users SET is_admin = 1 WHERE email = 'you@example.com';
2. From your laptop, in the backend/ folder, with DATABASE_URL set to the Neon connection string:
       python -m airsathi.make_admin you@example.com            # grant
       python -m airsathi.make_admin you@example.com --remove   # remove
   Without DATABASE_URL it changes only your local test database.
"""
import sys

from . import db


def main(argv):
    if not argv or argv[0].startswith("-"):
        print(__doc__)
        return 2
    email, remove = argv[0].strip().lower(), "--remove" in argv
    db.init()
    u = db.one("SELECT id, is_admin FROM users WHERE email = ?", (email,))
    if not u:
        print(f"No account with the e-mail {email}. Sign up in the app first.")
        return 1
    db.execute("UPDATE users SET is_admin = ? WHERE id = ?", (0 if remove else 1, u["id"]))
    print(f"{email} is {'no longer' if remove else 'now'} an admin.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
