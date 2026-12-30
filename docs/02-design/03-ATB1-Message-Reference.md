# ATB/1 · Message-by-message reference

Use this at Q&A or when implementing. The presentation uses shortened field lists. This sheet gives the complete example bodies and explains who knows each value. Fixtures are illustrative and assume the precondition of each command. A failed reply illustrates an alternate execution, not an extra reply to the successful request.

## Common frame and identity · Slides 4–5

One connection carries ATB/1. A frame starts with a 4-byte unsigned big-endian length from 1 to 65,536, followed by exactly that many UTF-8 JSON bytes. The examples below have no trailing newline. Each request has v, id, op and data. Each response has v, the same id, ok, code and data. v selects the wire version. id links the reply to one request on one connection. op selects the handler and its data schema. ok and code tell C how to interpret the reply. The client waits for the reply before sending its next request.

Java trusts the account bound to the socket after LOGIN, not an account ID entered by C. Java owns the inventory, fares, booking and ticket state. C knows inputs and previously returned data. If it needs a newer state, it asks Java again. offerId locates a temporary server-side offer, bookingId locates the reservation, and code locates one passenger’s ticket. None proves ownership. A key identifies one write attempt across reconnects. Keep the same key and payload after a lost response; use a new key for a new intent. An old successful reply replayed later is historical; refresh the booking to show current state.

## Types shared across operation data

- All request fields shown in examples are required except SEARCH.returnDate and LIST_BOOKINGS/GET_INBOX.afterId. An omitted afterId means zero. Null is reserved for an absent nextCursor and a null booking expiresAt where applicable. Empty collections are arrays. Error data is {}.
- v is integer 1. id and numeric record IDs are positive signed 32-bit integers. afterId is a nonnegative integer. op and code are uppercase strings. Username is 3–32 lowercase ASCII letters, digits or underscore. Password is 12–128 characters. fullName is 1–80 Unicode characters. offerId, code and page cursor are opaque strings up to 64 characters. Each mutation key is a UUID string.
- Airport fields are three uppercase ASCII letters and must differ. departDate and returnDate are local dates in YYYY-MM-DD. pax is 1–6. cabin is ECONOMY or BUSINESS. sort is PRICE or DEPARTURE. Times returned by Java are ISO 8601 UTC. VND prices are nonnegative integer amounts. PAY.method is MOCK_CARD or MOCK_WALLET; scenario is APPROVE or DECLINE.
- Each itinerary is an ordered array of one or two segments. A segment contains flightId, airline, flightNumber, from, to, departAt, arriveAt and flightStatus. flightStatus is SCHEDULED, DELAYED, RESCHEDULED or CANCELLED. An offer adds offerId, totalVnd, cabin and availablePax, the minimum number of available seats across legs.
- Each booking summary contains bookingId, status, ticketCodes, expiresAt, totalVnd, cabin and itinerary. Booking status is HELD, CONFIRMED, EXPIRED or CANCELLED. expiresAt is the hold deadline for HELD and EXPIRED, and null for CONFIRMED and CANCELLED. ticketCodes is empty before issue and retained for void tickets. GET_TICKET.status is ACTIVE or VOID. GET_TICKET.totalVnd is the total of the booking.
- GET_INBOX item has id, type, createdAt and data. TICKET_ISSUED.data contains bookingId and ticketCodes. DELAY and SCHEDULE_CHANGED include flightId, flightNumber, oldDepartAt, oldArriveAt, newDepartAt and newArriveAt. FLIGHT_CANCELLED includes flightId, flightNumber and departAt. The event reflects what was recorded then; fetch the ticket for current flight status.
- SEARCH page uses nextCursor, a string or null. LIST_BOOKINGS and GET_INBOX return nextAfterId as the last emitted ID, or echo afterId on an empty page. Cap each page at 20 rows and the frame limit. When a full page is returned, C may request another page. Never advance the inbox cursor beyond the last item actually displayed.

