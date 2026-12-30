"""End-to-end push and mail checks in the disposable lab cluster."""
import json, os, socket, ssl, subprocess, tempfile, time, shutil, threading
from pathlib import Path
from email import policy
from email.parser import BytesParser
from contextlib import closing
from integration import ROOT, Client, open_server
from pg_test_store import config
from trace_check import records
from delivery import pending, deliver

def wait_until(check):
    for _ in range(160):
        if check():return
        time.sleep(.1)
    raise AssertionError("Timed out waiting for "+str(check))

def login(c,user="demo_a"):
    c.call("LOGIN",username=user,password="DemoPass123!",push=True)

def operator(proc,cmd):
    proc.stdin.write(cmd+"\n")
    proc.stdin.flush()

def push(folder):
    db=folder/"live"
    proc,port=open_server(db,seed=True)
    client=None
    try:
        with closing(Client(port)) as a, closing(Client(port)) as b:
            login(a)
            login(b,"demo_b")
            client=subprocess.Popen([str(ROOT/"build/atb-client.exe"),"127.0.0.1",str(port),"--log"],
                cwd=folder,stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.PIPE)
            client.stdin.write(b"2\ndemo_a\nDemoPass123!\n")
            client.stdin.flush()
            log=folder/"client.log"
            wait_until(lambda:log.exists() and b'"accountId":1' in log.read_bytes())
            alerts=[]
            for cmd,kind in [("delay 301 30","DELAY"),("schedule 301 2030-01-17 09:45","SCHEDULE_CHANGED"),("cancel 301","FLIGHT_CANCELLED")]:
                operator(proc,cmd)
                event=a.read()  # No GET_INBOX or other outgoing request.
                assert event["event"]==kind and event["data"]["flightId"]==301 and "id" not in event
                alerts.append(event)
                wait_until(lambda:kind.encode() in log.read_bytes())
                assert len(records(log.read_bytes()))==2+len(alerts)
            b.sock.settimeout(.45)
            try:
                b.sock.recv(1)
                raise AssertionError("unrelated owner received a frame")
            except socket.timeout:pass
            out,err=client.communicate(b"7\n11\n11\n0\n",timeout=10)
            assert not err and out.count(b"FLIGHT ALERT")==3 and b"DISRUPTED" not in err and out.count(b"FLIGHT_CANCELLED")>=2,(out,err)
            assert [e["eventId"] for e in alerts]==[3,4,5]
            assert [e["id"] for e in a.call("GET_INBOX")["items"]][-3:]==[3,4,5]
        with closing(Client(port)) as again:
            login(again)
            assert [e["id"] for e in again.call("GET_INBOX")["items"]][-3:]==[3,4,5]
        rows=pending(config(db),0)
        assert [r["type"] for r in rows]==["DELAY","SCHEDULE_CHANGED","FLIGHT_CANCELLED"]
        print("PASS unsolicited TCP frames, two sessions, terminal idle alerts, account isolation, offline history")
        return rows
    finally:
        if client and client.poll() is None:
            client.kill();client.wait()
        proc.terminate();proc.wait(10)

def registered(folder):
    import uuid
    db=folder/"registered"
    p,port=open_server(db,seed=True)
    try:
        with closing(Client(port)) as c:
            user=dict(username="new_user",password="DemoPass123!")
            for bad in ("abc","xx..xx@test.invalid","bad@-abc.invalid",12):
                c.call("REGISTER","BAD_REQUEST",email=bad,**user)
            c.call("REGISTER",email="new+ticket@example.invalid",**user)
            c.call("LOGIN",push=True,**user)
            offer=c.call("SEARCH",**{"from":"HAN","to":"SGN","departDate":"2030-01-15","pax":1,"cabin":"ECONOMY","sort":"PRICE"})["offers"][0]
            bid=c.call("HOLD",offerId=offer["offerId"],passengers=[dict(fullName="Nguyễn An")],key=str(uuid.uuid4()))["bookingId"]
            c.call("PAY",bookingId=bid,method="MOCK_CARD",scenario="APPROVE",key=str(uuid.uuid4()))
            for command in ["delay 101 30","schedule 101 2030-01-15 10:00","cancel 101"]:
                operator(p,command)
                assert c.read()["data"]["flightId"]==101
            rows=pending(config(db),0)
            assert len(rows)==4 and all(r["email"]=="new+ticket@example.invalid" for r in rows)
            return rows
    finally:
        p.terminate();p.wait(10)

