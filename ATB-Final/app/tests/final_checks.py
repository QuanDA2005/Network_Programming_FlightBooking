import json, tempfile, subprocess, time, uuid
from pathlib import Path
from contextlib import closing
from email import policy
from email.parser import BytesParser
from integration import ROOT,Client,frame,open_server
from pg_test_store import config
from trace_check import records
from delivery import deliver,pending

Q=dict(departDate="2030-01-15",pax=1,cabin="ECONOMY",sort="PRICE",**{"from":"HAN","to":"SGN"})
def key():
    return str(uuid.uuid4())

def menus(work,port):
    login=["2","demo_a","DemoPass123!"]
    def run(steps):
        r=subprocess.run([str(ROOT/"build/atb-client.exe"),"127.0.0.1",str(port),"--log"],
            cwd=work,input=("\n".join(steps+["0",""])).encode(),capture_output=True,timeout=30,check=True)
        assert not r.stderr,r.stderr
        text=r.stdout.decode()
        assert '"data":' not in text and 'ATB RX' not in text
        return text
    out=run(["7","1","test_final","DemoPass123!","terminal@example.invalid",*login,"3",*([""]*7),"4","15","2","1","1","15","3","1","2","3",
           "5","2","Nguyễn An","6","4","2","2","6","4","2","1","7","8","T-4-1","n",
           "11","11","9","4","1","y","10","4","8","T-4-1","n","12","13",*login,"14"])
    for word in ["Choose distinct offers","COMPARE","+200000","2h 10m","AUTH_REQUIRED","Registered","VN217","VJ125","QH211","PAYMENT_DECLINED",
                 "CONFIRMED","T-4-1","1350000","VOID","Nguyễn An","No pending write","TICKET_ISSUED"]:
        assert word in out,(word,out)
    assert out.count("Passenger: Nguyễn An")>=3 and "Passenger fare: 1350000 VND" in out
    assert "Print ticket? [y/N]" in out and "Save ticket" not in out
    assert "VJ125" in out and "10:00" in out and not (work/"ticket.txt").exists()
    frames=records((work/"client.log").read_bytes())
    sent=[json.loads(b) for way,h,b in frames if way==b"TX"]
    assert len(sent)*2==len(frames)
    assert sum(x["op"]=="SEARCH" for x in sent)==1 and not any(x["op"]=="LIST_OFFERS" for x in sent)
    assert [m["data"] for m in sent if m["op"]=="GET_INBOX"]==[{},{}]
    pay=[x for x in sent if x["op"]=="PAY"][-1]
    file=work/"pending-atb.json"
    file.write_text(json.dumps(dict(host="127.0.0.1",port=port,account="demo_a",op="PAY",data=pay["data"])))
    assert "another account" in run(["2","demo_b","DemoPass123!","14"])
    assert file.exists()
    assert "T-4-1" in run([*login,"14"]) and not file.exists()
    print("PASS menu 1-15, separate log, local paging, Unicode ticket, wallet, pending write and owner check")

def check_mail(env,folder):
    receipts=pending(env,0)
    assert [r["bookingId"] for r in receipts]==[4,6,5],receipts
    assert pending(env,receipts[-2]["eventId"])==receipts[-1:]
    for row in receipts:
        deliver(row,folder,{})
    msg=BytesParser(policy=policy.default).parsebytes((folder/"user-demo_a"/"booking-5.eml").read_bytes())
    for item in ["Nguyễn","Trần","T-5-1","T-5-2","VN216","VJ125","BUSINESS","8,500,000"]:
        assert item in msg.get_content(),msg
    cfg={"recipients":{"demo_a":"demo@example.invalid"}}
    def offline(*args):
        raise OSError("relay offline")
    try:
        deliver(receipts[0],folder/"relay",cfg,offline)
        raise AssertionError("failure not detected")
    except OSError:
        pass
    sent=[]
    for _ in range(2):
        deliver(receipts[0],folder/"relay",cfg,lambda msg,cfg: sent.append(str(msg["To"])))
    assert sent==["demo@example.invalid"]
    print("PASS out-of-order receipts, local email, simulated relay failure/retry and deduplication")

