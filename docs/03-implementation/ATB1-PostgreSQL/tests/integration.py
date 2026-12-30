import json, socket, struct, subprocess, tempfile, time, uuid
from pathlib import Path
from pg_test_store import config
from concurrent.futures import ThreadPoolExecutor

ROOT = Path(__file__).resolve().parents[1]
DAY = "2030-01-15"
PASSWORD = "ProtocolDemo123!"
def frame(value):
    body = json.dumps(value, ensure_ascii=False, separators=(",", ":")).encode()
    return struct.pack(">I", len(body)) + body

class Client:
    def __init__(self, port):
        self.sock = socket.create_connection(("127.0.0.1", port), timeout=5)
        self.stream = self.sock.makefile("rb")
        self.id = 0
    def read(self):
        header = self.stream.read(4)
        assert len(header) == 4, header
        return json.loads(self.stream.read(struct.unpack(">I", header)[0]))
    def call(self, op, expected="OK", **data):
        self.id += 1
        raw = frame({"data": data, "op": op, "id": self.id, "v": 1})
        if self.id == 1:
            for piece in (raw[:1], raw[1:13], raw[13:]):
                self.sock.sendall(piece)
        else:
            self.sock.sendall(raw)
        r = self.read()
        assert (r["v"], r["id"], r["code"], r["ok"]) == (1, self.id, expected, expected == "OK"), r
        return r["data"]
    def close(self):
        self.stream.close()
        self.sock.close()

def open_server(db, seed=False):
    env = config(db)
    if seed:
        env["ATB_DB_SEED"] = str(ROOT / "lab" / "seed.json")
    proc = subprocess.Popen(["java", "-cp", "build;lib/*", "Server", "127.0.0.1", "0"],
                            cwd=ROOT, stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, env=env)
    first = proc.stdout.readline()
    assert first.startswith("PORT "), first
    assert proc.stdout.readline().strip() == "Database: PostgreSQL"
    return proc, int(first.split()[1])


