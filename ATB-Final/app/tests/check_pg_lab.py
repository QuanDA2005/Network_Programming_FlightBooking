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
        # Simulate a pre-upgrade database, keeping existing accounts and tickets.
        query(db,"UPDATE snapshot SET body=jsonb_set(body::jsonb,'{flights}',(SELECT jsonb_agg(f) FROM jsonb_array_elements(body::jsonb->'flights') f WHERE (f->>'flightId')::int < 501))::text WHERE id=1;")
        import uuid
        q={"from":"HAN","to":"SGN","departDate":"2030-01-19","cabin":"ECONOMY","sort":"PRICE","pax":1}
        for run in range(2):
            proc,port=open_server(db,seed=True)
            try:
                with closing(Client(port)) as a, closing(Client(port)) as b:
                    for user,c in (("demo_a",a),("demo_b",b)):
                        c.call("LOGIN",username=user,password="DemoPass123!")
                    assert a.call("GET_TICKET",code="T-1-1")["status"]=="ACTIVE"
                    x=a.call("SEARCH",**q)["offers"]
                    y=b.call("SEARCH",**q)["offers"]
                    assert [o["itinerary"][0]["flightId"] for o in x]==[501,502,503]
                    assert [o["availablePax"] for o in x]==[1-run,1,1]
                    if run==0:
                        for client,offers,result in [(a,x,"OK"),(b,y,"SOLD_OUT")]:
                            client.call("HOLD",result,offerId=offers[0]["offerId"],passengers=[{"fullName":"Test One"}],key=str(uuid.uuid4()))
            finally:
                proc.terminate()
                proc.wait(10)
                proc.stdin.close()
                proc.stdout.close()
    print("PASS single-seat migration, ownership, competing holds and restart")
    print("PASS PostgreSQL lab and JDBC advisory lock, 3 seeded statuses, routes and owner rules.")


if __name__ == "__main__":
    main()
