"""Loopback checks for the C sender and the Java decoding demo."""
from pathlib import Path
import json
import socket
import struct
import subprocess
import sys

HERE = Path(__file__).resolve().parent
KEY = "6f3a8cef-8326-46c4-92e6-16790b4f4af2"


def frame(body):
    if isinstance(body, dict):
        body = json.dumps(body, ensure_ascii=False, separators=(",", ":")).encode()
    return struct.pack(">I", len(body)) + body


def read_reply(sock):
    def exact(n):
        result = bytearray()
        while len(result) < n:
            chunk = sock.recv(n - len(result))
            assert chunk, "connection closed before complete reply"
            result.extend(chunk)
        return result
    length = struct.unpack(">I", exact(4))[0]
    assert 1 <= length <= 65536
    return json.loads(exact(length))


def request(id, op, **data):
    return {"v": 1, "id": id, "op": op, "data": data}


def run(classpath):
    # Port 0 lets Java choose an unused local port.
    server = subprocess.Popen(
        ["java", "-cp", classpath, "AtbDemo", "0", "--drop-first-pay-reply"],
        stdout=subprocess.PIPE, text=True,
    )
    try:
        line = server.stdout.readline()
        assert line.startswith("PORT "), line
        port = int(line.split()[1])

        # C sends the real UTF-8 HOLD frame with keys out of order.
        raw = subprocess.check_output([str(HERE / "build" / "atb-client.exe"), str(port)], timeout=8)
        login_reply, hold = [json.loads(line) for line in raw.splitlines()]
        assert login_reply["data"] == {"accountId": 21}
        assert hold == {"v": 1, "id": 2, "ok": True, "code": "OK",
                        "data": {"bookingId": 42, "totalVnd": 1350000,
                                 "expiresAt": hold["data"]["expiresAt"], "status": "HELD"}}
        print("PASS C to Java: split UTF-8 HOLD, field order changed")

        def connect():
            return socket.create_connection(("127.0.0.1", port), timeout=3)

        def login(sock):
            sock.sendall(frame(request(1, "LOGIN", username="demo_user", password="Demo-Only-1234")))
            assert read_reply(sock)["data"] == {"accountId": 21}

        pay = {"bookingId": 42, "method": "MOCK_CARD", "scenario": "APPROVE", "key": KEY}
        with connect() as sock:
            login(sock)
            # Fixture hook closes only after the server saves the first valid payment.
            sock.sendall(frame(request(2, "PAY", **pay)))
            assert sock.recv(1) == b""
        with connect() as sock:
            login(sock)
            sock.sendall(frame(request(7, "PAY", **pay)))
            reply = read_reply(sock)
            assert reply["id"] == 7 and reply["data"]["ticketCodes"] == ["T-8K2F"]
            sock.sendall(frame(request(8, "PAY", **dict(pay, scenario="DECLINE"))))
            assert read_reply(sock)["code"] == "KEY_REUSE"
            sock.sendall(frame(request(9, "PAY", **dict(pay, key="6f3a8cef-8326-46c4-92e6-16790b4f4af3"))))
            assert read_reply(sock)["code"] == "STATE_CONFLICT"
        print("PASS PAY: lost reply, replay with new ID, changed data, second payment blocked")

        with connect() as sock:
            # Two frames in one write exercise stream boundaries only.
            sock.sendall(frame(request(1, "LOGIN", username="demo_user", password="Demo-Only-1234"))
                         + frame(request(2, "PAY", **dict(pay, bookingId="42"))))
            assert read_reply(sock)["code"] == "OK"
            assert read_reply(sock) == {"v": 1, "id": 2, "ok": False, "code": "BAD_REQUEST", "data": {}}
            for i, message, expected in [
                (3, request(3, "NO_SUCH_OP"), "UNKNOWN_OP"),
                (4, dict(request(4, "LOGIN"), v=2), "UNSUPPORTED_VERSION"),
            ]:
                sock.sendall(frame(message))
                reply = read_reply(sock)
                assert reply["id"] == i and reply["code"] == expected
            assert sock.recv(1) == b""
        print("PASS coalesced frames, wrong JSON type, unknown operation and version mismatch")

        for data in [b"\x00\x01\x00\x01",
                     b'\x00\x00\x00\x10{"v":',
                     frame(b'{"v":1,"id":1,"id":2,"op":"PAY","data":{}}'),
                     frame(b'{"v":1,"id":1,"op":"PAY","data":{"key":"\xff"}}'),
                     frame(b'{"v":1,"id":1,"op":"PAY","data":{}}{}')]:
            with connect() as sock:
                sock.sendall(data)
                sock.shutdown(socket.SHUT_WR)
                assert sock.recv(1) == b""
        print("PASS oversize, truncation, duplicate key, invalid UTF-8 and trailing JSON")
    finally:
        server.terminate()
        server.wait(timeout=5)


if __name__ == "__main__":
    run(sys.argv[1])