## REGISTER · Slide 6

Guest. The form supplies both values. Java checks format and uniqueness, creates the account and stays in Guest. C prompts the user to sign in or pick another username.

**C → Java** · 90 bytes · header `00 00 00 5A`

```json
{"v":1,"id":1,"op":"REGISTER","data":{"username":"demo_user","password":"Demo-Only-1234"}}
```

**Java → C, success** · 60 bytes · header `00 00 00 3C`

```json
{"v":1,"id":1,"ok":true,"code":"OK","data":{"accountId":21}}
```

**Java → C, example error** · 56 bytes · header `00 00 00 38`

```json
{"v":1,"id":1,"ok":false,"code":"USER_EXISTS","data":{}}
```

## LOGIN · Slide 6

Guest. Java verifies the password and stores the account against this socket. Success lets C open the signed-in menu. Failure keeps the session Guest.

**C → Java** · 87 bytes · header `00 00 00 57`

```json
{"v":1,"id":2,"op":"LOGIN","data":{"username":"demo_user","password":"Demo-Only-1234"}}
```

**Java → C, success** · 60 bytes · header `00 00 00 3C`

```json
{"v":1,"id":2,"ok":true,"code":"OK","data":{"accountId":21}}
```

**Java → C, example error** · 64 bytes · header `00 00 00 40`

```json
{"v":1,"id":2,"ok":false,"code":"INVALID_CREDENTIALS","data":{}}
```

## LOGOUT · Slide 6

Signed in. Java clears the account and offer snapshots on that socket. C clears the signed-in view and returns to the guest menu.

**C → Java** · 38 bytes · header `00 00 00 26`

```json
{"v":1,"id":3,"op":"LOGOUT","data":{}}
```

**Java → C, success** · 46 bytes · header `00 00 00 2E`

```json
{"v":1,"id":3,"ok":true,"code":"OK","data":{}}
```

**Java → C, example error** · 58 bytes · header `00 00 00 3A`

```json
{"v":1,"id":3,"ok":false,"code":"AUTH_REQUIRED","data":{}}
```

## SEARCH · Slide 7

Guest or signed in. Java validates airports, dates, pax, cabin and sort. It finds matching routes and returns server-owned offer IDs. C displays the price and time and remembers the chosen ID. No results means OK with an empty list and a null cursor.

**C → Java** · 128 bytes · header `00 00 00 80`

```json
{"v":1,"id":4,"op":"SEARCH","data":{"from":"HAN","to":"SGN","departDate":"2026-12-01","pax":1,"cabin":"ECONOMY","sort":"PRICE"}}
```

**Java → C, success** · 336 bytes · header `00 00 01 50`

```json
{"v":1,"id":4,"ok":true,"code":"OK","data":{"offers":[{"offerId":"O-17","itinerary":[{"flightId":101,"airline":"VN","flightNumber":"VN217","from":"HAN","to":"SGN","departAt":"2026-12-01T02:00:00Z","arriveAt":"2026-12-01T04:15:00Z","flightStatus":"SCHEDULED"}],"totalVnd":1350000,"cabin":"ECONOMY","availablePax":3}],"nextCursor":"P-2"}}
```

**Java → C, example error** · 56 bytes · header `00 00 00 38`

```json
{"v":1,"id":4,"ok":false,"code":"BAD_REQUEST","data":{}}
```

## LIST_OFFERS · Slide 7

Guest or signed in. Cursor came from SEARCH or a preceding page on this connection. Java returns another page. C displays it, or searches again if the cursor expired.

**C → Java** · 57 bytes · header `00 00 00 39`

```json
{"v":1,"id":5,"op":"LIST_OFFERS","data":{"cursor":"P-2"}}
```

**Java → C, success** · 335 bytes · header `00 00 01 4F`