def extra(p,c,db,work):
    c.call("LOGIN",username="demo_a",password="DemoPass123!")
    for op in ["REGISTER","LOGIN","HOLD","PAY","GET_TICKET","CHANGE","CANCEL","SEARCH"]:
        c.call(op,"BAD_REQUEST")
    for op in ["GET_INBOX","LIST_BOOKINGS"]:
        c.call(op,"BAD_REQUEST",afterId=-1)
    c.call("LOGOUT","BAD_REQUEST",extra=True)
    compare=dict(Q,departDate="2030-01-18",**{"from":"SGN","to":"DAD"})
    for sort,ids in [("PRICE",[402,401]),("DEPARTURE",[401,402])]:
        assert [o["itinerary"][0]["flightId"] for o in c.call("SEARCH",**dict(compare,sort=sort))["offers"]]==ids
    offers=c.call("SEARCH",**dict(Q,pax=2,cabin="BUSINESS",returnDate="2030-01-20"))
    assert len(offers["offers"])==6 and set(offers)=={"offers"}
    code=next(o["offerId"] for o in offers["offers"] if [x["flightId"] for x in o["itinerary"]]==[102,201])
    for name in ["   ","A\nB","", "X"*81]:
        c.call("HOLD","BAD_REQUEST",offerId=code,passengers=[dict(fullName=name)],key=key())
    names=[{"fullName":"Nguyễn An"},{"fullName":"Trần Bình"}]
    for i in [5,6]:
        selected=code if i==5 else next(o["offerId"] for o in offers["offers"] if [x["flightId"] for x in o["itinerary"]]==[103,202])
        assert c.call("HOLD",offerId=selected,passengers=names,key=key())["bookingId"]==i
    for i in [6,5]:
        args=dict(bookingId=i,method="MOCK_CARD",scenario="APPROVE",key=key())
        paid=c.call("PAY",**args)
        assert c.call("PAY",**args)==paid
        assert paid["tickets"]==c.call("GET_INBOX")["items"][-1]["data"]["tickets"]
        for j,tc in enumerate(paid["ticketCodes"]):
            assert paid["tickets"][j]==c.call("GET_TICKET",code=tc)
            assert paid["tickets"][j]["fareVnd"]*2==paid["tickets"][j]["totalVnd"]
            assert c.call("GET_TICKET",code=tc)["passenger"]==names[j]
    check_mail(config(db),work/"mail")
    o=c.call("SEARCH",**Q)["offers"][1]
    hold=dict(offerId=o["offerId"],passengers=names[:1],key=key())
    bid=c.call("HOLD",**hold)["bookingId"]
    p.stdin.write("delay 102 20\nschedule 102 2030-01-15 10:30\ncancel 201\n")
    p.stdin.flush()
    for _ in range(40):
        items=c.call("GET_INBOX")["items"]
        if items[-1]["type"]=="FLIGHT_CANCELLED": break
        time.sleep(.1)
    assert [x["type"] for x in items[-3:]]==["DELAY","SCHEDULE_CHANGED","FLIGHT_CANCELLED"]
    assert c.call("GET_TICKET",code="T-5-1")["status"]=="DISRUPTED"
    assert next(x for x in items if x["data"].get("bookingId")==5)["data"]["tickets"][0]["status"]=="ACTIVE"
    print("PASS full PAY / Inbox / GET_TICKET equality, per-passenger fare, issue snapshot after disruption")
    c.call("HOLD","STALE_OFFER",**dict(hold,key=key()))
    c.call("PAY","FLIGHT_UNAVAILABLE",bookingId=bid,method="MOCK_CARD",scenario="APPROVE",key=key())
    assert c.call("CANCEL",bookingId=bid,key=key())["refundVnd"]==0
    for _ in range(17):
        b=c.call("HOLD",**dict(hold,offerId=c.call("SEARCH",**Q)["offers"][2]["offerId"],key=key()))
        c.call("CANCEL",bookingId=b["bookingId"],key=key())
    page=c.call("LIST_BOOKINGS")
    assert len(page["bookings"])==24 and set(page)=={"bookings"}
    assert c.call("LIST_BOOKINGS")==page
    print("PASS 11 command validation paths, round trip, fare/time order, changed holds, disruptions, 24 bookings")

    group=[dict(fullName="Đ"*79+str(i)) for i in range(6)]
    ids=[]
    for _ in range(16):
        routes=c.call("SEARCH",**dict(Q,pax=6,returnDate="2030-01-20"))["offers"]
        pick=next(x for x in routes if x["availablePax"]>=6)
        ident=c.call("HOLD",offerId=pick["offerId"],passengers=group,key=key())["bookingId"]
        ids.append(ident)
        c.call("PAY",bookingId=ident,method="MOCK_CARD",scenario="APPROVE",key=key())
        c.call("CANCEL",bookingId=ident,key=key())
    assert c.call("GET_INBOX","RESULT_TOO_LARGE")=={}
    assert c.call("LIST_BOOKINGS")["bookings"][-1]["bookingId"]==ids[-1]
    print("PASS oversized inbox rejected without truncation or disconnect")