def scenario():
    assert (ROOT / "build/Server.class").is_file(), "Build Java server first"
    with tempfile.TemporaryDirectory(dir=ROOT / "build") as work:
        db = Path(work) / "test.db"
        proc, port = open_server(db)
        try:
            for malformed in (b'\x00\x01\x00\x01',
                              b'\x00\x00\x00\x0a{}',
                              b'\x00\x00\x00\x02\xff\xfe'):
                with socket.create_connection(("127.0.0.1",port),timeout=5) as raw:
                    raw.sendall(malformed)
                    raw.shutdown(socket.SHUT_WR)
                    assert raw.recv(1) == b""
            bad = Client(port)
            dup = b'{"v":1,"id":1,"id":2,"op":"SEARCH","data":{}}'
            bad.sock.sendall(struct.pack(">I",len(dup))+dup)
            assert bad.sock.recv(1) == b""
            bad.close()
            alice, bob = Client(port), Client(port)
            criteria = dict(departDate=DAY,pax=1,cabin="ECONOMY",sort="PRICE",**{"from":"HAN","to":"SGN"})
            alice.call("SEARCH", "BAD_REQUEST", **dict(criteria,pax="1"))
            offers = alice.call("SEARCH", **criteria)
            assert len(offers["offers"]) == 2 and offers["nextCursor"]
            tail = alice.call("LIST_OFFERS", cursor=offers["nextCursor"])
            assert tail["offers"] and tail["nextCursor"] is None
            roundtrip = alice.call("SEARCH", **dict(criteria,returnDate="2030-01-20"))
            assert all(len(o["itinerary"]) == 2 for o in roundtrip["offers"])
            for client, user in [(alice, "alice"), (bob, "bob")]:
                client.call("REGISTER", username=user, password=PASSWORD)
                client.call("LOGIN", username=user, password=PASSWORD)
            offer = offers["offers"][0]
            assert tail["offers"][0]["totalVnd"] >= offer["totalVnd"]
            hold = alice.call("HOLD", offerId=offer["offerId"], passengers=[{"fullName":"Nguyễn An"}],key=str(uuid.uuid4()))
            assert hold["status"] == "HELD"
            b = hold["bookingId"]
            pay = dict(bookingId=b, method="MOCK_CARD", scenario="APPROVE", key=str(uuid.uuid4()))
            alice.call("PAY","PAYMENT_DECLINED",**dict(pay,scenario="DECLINE",key=str(uuid.uuid4())))
            alice.id += 1
            alice.sock.sendall(frame({"v":1,"id":alice.id,"op":"PAY","data":pay}))
            alice.close()  # The application never reads this payment reply.
            alice = Client(port)
            alice.call("LOGIN", username="alice", password=PASSWORD)
            for _ in range(30):
                booking = alice.call("LIST_BOOKINGS")["bookings"][0]
                if booking["status"] == "CONFIRMED":
                    break
                time.sleep(.05)
            assert booking["status"] == "CONFIRMED"
            paid = alice.call("PAY", **pay)
            assert paid["ticketCodes"] == booking["ticketCodes"]
            code = paid["ticketCodes"][0]
            bob.call("GET_TICKET","NOT_FOUND",code=code)
            assert alice.call("GET_TICKET", code=code)["passenger"]["fullName"] == "Nguyễn An"
            assert alice.call("LIST_BOOKINGS")["bookings"][0]["bookingId"] == b
            alice.call("CHANGE", "STALE_OFFER", bookingId=b, offerId=offers["offers"][1]["offerId"],
                       key=str(uuid.uuid4()))
            refreshed = alice.call("SEARCH", **criteria)["offers"]
            same_price = next(o for o in refreshed if o["totalVnd"] == offer["totalVnd"]
                              and o["itinerary"][0]["flightId"] != offer["itinerary"][0]["flightId"])
            changed = alice.call("CHANGE",bookingId=b,offerId=same_price["offerId"],key=str(uuid.uuid4()))
            fid = changed["itinerary"][0]["flightId"]
            assert changed["ticketCodes"] == [code]
            proc.stdin.write(f"delay {fid} 45\nschedule {fid} 15\ncancel {fid}\n")
            proc.stdin.flush()
            for _ in range(30):
                events = alice.call("GET_INBOX")["items"]
                if len(events) == 4:
                    break
                time.sleep(.05)
            assert {x["type"] for x in events} == {"TICKET_ISSUED","DELAY","SCHEDULE_CHANGED","FLIGHT_CANCELLED"}
            assert bob.call("GET_INBOX")["items"] == []
            first, second = Client(port), Client(port)
            def race(client, username):
                client.call("LOGIN", username=username, password=PASSWORD)
                o = client.call("SEARCH", **criteria)["offers"][0]
                client.id += 1
                client.sock.sendall(frame({"v":1,"id":client.id,"op":"HOLD","data":{
                    "offerId":o["offerId"],"passengers":[{"fullName":"Race"}],"key":str(uuid.uuid4())}}))
                return client.read()["code"]
            with ThreadPoolExecutor(2) as executor:
                a=executor.submit(race,first,"alice")
                c=executor.submit(race,second,"bob")
                assert sorted([a.result(),c.result()]) == ["OK","SOLD_OUT"]
            first.close()
            second.close()
            assert alice.call("CANCEL",bookingId=b,key=str(uuid.uuid4()))["refundVnd"] == hold["totalVnd"]
            assert alice.call("GET_TICKET",code=code)["status"] == "VOID"
            alice.call("LOGOUT")
            alice.call("GET_INBOX","AUTH_REQUIRED")
            alice.close()
            bob.close()
        finally:
            proc.terminate()
            proc.wait(10)
        proc,port = open_server(db)
        try:
            a = Client(port)
            a.call("LOGIN",username="alice",password=PASSWORD)
            assert a.call("PAY",**pay) == paid
            a.call("PAY","KEY_REUSE",**dict(pay,scenario="DECLINE"))
            assert a.call("GET_TICKET",code=code)["status"] == "VOID"
            a.close()
            output=subprocess.check_output([str(ROOT/"build/atb-client.exe"),"127.0.0.1",str(port),"--demo"],cwd=work, timeout=15)
            assert b"DEMO OK" in output, output
        finally:
            proc.terminate()
            proc.wait(10)
    print("PASS all 12 commands, malformed payload, concurrent hold, lost reply and restart/replay, alerts and C demo")

if __name__ == "__main__":
    scenario()
