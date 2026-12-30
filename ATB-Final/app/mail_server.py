"""Interactive lab server. The SMTP credential lives only in this process."""
import getpass
import re
import smtplib
import ssl
import sys
from email.message import EmailMessage
from email.policy import SMTP
from email.utils import formatdate
from pathlib import Path
import postgres_local

def prompt_address(label):
    address=input(label).strip()
    if not re.fullmatch(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}",address):
        raise ValueError("Invalid email address.")
    return address

def setup():
    if not sys.stdin.isatty():
        raise ValueError("Run this launcher in a local terminal.")
    print("Trusted classroom only. Use your own test addresses.")
    host=input("Implicit TLS SMTP host [smtp.gmail.com]: ").strip() or "smtp.gmail.com"
    port=int(input("Port [465]: ") or "465")
    sender=prompt_address("Sending email: ")
    targets={}
    registered=input("Send to addresses supplied at registration? Trusted clients only [y/N] ").strip().lower()=="y"
    while True:
        name=input("Legacy username [demo_a] or - to skip: ").strip() or "demo_a"
        if name=="-":break
        if not re.fullmatch("[a-z0-9_]{3,32}",name):raise ValueError("Invalid ATB username")
        targets[name]=prompt_address("Recipient mailbox for "+name+": ")
        if input("Map another account? [y/N] ").lower()!="y":break
    if not registered and not targets:raise ValueError("No recipients enabled.")
    secret=getpass.getpass("SMTP app password (hidden): ")
    if host=="smtp.gmail.com":secret=secret.replace(" ","")
    if not secret:raise ValueError("Missing app password")
    cfg=dict(sender=sender,user=sender,host=host,port=port,recipients=targets,_secret=secret,registered=registered)
    with smtplib.SMTP_SSL(host,port,timeout=12,context=ssl.create_default_context()) as relay:
        relay.login(sender,secret)
        print("SMTP authenticated. Registered emails enabled:",registered,"Legacy accounts:",targets)
        if input("Enable sending for these accounts? Type YES: ")!="YES":raise ValueError("Delivery cancelled.")
        if targets and input("Send a test now to each mapped mailbox? [y/N] ").lower()=="y":
            for address in set(targets.values()):
                msg=EmailMessage(policy=SMTP)
                msg["From"],msg["To"],msg["Date"]=sender,address,formatdate(localtime=True)
                msg["Subject"]="ATB delivery check"
                msg.set_content("This mailbox can receive your ATB classroom tickets and flight updates.")
                relay.send_message(msg)
            print("Accepted by SMTP. Check Inbox and Spam before the demo.")
    return cfg

if __name__=="__main__":
    try:
        mail=setup()
    except (ValueError,OSError,EOFError) as exc:
        print("Setup failed:",type(exc).__name__,getattr(exc,"smtp_code",""),str(exc) if isinstance(exc,ValueError) else "")
        raise SystemExit(1)
    postgres_local.main(mail)