```json
{"v":1,"id":5,"ok":true,"code":"OK","data":{"offers":[{"offerId":"O-19","itinerary":[{"flightId":103,"airline":"VN","flightNumber":"VN219","from":"HAN","to":"SGN","departAt":"2026-12-01T05:00:00Z","arriveAt":"2026-12-01T07:15:00Z","flightStatus":"SCHEDULED"}],"totalVnd":1350000,"cabin":"ECONOMY","availablePax":3}],"nextCursor":null}}
```

**Java → C, example error** · 56 bytes · header `00 00 00 38`

```json
{"v":1,"id":5,"ok":false,"code":"STALE_OFFER","data":{}}
```

## HOLD · Slide 8

Signed in. The offer ID came from SEARCH. C collects names and creates a key before sending. Java rechecks price and seat availability for every leg and commits the hold atomically. C stores the returned booking ID and shows price and deadline.

**C → Java** · 139 bytes · header `00 00 00 8B`

```json
{"v":1,"id":6,"op":"HOLD","data":{"offerId":"O-17","passengers":[{"fullName":"Nguyễn An"}],"key":"6f3a8cef-8326-46c4-92e6-16790b4f4af1"}}
```

**Java → C, success** · 130 bytes · header `00 00 00 82`

```json
{"v":1,"id":6,"ok":true,"code":"OK","data":{"bookingId":42,"totalVnd":1350000,"expiresAt":"2026-11-10T05:05:00Z","status":"HELD"}}
```

**Java → C, example error** · 53 bytes · header `00 00 00 35`

```json
{"v":1,"id":6,"ok":false,"code":"SOLD_OUT","data":{}}
```

## PAY · Slide 8

Signed in. The booking ID came from HOLD. Java checks ownership, unexpired hold and usable flights. Approval commits payment, issues one code per passenger and adds an inbox event. C displays the codes. A decline leaves the hold in place; the alternate decline reply uses scenario DECLINE and a separate attempt key.

**C → Java** · 136 bytes · header `00 00 00 88`

```json
{"v":1,"id":7,"op":"PAY","data":{"bookingId":42,"method":"MOCK_CARD","scenario":"APPROVE","key":"6f3a8cef-8326-46c4-92e6-16790b4f4af2"}}
```

**Java → C, success** · 106 bytes · header `00 00 00 6A`

```json
{"v":1,"id":7,"ok":true,"code":"OK","data":{"bookingId":42,"status":"CONFIRMED","ticketCodes":["T-8K2F"]}}
```

**C → Java, decline scenario** · 136 bytes · header `00 00 00 88`

```json
{"v":1,"id":7,"op":"PAY","data":{"bookingId":42,"method":"MOCK_CARD","scenario":"DECLINE","key":"6f3a8cef-8326-46c4-92e6-16790b4f4af5"}}
```

**Java → C, example error** · 61 bytes · header `00 00 00 3D`

```json
{"v":1,"id":7,"ok":false,"code":"PAYMENT_DECLINED","data":{}}
```

## LIST_BOOKINGS · Slide 9

Signed in. The server uses the account from the socket and returns only its bookings. C selects an ID or code from the list. The error example is for a guest.

**C → Java** · 56 bytes · header `00 00 00 38`

```json
{"v":1,"id":8,"op":"LIST_BOOKINGS","data":{"afterId":0}}
```

**Java → C, success** · 380 bytes · header `00 00 01 7C`

```json
{"v":1,"id":8,"ok":true,"code":"OK","data":{"bookings":[{"bookingId":42,"status":"CONFIRMED","ticketCodes":["T-8K2F"],"expiresAt":null,"totalVnd":1350000,"cabin":"ECONOMY","itinerary":[{"flightId":101,"airline":"VN","flightNumber":"VN217","from":"HAN","to":"SGN","departAt":"2026-12-01T02:00:00Z","arriveAt":"2026-12-01T04:15:00Z","flightStatus":"SCHEDULED"}]}],"nextAfterId":42}}
```

