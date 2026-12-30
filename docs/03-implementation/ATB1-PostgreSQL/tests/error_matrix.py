"""Protocol/business failure paths using an isolated database and real TCP sockets."""
from collections import Counter
import json
from pathlib import Path
import socket
import struct
import tempfile
import time
import uuid

from integration import Client, ROOT, frame, open_server
from pg_test_store import expire_booking, lock_snapshot

D = json.loads(Path(__file__).with_name("fixtures.json").read_text(encoding="utf-8"))
COVERED = Counter()


def key():
    return str(uuid.uuid4())


def call(c, op, expected="OK", **data):
    result = c.call(op, expected, **data)
    if expected != "OK":
        assert result == {}, (op, expected, result)
        COVERED[expected] += 1
    return result


def stop(proc):
    proc.terminate()
    proc.wait(10)


def auth(c, user):
    call(c, "REGISTER", **user)
    call(c, "LOGIN", **user)


def check_cases():
    with tempfile.TemporaryDirectory(dir=ROOT / "build") as directory:
        db = Path(directory) / "cases.db"
        server, port = open_server(db)
        try:
            for fixture in D["frameCases"]:
                if "hex" in fixture:
                    raw = bytes.fromhex(fixture["hex"])
                else:
                    body = fixture["text"].encode("utf-8")
                    raw = struct.pack(">I", len(body)) + body
                with socket.create_connection(("127.0.0.1", port), timeout=5) as sock:
                    sock.sendall(raw)
                    sock.shutdown(socket.SHUT_WR)
                    assert not sock.recv(1), fixture["name"]
                print("PASS close:", fixture["name"])

            c = Client(port)
            call(c, "FAKE_OP", "UNKNOWN_OP")
            c.sock.sendall(frame({"v": 2, "id": 2, "op": "SEARCH", "data": {}}))
            bad = c.read()
            assert bad == {"v": 1, "id": 2, "ok": False, "code": "UNSUPPORTED_VERSION", "data": {}}
            assert c.sock.recv(1) == b""
            COVERED["UNSUPPORTED_VERSION"] += 1
            c.close()

            alice, bob = Client(port), Client(port)
            call(alice, "LIST_BOOKINGS", "AUTH_REQUIRED")
            call(alice, "HOLD", "AUTH_REQUIRED", offerId="any", passengers=D["passengers"], key=key())
            call(alice, "REGISTER", **D["account"])
            call(alice, "REGISTER", "USER_EXISTS", **D["account"])
            call(alice, "LOGIN", "INVALID_CREDENTIALS", **dict(D["account"], password="WrongPassword123!"))
            call(alice, "LOGIN", **D["account"])
            call(alice, "LOGIN", "STATE_CONFLICT", **D["account"])
            call(alice, "REGISTER", "STATE_CONFLICT", **D["otherAccount"])
            auth(bob, D["otherAccount"])
            q = D["search"]
            for invalid in [dict(q, pax="1"), dict(q, pax=0), dict(q, pax=7), dict(q, departDate="2030-02-30"),
                            dict(q, returnDate="2030-01-01"), dict(q, cabin="FIRST"), dict(q, extra=1)]:
                call(alice, "SEARCH", "BAD_REQUEST", **invalid)
            assert call(alice, "SEARCH", **dict(q, departDate="2030-01-16")) == {"offers": [], "nextCursor": None}
            assert len(call(alice, "SEARCH", **dict(q, returnDate=D["returnDate"], cabin="BUSINESS"))["offers"][0]["itinerary"]) == 2
            result = call(alice, "SEARCH", **q)
            first, second = result["offers"]
            last = call(alice, "LIST_OFFERS", cursor=result["nextCursor"])["offers"][0]
            call(bob, "LIST_OFFERS", "STALE_OFFER", cursor=result["nextCursor"])
            call(bob, "HOLD", "STALE_OFFER", offerId=first["offerId"], passengers=D["passengers"], key=key())
            hold = {"offerId": first["offerId"], "passengers": D["passengers"], "key": key()}
            call(alice, "HOLD", "BAD_REQUEST", **dict(hold, passengers=["wrong"]))
            call(alice, "HOLD", "BAD_REQUEST", **dict(hold, passengers=D["passengers"]*2))
            # Lock the real PostgreSQL row from another session while HOLD tries to write.
            with lock_snapshot(db):
                call(alice, "HOLD", "BUSY", **hold)
            booking = call(alice, "HOLD", **hold)
            bid = booking["bookingId"]
            own_offer = call(bob, "SEARCH", **q)["offers"][0]
            assert own_offer["availablePax"] == 0
            call(bob, "HOLD", "SOLD_OUT", offerId=own_offer["offerId"], passengers=D["passengers"], key=key())
            assert call(alice, "HOLD", **hold) == booking
            call(alice, "HOLD", "KEY_REUSE", **dict(hold, offerId=second["offerId"]))
            pay = {"bookingId": bid, **D["payment"], "key": key()}
            call(bob, "PAY", "NOT_FOUND", **pay)
            call(alice, "PAY", "BAD_REQUEST", **dict(pay, bookingId=str(bid)))
            declined = dict(pay, scenario="DECLINE", key=key())
            call(alice, "PAY", "PAYMENT_DECLINED", **declined)
            call(alice, "PAY", "PAYMENT_DECLINED", **declined)
            paid = call(alice, "PAY", **pay)
            code = paid["ticketCodes"][0]
            call(alice, "PAY", "STATE_CONFLICT", **dict(pay, key=key()))
            call(alice, "PAY", "KEY_REUSE", **dict(pay, method="MOCK_CARD"))
            call(bob, "GET_TICKET", "NOT_FOUND", code=code)
            assert call(alice, "GET_TICKET", code=code)["passenger"] == D["passengers"][0]
            call(alice, "CHANGE", "PRICE_CHANGED", bookingId=bid, offerId=last["offerId"], key=key())
            assert call(alice, "GET_TICKET", code=code)["itinerary"][0]["flightId"] == 101
            for action in ["delay 101 45", "schedule 101 15", "cancel 102"]:
                server.stdin.write(action + "\n")
            server.stdin.flush()
            for _ in range(50):
                events = call(alice, "GET_INBOX")["items"]
                if len(events) >= 3:
                    break
                time.sleep(.05)
            ids = [event["id"] for event in events]
            assert ids == sorted(ids) and len(ids) == 3
            assert call(alice, "GET_INBOX", afterId=ids[1])["items"] == events[2:]
            # A search reply from before the operator cancelled flight 102.
            for _ in range(50):
                state = call(alice, "LIST_OFFERS", cursor=result["nextCursor"])
                variants = call(alice, "SEARCH", **q)["offers"]
                if all(o["itinerary"][0]["flightId"] != 102 for o in variants):
                    break
                time.sleep(.05)
            assert state["offers"]
            call(alice, "HOLD", "FLIGHT_UNAVAILABLE", offerId=second["offerId"],
                 passengers=D["passengers"], key=key())
            expiring_offer = call(alice, "SEARCH", **q)["offers"][-1]
            held = call(alice, "HOLD", offerId=expiring_offer["offerId"], passengers=D["passengers"], key=key())
            expiring = held["bookingId"]
            call(alice, "CANCEL", bookingId=bid, key=key())
            call(alice, "CANCEL", "STATE_CONFLICT", bookingId=bid, key=key())
            alice.close()
            bob.close()
        finally:
            stop(server)
        # Edit only the temporary test snapshot while Java is stopped. Five-minute real hold stays unchanged.
        expire_booking(db, expiring)
        server, port = open_server(db)
        try:
            c = Client(port)
            call(c, "LOGIN", **D["account"])
            call(c, "PAY", "HOLD_EXPIRED", bookingId=expiring, **D["payment"], key=key())
            assert next(b for b in call(c, "LIST_BOOKINGS")["bookings"] if b["bookingId"] == expiring)["status"] == "EXPIRED"
            call(c, "LOGOUT")
            call(c, "LOGOUT", "AUTH_REQUIRED")
            c.close()
        finally:
            stop(server)
    evidence = ROOT / "evidence" / "tested-error-codes.txt"
    evidence.parent.mkdir(exist_ok=True)
    overview = f"PASS {len(COVERED)} distinct ATB/1 error codes plus {len(D['frameCases'])} socket-close fixtures.\n"
    evidence.write_text(overview + "\n".join(f"{code}: {count}" for code, count in sorted(COVERED.items())) + "\n",
                        encoding="utf-8")
    print(overview, end="")


if __name__ == "__main__":
    check_cases()
