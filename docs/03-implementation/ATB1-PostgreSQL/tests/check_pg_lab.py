from contextlib import closing
from pathlib import Path
import subprocess
import tempfile
from integration import Client, ROOT, open_server
from pg_test_store import config, query


def main():
    with tempfile.TemporaryDirectory(dir=ROOT/"build") as temp:
        db=Path(temp)/"lab"
        proc, port = open_server(db, seed=True)
        try:
            assert query(db,"SELECT version();").startswith("PostgreSQL ")
            second = subprocess.run(["java", "-cp", "build;lib/*", "Server", "127.0.0.1", "0"],
                cwd=ROOT, env=config(db), capture_output=True, timeout=8)
            assert second.returncode!=0 and b"already owns this database" in second.stderr
            with closing(Client(port)) as c:
                c.call("LOGIN",username="demo_a",password="DemoPass123!")
                assert [r["status"] for r in c.call("LIST_BOOKINGS")["bookings"]] == ["CONFIRMED","CANCELLED","EXPIRED"]
                assert c.call("GET_TICKET",code="T-1-1")["status"]=="ACTIVE"
                assert c.call("GET_TICKET",code="T-2-1")["status"]=="VOID"
                offers=c.call("SEARCH", departDate="2030-01-17",pax=1,cabin="BUSINESS",
                              sort="PRICE",**{"from":"HAN","to":"DAD"})["offers"]
                assert offers[0]["itinerary"][0]["flightId"]==301
            with closing(Client(port)) as b:
                b.call("LOGIN",username="demo_b",password="DemoPass123!")
                b.call("GET_TICKET","NOT_FOUND",code="T-1-1")
        finally:
            proc.terminate()
            proc.wait(10)
            proc.stdin.close()
            proc.stdout.close()
    print("PASS PostgreSQL lab and JDBC advisory lock, 3 seeded statuses, routes and owner rules.")


if __name__ == "__main__":
    main()