def exchanges(folder):
    db=folder/"exchange"
    p,port=open_server(db,seed=True)
    try:
        with closing(Client(port)) as c:
            c.call("LOGIN",username="demo_a",password="DemoPass123!")
            def offer(**changes):
                return c.call("SEARCH",**dict(Q,**changes))["offers"][0]["offerId"]
            group=[dict(fullName="An"),dict(fullName="Binh")]
            def swap(o,delta,people,expect="OK"):
                return c.call("CHANGE",expect,bookingId=1,offerId=o,deltaVnd=delta,passengers=people,key=key())
            swap(offer(pax=2),950000,group,"SOLD_OUT")
            assert c.call("GET_TICKET",code="T-1-1")["status"]=="ACTIVE"
            trip=offer(pax=2,returnDate="2030-01-20",cabin="BUSINESS")
            swap(trip,1,group,"PRICE_CHANGED")
            swap(trip,6750000,group[:1],"BAD_REQUEST")
            request=dict(bookingId=1,offerId=trip,deltaVnd=6750000,passengers=group,key=key())
            before=c.call("GET_TICKET",code="T-1-1")
            c.call("CHANGE","PAYMENT_REQUIRED",**request)
            refused=dict(request,method="MOCK_CARD",scenario="DECLINE",key=key())
            c.call("PAY","PAYMENT_DECLINED",**refused)
            c.call("PAY","PAYMENT_DECLINED",**refused)
            c.call("PAY","KEY_REUSE",**dict(refused,scenario="APPROVE"))
            assert c.call("GET_TICKET",code="T-1-1")==before
            request.update(method="MOCK_WALLET",scenario="APPROVE",key=key())
            c.call("PAY","PRICE_CHANGED",**dict(request,deltaVnd=1,key=key()))
            paid=c.call("PAY",**request)
            assert paid==c.call("PAY",**request)
            assert paid["method"]=="MOCK_WALLET" and paid["tickets"][1]["passenger"]==group[1]
            print("PASS paid change rejects bypass, decline, key misuse and incorrect amount, then approves and replays")
            assert paid["chargedVnd"]==6750000 and paid["totalVnd"]==8500000 and len(paid["itinerary"])==2
            assert c.call("GET_TICKET",code="T-1-1")["status"]=="VOID"
            assert c.call("GET_TICKET",code="T-1-3")["passenger"]==group[1]
            assert c.call("GET_INBOX")["items"][-1]["data"]["ticketCodes"]==["T-1-2","T-1-3"]
            cheaper=swap(offer(),-7150000,group[:1])
            assert cheaper["refundVnd"]==7150000 and cheaper["ticketCodes"]==["T-1-4"]
            assert c.call("GET_TICKET",code="T-1-2")["status"]=="VOID"
            assert c.call("GET_TICKET",code="T-1-4")["cabin"]=="ECONOMY"
            assert c.call("CANCEL",bookingId=1,key=key())["refundVnd"]==1350000
            receipts=pending(config(db),0)
            assert len(receipts)==2
            for r in receipts:deliver(r,folder/"exchange-mail",{})
            assert len(list((folder/"exchange-mail").rglob("*.eml")))==2
        steps=["2","demo_b","DemoPass123!","3",*([""]*7),"5","1","An","6","4","1","1",
               "3","HAN","DAD","2030-01-17","","2","BUSINESS","PRICE","9","4","1","An","Binh","y","1","1","8","T-4-3","","0",""]
        result=subprocess.run([str(ROOT/"build/atb-client.exe"),"127.0.0.1",str(port),"--log"],
            cwd=folder,input="\n".join(steps).encode(),capture_output=True,timeout=30,check=True)
        assert b"2150000" in result.stdout and b"Passenger: Binh" in result.stdout,result.stdout
        print("PASS new route, round trip, cabin, group, charge, refund, replay, reissue, capacity and Terminal")
    finally:
        p.terminate();p.wait(10)

with tempfile.TemporaryDirectory(dir=ROOT/"build") as isolated:
    exchanges(Path(isolated))

with tempfile.TemporaryDirectory(dir=ROOT/"build") as tmp:
    work=Path(tmp)
    subprocess.run(["javac","-cp","build;lib/*","-d",tmp,"tests/FailureCheck.java"],check=True)
    subprocess.run(["java","-cp",tmp+";build;lib/*","FailureCheck"],env=config(work/"failure"),check=True)
    db=work/"final"
    proc,port=open_server(db,seed=True)
    try:
        menus(work,port)
        with closing(Client(port)) as c:
            extra(proc,c,db,work)
        with closing(Client(port)) as c:
            f=frame(dict(v=1,id=1,op="GET_INBOX",data={}))
            c.sock.sendall(f+f)
            assert [c.read()["code"],c.read()["code"]]==["AUTH_REQUIRED","BAD_REQUEST"]
            c.sock.settimeout(14)
            c.sock.sendall(b"\x00")
            assert c.sock.recv(1)==b""
            print("PASS combined frames, duplicate request ID and incomplete frame timeout")
    finally:
        proc.terminate()
        proc.wait(10)