def check_smtp(folder,rows):
    openssl=shutil.which("openssl") or r"D:\Git\usr\bin\openssl.exe"
    if not Path(openssl).is_file():
        print("SKIP local SMTP/TLS fixture (OpenSSL not installed)")
        return
    cert=folder/"smtp.pem"
    key=folder/"smtp.key"
    subprocess.run([openssl,"req","-x509","-newkey","rsa:2048","-nodes","-days","1","-subj","/CN=localhost",
          "-addext","subjectAltName=IP:127.0.0.1","-keyout",str(key),"-out",str(cert)],
          check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    context=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(cert,key)
    os.environ["SSL_CERT_FILE"]=str(cert)
    received=[]
    with socket.socket() as listener:
        listener.bind(("127.0.0.1",0))
        listener.listen()
        listener.settimeout(10)
        def receive():
            for _ in rows:
                with context.wrap_socket(listener.accept()[0],server_side=True) as sock:
                    sock.settimeout(8)
                    with sock.makefile("rwb",buffering=0) as f:
                        f.write(b"220 localhost ESMTP\r\n")
                        while True:
                            line=f.readline()
                            if not line:break
                            cmd=line.strip().split(b" ")[0].upper()
                            if cmd==b"EHLO":f.write(b"250-localhost\r\n250 AUTH PLAIN\r\n")
                            elif cmd==b"AUTH":f.write(b"235 authenticated\r\n")
                            elif cmd==b"DATA":
                                f.write(b"354 send\r\n")
                                parts=[]
                                while True:
                                    line=f.readline()
                                    assert line
                                    if line==b".\r\n":break
                                    parts.append(line)
                                received.append(BytesParser(policy=policy.default).parsebytes(b"".join(parts)))
                                f.write(b"250 stored\r\n")
                            elif cmd==b"QUIT":
                                f.write(b"221 bye\r\n")
                                break
                            else:f.write(b"250 ok\r\n")
        t=threading.Thread(target=receive,daemon=True);t.start()
        cfg=dict(host="127.0.0.1",port=listener.getsockname()[1],user="sender@example.invalid",
            sender="sender@example.invalid",_secret="lab-only",registered=True,recipients={"demo_a":"receiver@example.invalid"})
        for r in rows:deliver(r,folder/"smtp-out",cfg)
        t.join(10)
        assert len(received)==8 and all(str(m["To"])=="receiver@example.invalid" for m in received[:4])
        assert all(str(m["To"])=="new+ticket@example.invalid" for m in received[4:])
        print("PASS new account and legacy email routing, 8 SMTP/TLS deliveries")
        assert "T-4-1" in received[0].get_content() and "Nguyễn An" in received[0].get_content()
        for msg,kind in zip(received[1:],["DELAY","SCHEDULE CHANGED","FLIGHT CANCELLED"]):
            assert kind in msg["Subject"] and "VN171" in msg.get_content()
        print("PASS real SMTP over TLS to local test receiver: ticket and three flight alerts")

with tempfile.TemporaryDirectory(dir=ROOT/"build") as tmp:
    folder=Path(tmp)
    alerts=push(folder)
    row=dict(bookingId=4,username="demo_a",issuedAt="2026-12-29T02:00:00Z",cabin="ECONOMY",method="MOCK_CARD",
             ticketCodes=["T-4-1"],passengers=[{"fullName":"Nguyễn An"}],totalVnd=1350000,
             itinerary=[json.loads((ROOT/"lab/seed.json").read_text(encoding="utf8"))["flights"][0]])
    check_smtp(folder,[row,*alerts,*registered(folder)])
