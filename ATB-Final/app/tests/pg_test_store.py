from contextlib import contextmanager
from pathlib import Path
import hashlib
import json
import os
import subprocess
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from postgres_local import APP, database, psql, utility

PORT = int(os.environ["ATB_PG_PORT"])
PASSWORD = os.environ["ATB_DB_PASSWORD"]


def db_name(path):
    return "atb_t_" + hashlib.sha256(str(path.resolve()).encode()).hexdigest()[:20]


def config(path):
    return database(PORT, db_name(path), PASSWORD)


def query(path, sql):
    return psql(PORT, PASSWORD, sql, user=APP, database=db_name(path))


@contextmanager
def lock_snapshot(path):
    env = dict(os.environ, PGPASSWORD=PASSWORD)
    peer = subprocess.Popen(
        [utility("psql"), "-X", "-w", "-Atq", "-h", "127.0.0.1", "-p", str(PORT),
         "-U", APP, "-d", db_name(path), "-v", "ON_ERROR_STOP=1"],
        stdin=subprocess.PIPE, stdout=subprocess.PIPE, env=env, text=True)
    try:
        peer.stdin.write("BEGIN; SELECT id FROM snapshot WHERE id=1 FOR UPDATE;\n")
        peer.stdin.flush()
        assert peer.stdout.readline().strip() == "1"
        yield
    finally:
        _, _ = peer.communicate("ROLLBACK;\n", timeout=10)
        assert peer.returncode == 0


def expire_booking(path, id):
    state = json.loads(query(path, "SELECT body FROM snapshot WHERE id=1;"))
    state["bookings"][str(id)]["expiresAt"] = "2000-01-01T00:00:00Z"
    body = json.dumps(state, ensure_ascii=False).replace("'", "''")
    query(path, "UPDATE snapshot SET body='" + body + "' WHERE id=1;")
