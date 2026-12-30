"""Local receipt mailbox. Optional SMTP relay for explicitly mapped demo accounts."""
import json
import os
import ssl
import smtplib
import threading
import subprocess
from email.message import EmailMessage
from email.policy import SMTP
from email.utils import formatdate
from datetime import datetime, timedelta, timezone
from pathlib import Path

def vietnam(value):
    return datetime.fromisoformat(value.replace("Z","+00:00")).astimezone(
        timezone(timedelta(hours=7))).strftime("%Y-%m-%d %H:%M")

def make_message(receipt, sender, recipient):
    msg = EmailMessage(policy=SMTP)
    msg["From"], msg["To"] = sender, recipient
    msg["Subject"] = f"ATB flight tickets / Booking {receipt['bookingId']}"
    if receipt.get("reissued"):msg.replace_header("Subject","Updated "+str(msg["Subject"]))
    msg["Date"] = formatdate(localtime=True)
    lines = ["ATB   |   Booking confirmation at time of issue",
             f"Booking #{receipt['bookingId']}   {receipt['cabin']}",
             f"Issued {vietnam(receipt['issuedAt'])}   (all times UTC+7)", ""]
    for code, passenger in zip(receipt["ticketCodes"],receipt["passengers"],strict=True):
        fare=receipt["totalVnd"]//len(receipt["passengers"])
        lines.append(f"{code}   {passenger['fullName']}   ACTIVE at issue   {fare:,} VND")
    for f in receipt["itinerary"]:
        lines.extend(["",f"{f['airline']}   {f['flightNumber']}   {f['flightStatus']}",
                      f"{f['from']}  {vietnam(f['departAt'])}  to  {f['to']}  {vietnam(f['arriveAt'])}"])
    lines.extend(["",f"Total {receipt['totalVnd']:,} VND   {receipt['method']} (simulated)",
                  "Check My bookings and Inbox for later changes. Classroom tickets only."])
    msg.set_content("\n".join(lines),cte="base64")
    return msg

def make_alert(row,sender,recipient):
    data=row["data"]
    msg=EmailMessage(policy=SMTP)
    msg["From"],msg["To"]=sender,recipient
    kind=row["type"].replace("_"," ")
    msg["Subject"]=f"ATB / {data['flightNumber']} / {kind}"
    msg["Date"]=formatdate(localtime=True)
    lines=[f"{data['flightNumber']}   {kind}", "Vietnam time (UTC+7)"]
    if row["type"]=="FLIGHT_CANCELLED":
        lines.append("Cancelled departure: "+vietnam(data["departAt"]))
    else:
        for caption,key in (("Before","old"),("Now","new")):
            lines.append(f"{caption}: {vietnam(data[key+'DepartAt'])} - {vietnam(data[key+'ArriveAt'])}")
    lines.extend(["","Check My bookings for the current itinerary.","Classroom simulation."])
    msg.set_content("\n".join(lines),cte="base64")
    return msg

def relay(msg, cfg):
    context=ssl.create_default_context()
    with smtplib.SMTP_SSL(cfg["host"],int(cfg.get("port",465)),timeout=10,context=context) as server:
        server.login(cfg["user"],cfg["_secret"])
        server.send_message(msg)

def deliver(row, folder, cfg, send=relay):
    user=row["username"]
    directory=folder/("user-"+user)
    directory.mkdir(parents=True,exist_ok=True)
    alert="type" in row
    name=f"event-{row['eventId']}" if alert else f"booking-{row['bookingId']}"
    if row.get("reissued"):name+=f"-exchange-{row['eventId']}"
    path=directory/(name+".eml")
    address=row.get("email") if cfg.get("registered") else None
    if not row.get("email"):address=cfg.get("recipients",{}).get(user)
    if path.exists():return
    msg=(make_alert if alert else make_message)(row,cfg.get("sender","tickets@atb.invalid"),address or user+"@atb.invalid")
    tmp=path.with_suffix(".tmp")
    tmp.write_bytes(msg.as_bytes())
    if address:
        send(msg,cfg)
    tmp.replace(path)
    print("Email submitted to relay:" if address else "Local email:",path,flush=True)

def pending(env,after):
    from postgres_local import psql
    db=env["ATB_DB_URL"].split("/")[-1]
    sql=f"""WITH doc AS (SELECT body::jsonb j FROM snapshot WHERE id=1), events AS (
    SELECT r.value AS entry FROM doc, jsonb_each(j->'receipts') r
    UNION ALL
    SELECT e.value || jsonb_build_object('eventId',e.value->'id')
    FROM doc, jsonb_array_elements(j->'inbox') e
    WHERE e.value->>'type' IN ('DELAY','SCHEDULE_CHANGED','FLIGHT_CANCELLED'))
    SELECT entry || jsonb_build_object('username',a.key,'email',a.value->>'email')
    FROM doc, events, jsonb_each(j->'accounts') a
    WHERE a.value->>'accountId'=entry->>'owner' AND (entry->>'eventId')::int>{int(after)}
    ORDER BY (entry->>'eventId')::int;"""
    rows=psql(int(env["ATB_PG_PORT"]),env["ATB_DB_PASSWORD"],sql,user=env["ATB_DB_USER"],database=db)
    return [json.loads(line) for line in rows.split("\n") if line]

def start_worker(env,folder,cfg=None):
    stop=threading.Event()
    cfg=cfg or {}
    print("Mail mode:", "SMTP for registered addresses" if cfg and cfg.get("registered") else "SMTP for mapped accounts only" if cfg else "local .eml only", flush=True)
    def work():
        last=0
        failed={}
        while not stop.wait(2):
            try:
                for row in pending(env,last):
                    last=row["eventId"]
                    failed[last]=row
                for key,row in list(failed.items()):
                    try:
                        deliver(row,folder,cfg)
                        del failed[key]
                    except Exception as exc:
                        print("Email pending for event",key,type(exc).__name__,getattr(exc,"smtp_code",""),flush=True)
                if failed:
                    stop.wait(15)
            except (OSError,subprocess.CalledProcessError,ValueError) as exc:
                print("Waiting for receipt store:",type(exc).__name__,flush=True)
    stop.thread=threading.Thread(target=work,daemon=True,name="ticket-mail")
    stop.thread.start()
    return stop
