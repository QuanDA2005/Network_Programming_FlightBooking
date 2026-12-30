"""Run the desktop client against a disposable database. No external mail or printing."""
from pathlib import Path
import time,tempfile,subprocess,sys,shutil,os,json
from trace_check import records,ROOT
sys.path.insert(0,str(ROOT))
from postgres_local import cluster,database,free_port
evidence=ROOT/"evidence"
evidence.mkdir(exist_ok=True)
with tempfile.TemporaryDirectory(dir=ROOT/"build") as temp:
    d=Path(temp)
    (d/"build").mkdir()
    shutil.copy2(ROOT/"build/atb-client.exe",d/"build")
    shutil.copytree(ROOT/"gui",d/"gui")
    cp=str(ROOT/"build")+";"+str(ROOT/"lib/*")+";"+str(d)
    flags=["--module-path",str(ROOT/"fx"),"--add-modules","javafx.controls,javafx.swing","-cp",cp]
    subprocess.run(["javac","-J-Xmx128m","-encoding","UTF-8",*flags,"-d",temp,str(ROOT/"tests/GuiCheck.java")],check=True)
    port=free_port()
    with cluster(d/"db",port) as pwd:
        env=database(port,"gui_test",pwd)
        env["ATB_DB_SEED"]=str(ROOT/"lab/seed.json")
        p=subprocess.Popen(["java","-Xms16m","-Xmx192m","-XX:+UseSerialGC","-cp",cp,"Server","127.0.0.1","0","--trace",str(d/"server.log")],
            env=env,cwd=d,stdin=subprocess.PIPE,stdout=subprocess.PIPE)
        try:
            sock=next(line.split()[1].decode() for line in p.stdout if line.startswith(b"PORT "))
            ui=subprocess.Popen(["java","-Xms16m","-Xmx192m","-XX:+UseSerialGC",*flags,"GuiCheck","127.0.0.1",sock],cwd=d)
            try:
                for _ in range(650):
                    if ui.poll() is not None or (d/"ready.txt").exists(): break
                    time.sleep(.1)
                if (d/"ready.txt").exists():
                    p.stdin.write(b"delay 102 30\n")
                    p.stdin.flush()
                    for _ in range(100):
                        if b'"event":"DELAY"' in (d/"data/gui-a/client.log").read_bytes():break
                        time.sleep(.1)
                    (d/"pushed.txt").write_text("OK")
                assert ui.wait(25)==0
            finally:
                if ui.poll() is None:ui.kill();ui.wait()
            c=records((d/"data/gui-a/client.log").read_bytes())
            server=records((d/"server.log").read_bytes())
            assert len(c)>=18 and c==[(b"TX" if dr==b"RX" else b"RX",h,b) for dr,h,b in server]
            req=[json.loads(b) for dr,h,b in c if dr==b"TX"]
            assert [r["op"] for r in req[:4]]==["REGISTER","LOGIN","SEARCH","HOLD"]
            assert [r["data"] for r in req if r["op"]=="GET_INBOX"]==[{},{}]
            extra=[r["data"] for r in req if r["op"]=="PAY" and "offerId" in r["data"]]
            assert [x["scenario"] for x in extra]==["DECLINE","APPROVE"]
            assert extra[0]["key"]!=extra[1]["key"] and extra[1]["method"]=="MOCK_WALLET"
            print("PASS GUI",len(c),"matching TCP frames, full inbox refresh")
        finally:
            for file in d.glob("*.png"):
                shutil.copy2(file,evidence)
            p.terminate()
            p.wait(10)
