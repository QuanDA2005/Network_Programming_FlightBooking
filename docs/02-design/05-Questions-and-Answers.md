# Round 2 · Defense rehearsal

| Lecturer question | Suggested spoken answer |
|---|---|
| What did Round 2 add? | Round 1 chose the topic and architecture. Now we specify the wire format, command rules, session and booking states, failure recovery and verification plan. |
| Where is the application protocol? | ATB/1 defines how we frame a message, what each command means, who can issue it and what the server returns. TCP carries the bytes. |
| Why C and Java? | C lets us handle socket I/O explicitly. Java gives us a straightforward listener and bounded concurrency. The two programs share a byte contract instead of language objects. |
| Why centralized? | The server owns pricing, seat counts and accounts. Two clients asking for the same seat go through the same transaction rules. |
| Why TCP instead of UDP? | We want ordered, reliable bytes for the request sequence. With UDP we would need to add loss recovery and ordering. We still handle uncertain business outcomes ourselves. |
| Does one send equal one receive? | A read can contain fewer or more bytes than one application frame. We read four bytes, validate the length, then read exactly that many payload bytes. |
| Why length prefix instead of CRLF? | Both work with buffering. A length prefix makes the byte cap explicit and lets the JSON body contain whitespace without creating a new frame. |
| Why big-endian? | Both implementations agree which byte comes first, regardless of the host representation. For example length 256 is 00 00 01 00. |
| How do you handle Vietnamese names? | Encode JSON as UTF-8 and count the encoded bytes. We test C-to-Java and Java-to-C with the same fixture. |
| What if a frame length is huge or data stops arriving? | We reject lengths outside the cap before allocating. We also impose a frame deadline and close a socket with an incomplete frame. |
| Why both request ID and retry key? | The request ID pairs one reply with one attempt. The retry key identifies the same business action even after reconnecting. |
| What if two clients buy the last seat? | Each writer obtains a write transaction before checking capacity. The second writer observes the first reservation and gets SOLD_OUT, or BUSY if its lock wait expires. |
| What if one leg of a return trip is sold out? | The reservation for all legs is one transaction. Failure on either leg leaves both counts unchanged. |
| Does search guarantee price or availability? | Search returns a snapshot. HOLD rechecks every leg and the current price, then locks the accepted total until expiry. |
| What if payment fails? | A mock decline keeps the booking held until the deadline. A later attempt uses a new key. An expired hold cannot be paid. |
| What if the successful response is lost? | Reconnect, log in, and resend the original PAY data with its original key. The server returns the stored outcome instead of performing a second payment. |
| What does the user receive? | PAY returns a code per passenger. The inbox records delivery and GET_TICKET returns the itinerary and passenger details. We need approval to count the simulated inbox for email or SMS. |
| Is the ticket code a login token or PNR? | It identifies one passenger ticket in our demo. The booking ID groups passengers. The authenticated owner is required to access either. |
| Can a different account see my ticket? | The query filters by the account bound to the socket. The server returns NOT_FOUND for a missing ticket or one belonging to another user. |
| Why polling instead of push? | Polling fits our single-request loop. We retain alerts in SQLite and resume after the last seen ID. Push would require asynchronous dispatch and would still need replay. |
| Can notifications arrive while offline? | The server stores them while the user is offline. The user retrieves them after login with the last processed ID. |
| How do you change a flight? | We require an eligible same-price replacement. In one transaction, we check the new capacity and update both old and new allocations. A failed change keeps the original itinerary. |
| Why SQLite with multiple threads? | It supports separate readers and one writer at a time. Our writes are short and return BUSY on timeout. We never wait on socket I/O inside a write transaction. |
| What is logged? | For receive and send, we record timing, connection ID, request ID, operation, byte count and result. We omit raw credentials and passenger details. |
| Is TCP secure? | TCP does not encrypt traffic. We use isolated LAN and synthetic data for this classroom demo. A real deployment needs encrypted transport. |
| How will you demo on two machines? | Start the server on a private LAN interface and use that IP and configured port from a separate C client. We show the action on A and matching server logs on B. |
| Which parts have been verified? | Round 2 reviews the design. The slide with acceptance tests describes the evidence we will collect once implementation is ready. |

## Questions to ask the lecturer

1. “Would seeded multi-airline data, mock card or wallet payment, and an account inbox that simulates email or SMS be acceptable for the rubric?”
2. “Is persistent polling acceptable for flight updates, or should the server push updates while the connection is open?”
3. “Is same-price rebooking with a local print or export feature enough for ticket management in this prototype?”
4. “May we use JSON and JDBC libraries while implementing framing, socket I/O and ATB/1 message handling ourselves?”

Khi tập, mỗi người trả lời mỗi câu trong 15–30 giây. Với câu hỏi về lỗi, nói điều kiện xảy ra, trạng thái còn lại ở server và client làm gì tiếp theo.
