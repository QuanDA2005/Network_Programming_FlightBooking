import argparse
from contextlib import contextmanager
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parent
ADMIN = "atb_local_admin"
APP = "atb_app"


def utility(program):
    path = shutil.which(program)
    if path:
        return path
    raise SystemExit(f"{program} is required. Add PostgreSQL bin to PATH.")


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def psql(port, password, query, *, user=ADMIN, database="postgres"):
    env = dict(os.environ, PGPASSWORD=password, PGCLIENTENCODING="UTF8")
    return subprocess.run(
        [utility("psql"), "-X", "-w", "-h", "127.0.0.1", "-p", str(port),
         "-U", user, "-d", database, "-v", "ON_ERROR_STOP=1", "-At"],
        input=query, text=True, encoding="utf-8", capture_output=True, env=env, check=True,
    ).stdout.strip()


@contextmanager
def cluster(folder, port):
    folder.mkdir(exist_ok=True, parents=True)
    data = folder / "pgdata"
    admin_file = folder / "pg-admin.pass"
    app_file = folder / "pg-app.pass"
    if not (data / "PG_VERSION").exists():
        if data.exists() or admin_file.exists() or app_file.exists():
            raise RuntimeError(f"Incomplete lab cluster. Choose an empty folder. See {folder}")
        admin_password = secrets.token_urlsafe(32)
        admin_file.write_text(admin_password + "\n", encoding="ascii")
        subprocess.run([utility("initdb"), "-D", str(data), "-U", ADMIN, "-E", "UTF8",
                        "--auth=scram-sha-256", "--pwfile=" + str(admin_file)], check=True)
        app_file.write_text(secrets.token_urlsafe(32) + "\n", encoding="ascii")
    admin_password = admin_file.read_text(encoding="ascii").strip()
    app_password = app_file.read_text(encoding="ascii").strip()
    if not re.fullmatch(r"[A-Za-z0-9_-]+", app_password):
        raise RuntimeError("Invalid local lab credential file.")
    ctl = utility("pg_ctl")
    subprocess.run([ctl, "-D", str(data), "-l", str(folder/"postgres.log"), "-w", "-t", "30",
                    "-o", f"-h 127.0.0.1 -p {port}", "start"], check=True)
    try:
        role = psql(port, admin_password, "SELECT 1 FROM pg_roles WHERE rolname='atb_app';")
        if not role:
            # CREATEDB is scoped to this isolated lab cluster, for test databases and new lab copies.
            psql(port, admin_password, f"CREATE ROLE {APP} LOGIN CREATEDB PASSWORD '{app_password}';")
        yield app_password
    finally:
        subprocess.run([ctl, "-D", str(data), "-m", "fast", "-w", "-t", "30", "stop"], check=True)


def database(port, name, password):
    if not re.fullmatch(r"[a-z][a-z0-9_]{0,47}", name):
        raise ValueError("Use a lowercase PostgreSQL database name, e.g. atb_lab2.")
    exists = psql(port, password, f"SELECT 1 FROM pg_database WHERE datname='{name}';", user=APP)
    if not exists:
        psql(port, password, f"CREATE DATABASE {name};", user=APP)
    return dict(os.environ, ATB_PG_PORT=str(port), ATB_DB_URL=f"jdbc:postgresql://127.0.0.1:{port}/{name}",
                ATB_DB_USER=APP, ATB_DB_PASSWORD=password, ATB_DB_SEED="")


def main(mail=None):
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["server","lab","check"])
    parser.add_argument("host", nargs="?", default="127.0.0.1")
    parser.add_argument("port", nargs="?", default=5051, type=int)
    parser.add_argument("name", nargs="?", default=None)
    args = parser.parse_args()
    if args.action == "check":
        build = ROOT / "build"
        with tempfile.TemporaryDirectory(prefix="postgres-check-", dir=build) as temp:
            port = free_port()
            with cluster(Path(temp), port) as password:
                env = database(port, "atb_test", password)
                for script in ("integration.py","error_matrix.py","trace_check.py","check_pg_lab.py","final_checks.py","push_check.py","wallet_check.py"):
                    subprocess.run([sys.executable, str(ROOT/"tests"/script)], cwd=ROOT, env=env, check=True)
        return
    port = free_port()
    with cluster(ROOT/"data"/"pg-local", port) as password:
        env = database(port, args.name or ("atb_lab" if args.action == "lab" else "atb1"), password)
        if args.action == "lab":
            env["ATB_DB_SEED"] = str(ROOT/"lab"/"seed.json")
        print(f"PostgreSQL lab at 127.0.0.1:{port}. Starting ATB/1 on {args.host}:{args.port}.", flush=True)
        command = [utility("java"), "-Datb.consoleTrace=true", "-cp", "build;lib/*", "Server", args.host, str(args.port), "--trace", str(ROOT/"data"/"server.log")]
        from delivery import start_worker
        worker = start_worker(env, ROOT/"data"/"mail"/env["ATB_DB_URL"].split("/")[-1],mail)
        jvm = subprocess.Popen(command, cwd=ROOT, env=env)
        try:
            if jvm.wait():
                raise RuntimeError(f"Java exited with code {jvm.returncode}.")
        except KeyboardInterrupt:
            if jvm.poll() is None:
                jvm.terminate()
                jvm.wait(10)
        finally:
            worker.set()
            worker.thread.join(12)


if __name__ == "__main__":
    main()
