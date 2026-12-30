import tempfile,subprocess,shutil,time,socket
from pathlib import Path
from trace_check import ROOT,records
import sys
sys.path.insert(0,str(ROOT))
from postgres_local import free_port

with tempfile.TemporaryDirectory(dir=ROOT/"build") as temp:
    d=Path(temp)/"app"
    d.mkdir()
    shutil.copy2(ROOT.parent/"ATB.cmd",d.parent)
    for name in ("lib","lab"):
        shutil.copytree(ROOT/name,d/name)
    (d/"build").mkdir()
    for pattern in ("*.class","*.exe","*.py"):
        for f in (ROOT/("build" if pattern in ("*.class","*.exe") else ".")).glob(pattern):
            shutil.copy2(f,d/f.relative_to(ROOT))
    port=str(free_port())
    host="127.0.0.2"
    with (d/"startup.txt").open("wb") as log:
        p=subprocess.Popen(["cmd.exe","/c","ATB.cmd","server",host,port,"smoke"],cwd=d.parent,stdin=subprocess.PIPE,stdout=log,stderr=subprocess.STDOUT)
        try:
            for i in range(120):
                if b"Server console" in (d/"startup.txt").read_bytes(): break
                time.sleep(.5)
            else: raise AssertionError((d/"startup.txt").read_bytes())
            menu=["2","demo_a","DemoPass123!","3",*([""]*7),"5","2","Test Passenger","6","4","","","8","T-4-1","n","0",""]
            for slot,steps in [("a",menu),("b",["2","demo_b","DemoPass123!","8","T-4-1","0",""])]:
                r=subprocess.run(["cmd.exe","/c","ATB.cmd","cli",host,port,slot],cwd=d.parent,
                    input="\n".join(steps).encode(),capture_output=True,timeout=25,check=True)
                assert (b"Print ticket? [y/N]" if slot=="a" else b"NOT_FOUND") in r.stdout,r.stdout
            file=d/"data/mail/smoke/user-demo_a/booking-4.eml"
            for _ in range(25):
                if file.exists(): break
                time.sleep(.5)
            assert file.exists(),(d/"startup.txt").read_bytes()
            server=records((d/"data/server.log").read_bytes())
            assert b"Formatted JSON RX" in (d/"startup.txt").read_bytes() and b"Formatted JSON TX" in (d/"startup.txt").read_bytes()
            assert server == records((d/"startup.txt").read_bytes()), "console vs file"
            client=[v for slot in "ab" for v in records((d/f"data/lab-client-{slot}/client.log").read_bytes())]
            assert len(client)==14 and client==[(b"TX" if dr==b"RX" else b"RX",h,b) for dr,h,b in server]
        finally:
            if p.poll() is None:
                p.stdin.write(b"quit\n")
                p.stdin.flush()
                p.wait(35)
        assert p.returncode==0,(d/"startup.txt").read_bytes()
print("PASS ATB.cmd, two client profiles on loopback, 14 matching file frames, automatic .eml, clean shutdown")