**Java → C, example error** · 58 bytes · header `00 00 00 3A`

```json
{"v":1,"id":8,"ok":false,"code":"AUTH_REQUIRED","data":{}}
```

## GET_TICKET · Slide 9

Signed in. Code came from PAY, LIST_BOOKINGS or a ticket-issued inbox item. Java checks ownership. C uses the returned details to display or print locally. A code alone gives no access.

**C → Java** · 57 bytes · header `00 00 00 39`

```json
{"v":1,"id":9,"op":"GET_TICKET","data":{"code":"T-8K2F"}}
```

**Java → C, success** · 409 bytes · header `00 00 01 99`

```json
{"v":1,"id":9,"ok":true,"code":"OK","data":{"code":"T-8K2F","bookingId":42,"passenger":{"fullName":"Nguyễn An"},"itinerary":[{"flightId":101,"airline":"VN","flightNumber":"VN217","from":"HAN","to":"SGN","departAt":"2026-12-01T02:00:00Z","arriveAt":"2026-12-01T04:15:00Z","flightStatus":"SCHEDULED"}],"cabin":"ECONOMY","status":"ACTIVE","totalVnd":1350000,"currency":"VND","issuedAt":"2026-11-10T05:02:00Z"}}
```

**Java → C, example error** · 54 bytes · header `00 00 00 36`

```json
{"v":1,"id":9,"ok":false,"code":"NOT_FOUND","data":{}}
```

## CHANGE · Slide 9

Signed in. Booking ID came from a reply and replacement offer ID from a current search. Java checks ownership, confirmed unused booking, eligible route/cabin/pax, same total and net capacity. It swaps seats atomically or leaves the old booking intact. C displays the returned itinerary.

**C → Java** · 115 bytes · header `00 00 00 73`

```json
{"v":1,"id":10,"op":"CHANGE","data":{"bookingId":42,"offerId":"O-19","key":"6f3a8cef-8326-46c4-92e6-16790b4f4af3"}}
```

**Java → C, success** · 295 bytes · header `00 00 01 27`

```json
{"v":1,"id":10,"ok":true,"code":"OK","data":{"bookingId":42,"status":"CONFIRMED","ticketCodes":["T-8K2F"],"itinerary":[{"flightId":103,"airline":"VN","flightNumber":"VN219","from":"HAN","to":"SGN","departAt":"2026-12-01T05:00:00Z","arriveAt":"2026-12-01T07:15:00Z","flightStatus":"SCHEDULED"}]}}
```

**Java → C, example error** · 54 bytes · header `00 00 00 36`

```json
{"v":1,"id":10,"ok":false,"code":"SOLD_OUT","data":{}}
```

## CANCEL · Slide 9

Signed in. Java checks ownership and cancellable state, releases seats once and voids issued tickets. A held booking returns zero refund. C displays the result and refreshes its own list.

**C → Java** · 98 bytes · header `00 00 00 62`

```json
{"v":1,"id":11,"op":"CANCEL","data":{"bookingId":42,"key":"6f3a8cef-8326-46c4-92e6-16790b4f4af4"}}
```

**Java → C, success** · 102 bytes · header `00 00 00 66`

```json
{"v":1,"id":11,"ok":true,"code":"OK","data":{"bookingId":42,"status":"CANCELLED","refundVnd":1350000}}
```

**Java → C, example error** · 60 bytes · header `00 00 00 3C`

```json
{"v":1,"id":11,"ok":false,"code":"STATE_CONFLICT","data":{}}
```

## GET_INBOX · Slide 10

Signed in. Java returns only this account’s events. C shows the ticket codes or flight update based on type and advances its cursor after processing each item. An empty result leaves its cursor unchanged. The error example is for a guest.

**C → Java** · 53 bytes · header `00 00 00 35`

```json
{"v":1,"id":12,"op":"GET_INBOX","data":{"afterId":0}}
```

**Java → C, success** · 858 bytes · header `00 00 03 5A`

