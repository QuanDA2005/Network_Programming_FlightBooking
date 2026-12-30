"""Compare the exact bytes at the C and Java ends of a real demo connection."""
import json
import re
import socket
import subprocess
import tempfile
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
RECORD = re.compile(rb"^ATB (TX|RX) conn=\d+ header=([0-9A-F ]+) bytes=(\d+)\r?\n", re.M)


def records(raw):
    frames = []
    for match in RECORD.finditer(raw):
        direction, hex_header, counted = match.groups()
        n = int(counted)
        header = bytes.fromhex(hex_header.decode("ascii"))
        start = match.end()
        body = raw[start:start+n]
        assert len(header) == 4 and int.from_bytes(header, "big") == n
        assert raw[start+n:].startswith(b"\nEND ATB\n"), (direction, body)
        frames.append((direction, header, body))
    return frames


def run():
    from pg_test_store import config
    evidence = ROOT / "evidence"
    evidence.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=ROOT / "build") as directory:
        db = Path(directory) / "trace.db"
        with (evidence / "server-trace.log").open("wb") as log:
            server = subprocess.Popen(
                ["java", "-cp", "build;lib/*", "Server", "127.0.0.1", "0", "--trace"],
                cwd=ROOT, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=log, env=config(db),
            )
            try:
                banner = server.stdout.readline()
                assert banner.startswith(b"PORT "), banner
                port = banner.split()[1].decode("ascii")
                client = subprocess.run([str(ROOT / "build" / "atb-client.exe"),"127.0.0.1",port,"--demo","--trace"],
                                        cwd=directory, capture_output=True, check=True, timeout=25)
                assert b"DEMO OK" in client.stdout
                (evidence / "client-trace.log").write_bytes(client.stdout)
                demo_frames = records(client.stdout)
                account = json.loads(demo_frames[0][2])["data"]
                paid = next(json.loads(body)["data"] for direction, _, body in demo_frames
                            if direction == b"RX" and b"CONFIRMED" in body)
                ticket = paid["ticketCodes"][0]
                menu = "\n".join(["2",account["username"],account["password"],"8",ticket,"n","0",""])
                manual = subprocess.run([str(ROOT / "build" / "atb-client.exe"),"127.0.0.1",port,"--trace"],
                                        cwd=directory, input=menu.encode(), capture_output=True,
                                        check=True, timeout=20)
                assert b"Print ticket? [y/N]" in manual.stdout
                start=manual.stdout.index(b"ATB/1 e-ticket")
                exported=manual.stdout[start:manual.stdout.index(b"Print ticket?",start)]
                assert b"ATB/1 e-ticket" in exported and ticket.encode() in exported
                (evidence / "menu-trace.log").write_bytes(manual.stdout)
                (evidence / "ticket-sample.txt").write_bytes(exported)
            finally:
                server.terminate()
                server.wait(10)
    c = records((evidence / "client-trace.log").read_bytes()) + records((evidence / "menu-trace.log").read_bytes())
    j = records((evidence / "server-trace.log").read_bytes())
    assert c and j, "Both endpoints must print raw frames"
    assert c == [(b"RX" if direction == b"TX" else b"TX", header, body)
                 for direction, header, body in j], "Different wire bytes or ordering"
    requests = [json.loads(body) for direction, _, body in c if direction == b"TX"]
    replies = [json.loads(body) for direction, _, body in c if direction == b"RX"]
    assert requests[0]["op"] == "REGISTER" and requests[1]["op"] == "LOGIN"
    assert requests[1]["data"]["password"] == "ProtocolDemo123!"
    assert any(r["op"] == "HOLD" and r["data"]["passengers"][0]["fullName"] == "Nguyễn An" for r in requests)
    assert [r["id"] for r in requests] == [r["id"] for r in replies]
    assert "Nguyễn An".encode("utf-8") in (evidence / "client-trace.log").read_bytes()
    check_invalid_reply()
    message = f"PASS {len(c)} raw frames match byte-for-byte at both endpoints, including menu login and print preview. C rejects a wrong reply ID after logging its exact bytes."
    (evidence / "trace-check.txt").write_text(message + "\n", encoding="utf-8")
    print(message)


def check_invalid_reply():
    # Act as a tiny local fixture peer. A different field order and CRLF prove raw printing.
    body = b'{\r\n  "data": {"accountId": 1}, "code": "OK", "id": 88, "ok": true, "v": 1\r\n}'
    header = len(body).to_bytes(4, "big")
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        listener.listen()
        listener.settimeout(5)
        port = str(listener.getsockname()[1])
        c = subprocess.Popen([str(ROOT / "build" / "atb-client.exe"),"127.0.0.1",port,"--trace"],
                             stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        try:
            c.stdin.write(b"2\ncase_user\nProtocolDemo123!\n0\n")
            c.stdin.flush()
            with listener.accept()[0] as peer, peer.makefile("rb") as incoming:
                peer.settimeout(5)
                size = int.from_bytes(incoming.read(4), "big")
                assert json.loads(incoming.read(size))["op"] == "LOGIN"
                peer.sendall(header + body)
                assert peer.recv(1) == b""
            out, err = c.communicate(timeout=5)
            assert (b"RX", header, body) in records(out) and b"No valid reply" in err
        finally:
            if c.poll() is None:
                c.kill()
                c.wait(5)

if __name__ == "__main__":
    run()
