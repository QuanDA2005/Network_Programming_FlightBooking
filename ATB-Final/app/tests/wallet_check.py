from integration import *
from contextlib import closing
def key():return str(uuid.uuid4())
with tempfile.TemporaryDirectory(dir=ROOT/"build") as tmp:
 db=Path(tmp)/'wallet'
 p,port=open_server(db,seed=True)
 def op(cmd):
  p.stdin.write(cmd+'\n');p.stdin.flush();time.sleep(.25)
 def login(c,amount):
  assert c.call("LOGIN",username="demo_b",password="DemoPass123!",push=True)['balanceVnd']==amount
 def find(c):
  return c.call("SEARCH",**{"from":"HAN","to":"SGN","departDate":"2030-01-30","pax":1,"cabin":"ECONOMY","sort":"PRICE"})['offers']
 def pay(bid):return dict(bookingId=bid,scenario="APPROVE",method="MOCK_WALLET",key=key())
 try:
  with closing(Client(port)) as c:
   login(c,20000000)
   big=c.call("SEARCH",**{"from":"HAN","to":"SGN","departDate":"2030-01-15","returnDate":"2030-01-20","pax":6,"cabin":"ECONOMY","sort":"PRICE"})["offers"]
   # Use a second purchase to exceed the balance.
   def hold(o,n):return c.call("HOLD",offerId=o["offerId"],passengers=[dict(fullName="Test "+str(i)) for i in range(n)],key=key())["bookingId"]
   one=hold(next(o for o in big if o["availablePax"]>=6),6)
   paid=c.call("PAY",**pay(one))
   other=hold(next(o for o in big if o["itinerary"][0]["flightId"]==103 and o["itinerary"][1]["flightId"]==202),6)
   c.call("PAY","INSUFFICIENT_FUNDS",**pay(other))
   c.call("CANCEL",bookingId=other,key=key())
   assert c.call("CANCEL",bookingId=one,key=key())["balanceVnd"]==20000000
   bid=hold(find(c)[0],1)
   tx=pay(bid)
   op("delaypay once 1 drop")
   c.call("PAY","PAYMENT_DECLINED",**dict(tx,scenario="DECLINE",key=key()))
   start=time.monotonic()
   c.sock.sendall(frame(dict(v=1,id=c.id+1,op="PAY",data=tx)))
   assert c.stream.read(1)==b'' and time.monotonic()-start>=.95
  with closing(Client(port)) as c:
   login(c,18900000)
   assert c.call("PAY",**tx)["balanceVnd"]==18900000
   f=find(c)
   change=dict(pay(bid),offerId=f[2]["offerId"],deltaVnd=100000)
   assert c.call("PAY",**change)["balanceVnd"]==18800000
   op("schedule 603 2030-02-30 14:30")
   op("schedule 603 2030-01-31 14:30")
   e=c.read();assert e['event']=='SCHEDULE_CHANGED' and e['data']['newDepartAt']=='2030-01-31T07:30:00Z' and e['data']['newArriveAt']=='2030-01-31T09:40:00Z',e
   assert c.call("CHANGE",bookingId=bid,offerId=f[1]["offerId"],deltaVnd=-50000,key=key())["balanceVnd"]==18850000
   assert c.call("CANCEL",bookingId=bid,key=key())["balanceVnd"]==20000000
   print("PASS wallet, insufficient funds, one-shot lost reply, replay, exchange, schedule and arrival, refund")
 finally:p.terminate();p.wait(10)