```json
{"v":1,"id":12,"ok":true,"code":"OK","data":{"items":[{"id":1,"type":"TICKET_ISSUED","createdAt":"2026-11-10T05:02:00Z","data":{"bookingId":42,"ticketCodes":["T-8K2F"]}},{"id":2,"type":"DELAY","createdAt":"2026-11-10T05:03:00Z","data":{"flightId":101,"flightNumber":"VN217","oldDepartAt":"2026-12-01T02:00:00Z","oldArriveAt":"2026-12-01T04:15:00Z","newDepartAt":"2026-12-01T03:00:00Z","newArriveAt":"2026-12-01T05:15:00Z"}},{"id":3,"type":"SCHEDULE_CHANGED","createdAt":"2026-11-10T05:04:00Z","data":{"flightId":101,"flightNumber":"VN217","oldDepartAt":"2026-12-01T03:00:00Z","oldArriveAt":"2026-12-01T05:15:00Z","newDepartAt":"2026-12-01T04:00:00Z","newArriveAt":"2026-12-01T06:15:00Z"}},{"id":4,"type":"FLIGHT_CANCELLED","createdAt":"2026-11-10T05:05:00Z","data":{"flightId":101,"flightNumber":"VN217","departAt":"2026-12-01T04:00:00Z"}}],"nextAfterId":4}}
```

**Java → C, example error** · 59 bytes · header `00 00 00 3B`

```json
{"v":1,"id":12,"ok":false,"code":"AUTH_REQUIRED","data":{}}
```

## Shared errors and server processing · Slides 11–12

Read and validate the frame, parse the operation, check session and fields, check ownership/state, run the handler, commit if needed and reply. Close and log a broken frame or invalid JSON. A complete request with bad operation fields gets BAD_REQUEST; unsupported op gets UNKNOWN_OP. Unsupported version gets UNSUPPORTED_VERSION then closes if the request ID is usable. Sign-in-only calls by a guest return AUTH_REQUIRED. REGISTER or LOGIN while signed in returns STATE_CONFLICT. Missing or unowned booking/ticket returns NOT_FOUND.

HOLD may return STALE_OFFER, PRICE_CHANGED, SOLD_OUT or FLIGHT_UNAVAILABLE. PAY may return HOLD_EXPIRED, STATE_CONFLICT, FLIGHT_UNAVAILABLE or PAYMENT_DECLINED. CHANGE may return STALE_OFFER, PRICE_CHANGED, SOLD_OUT, FLIGHT_UNAVAILABLE or STATE_CONFLICT. CANCEL on a disallowed state returns STATE_CONFLICT. For writes, KEY_REUSE means the stored attempt used different data, BUSY means retry with bounded backoff, and INTERNAL_ERROR is returned only for a known rollback. After a missing reply the outcome is unknown. Reconnect, sign in and retry the same write with the same key. Java looks up the committed outcome before rechecking current booking or offer state. A successful replay cannot decrement seats again. Both RX and TX log time, connection, request ID, operation, size and result; credentials and passenger data stay out of logs.

## Diagrams and review

- Architecture → slide 4. Session state and Booking state → slide 11, or use Session state next to Account on slide 6.
- Search and purchase sequence → slides 7–8. Full version with retry stays available for questions.
- Change and cancellation → slide 9, as backup for the command summaries.
- Alert retrieval → slide 10. Wire processing → slide 12.
- Existing diagrams can be reused. The proposed default is an in-app inbox. Ask on slide 13 whether email or SMS must be real and whether simulated payment and same-price rebooking meet the rubric. A real email/SMS adapter would need a verified destination and separate delivery status. The user retrieves full ticket details over ATB/1 regardless of delivery channel.

The field names for nested offer, segment, booking and inbox objects are now proposed explicitly. These clarify the earlier operation catalog. The previous design review remains the source for timeouts, limits, transaction details and acceptance tests.
