# Round 2 · Design review and protocol specification

**Status:** Proposed ATB/1 for IT4062E. Duong Anh Quan (20235990) and Dang Trong Van (20226072).

## Review findings

| Input | Keep | Resolve in Round 2 |
|---|---|---|
| Round 1 (five slides, including an architecture-only slide) | C client, Java server, TCP sockets, database behind server | Replace generic “request/response” with framing, state guards, workflow and recovery. Use seeded airline data rather than implying live aggregation. |
| Teammate's draft | Central authority, worker pool, flight/booking sequences, testable race scenario | CRLF is a delimiter and needs buffering/escaping. TCP guarantees ordered bytes rather than preserved send boundaries. Define a length-prefixed envelope and stable request ID. |
| Teammate's draft | Mock payment and asynchronous alerts as product ideas | Remove card fields. Use a separate booking FSM and connection FSM. Choose socket-bound login, persistent inbox and polling for this review. PNR and a per-passenger ticket code are separate concepts. |
| Lecturer's review checklist | Introduction, architecture, functionality | Put message definitions, states and processing in the main deck. Review before coding. |
| Topic rubric | Full flight workflow | Ask whether mock payment, simulated delivery, polling and limited rebooking count. Keep these assumptions visible. |

## Research and design choices

| Decision | Comparison and rationale |
|---|---|
| C client + Java server | C makes the connect/read/write loop visible and Java simplifies concurrency and data access. Using the same language would simplify tooling, but two languages demonstrate wire interoperability. POSIX or Winsock underneath C. Java uses ServerSocket and Socket. |
| TCP | Byte-stream reliability and ordering fit transactional requests. UDP would require application-level sequencing, loss handling and duplicate handling. Both still need business-level retries for uncertain commits. [RFC 9293](https://www.rfc-editor.org/rfc/rfc9293.html) |
| Length + JSON | CRLF lines are reasonable with a byte cap, escaping and a persistent read buffer. Length-prefix framing handles nested lists and explicit byte limits directly. Use UTF-8 JSON with a small parser on each side, subject to course rules. JSON serializes data, ATB defines behavior. Raw C structs risk layout and byte-order mismatch. [RFC 8259](https://www.rfc-editor.org/rfc/rfc8259.html) |
| Centralized over P2P/hybrid | One authority owns users, price, inventory and mutation history. Peers would add synchronization and trust boundaries with little benefit to this project. |
| SQLite over MySQL | Embedded file lowers two-machine demo setup. Single writer fits the expected small load. MySQL would provide a separate DB service and more write concurrency, at the cost of operations. SQLite still needs a write transaction and busy policy. Enable foreign keys on every connection. [Transactions](https://www.sqlite.org/lang_transaction.html), [Foreign keys](https://www.sqlite.org/foreignkeys.html) |
| Poll vs push | A single request loop works with a terminal UI and makes response handling deterministic. Push reduces delay but needs separate event envelopes, a sole reader and serialized writes, plus persistent replay anyway. Poll at an idle menu or use a single socket-owning I/O loop to multiplex UI intents and polling. |
| Inbox vs real delivery | External email uses SMTP or provider APIs. The proposed inbox exercises the team's own protocol and preserves codes across reconnects. Rubric names email/SMS explicitly. Ask whether the simulator counts. If real delivery is mandatory and permitted, add a server-only outbox adapter, sending after commit with retries and delivery status. [RFC 5321](https://www.rfc-editor.org/rfc/rfc5321.html) |

Course mapping: C byte buffers and bounds (lecture 1); addressing, network byte order and transport (2); connect and socket endpoints (3); listen/accept and reliable stream (4); transport trade-off (5); bounded concurrency (6); syntax, semantics, state and scenarios (7). The website includes a historical schedule; use the current instructor guidance for dates. [IT4062E course material](https://users.soict.hust.edu.vn/linhtd/courses/NetworkProg/), [Java ServerSocket](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/net/ServerSocket.html), [Java ThreadPoolExecutor](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/concurrent/ThreadPoolExecutor.html), [Winsock recv](https://learn.microsoft.com/en-us/windows/win32/api/winsock2/nf-winsock2-recv)

## Rubric → proposed demonstration

| Requirement | Points shown | Evidence |
|---|---:|---|
| Client/server socket | 2 | Run C on laptop A and Java on B, configurable private IP and port 5050. |
| Server message logging | 1 | Redacted RX and TX lines linked by connection and request ID. |
| Register/login | 2 | Create user, log in, log out, try invalid login. |
| Search | 2 | Route, departure/optional return, pax and cabin. |
| Compare | 2 | Seed at least two airlines on same route/date. Sort by price or outbound departure. |
| Book/pay | 3 | HOLD then PAY with mock card or wallet. Show decline and success. |
| Electronic ticket codes | 2 | PAY, inbox entry, GET_TICKET. Email/SMS equivalence pending. |
| Manage | 3 | List, view, change, cancel and export/print. Same-price limit pending. |
| Flight notifications | 3 | Simulate each flight event and retrieve it after reconnect. Polling pending. |

## Wire contract

Frame = unsigned 32-bit length in big-endian order, followed by exactly that many bytes of UTF-8 JSON without BOM. Valid length 1–65,536. No newline terminator. Both sides loop on short I/O; use byte lengths and validate before allocating. C uses fixed-width integers and network-order conversion. Java reads four bytes and checks the unsigned value. Example request on slide 5 has 57 UTF-8 bytes, length prefix hex 00 00 00 39 (no spaces or newline inside body except those represented by the JSON itself).

Request keys v=1, id integer 1..2147483647, op uppercase string, data object. Reply keys v=1, same id, ok Boolean, code uppercase string, data object. Use OK for success. Reject duplicate JSON object keys, bad types, unexpected fields and unsupported values. Invalid UTF-8/JSON, missing/invalid id or broken framing means close and log reason. A parseable envelope with usable id and unsupported version returns UNSUPPORTED_VERSION in v1 then closes. Unknown op returns UNKNOWN_OP. Complete requests with wrong operation data return BAD_REQUEST. Client IDs increase per connection; one outstanding request. Client closes on mismatched response ID, invalid response or deadline. Recovery uses a new connection and fresh request ID.

Absolute frame deadline 10 s from first byte, idle timeout 120 s, client response deadline 15 s. Use an explicit timer/deadline with reads and close a socket that exceeds I/O budget. EOF at boundary is normal; EOF mid-frame is truncated. Prototype pool: 16 workers, zero waiting connections via direct handoff, close immediately when saturated; BUSY is reserved for a valid request blocked at DB. No DB lock is held while reading or writing sockets.

## Operation catalog

All replies also carry the envelope. Fields shown with ? are optional. Guest commands also work while signed in except REGISTER/LOGIN, which require Guest. AUTH_REQUIRED for signed-in-only calls by a guest. STATE_CONFLICT for invalid connection or booking transitions. NOT_FOUND for nonexistent or other-account objects. Error data defaults to {}.

| Request op | Request data | Success data or effect |
|---|---|---|
| REGISTER | username,password | accountId; remains Guest. Username unique; USER_EXISTS. |
| LOGIN | username,password | accountId; binds socket. INVALID_CREDENTIALS on mismatch. |
| LOGOUT | {} | {}; clears identity. |
| SEARCH | from,to,departDate,returnDate?,pax,cabin,sort | offers[], nextCursor (null if done). No match returns empty success. |
| LIST_OFFERS | cursor | same as SEARCH. Expired/invalid cursor gives STALE_OFFER. |
| HOLD | offerId,passengers[],key | bookingId,totalVnd,expiresAt,status=HELD. |
| PAY | bookingId,method,scenario,key | bookingId,status=CONFIRMED,ticketCodes[]. Decline yields PAYMENT_DECLINED. |
| LIST_BOOKINGS | afterId? | bookings[],nextAfterId. Include held, confirmed and terminal entries. |
| GET_TICKET | code | code, bookingId, passenger, itinerary[], cabin, status,totalVnd,currency, issuedAt. |
| CHANGE | bookingId,offerId,key | bookingId,status,ticketCodes[],itinerary. Require confirmed, unused, future and same total. |
| CANCEL | bookingId,key | bookingId,status=CANCELLED,refundVnd. Held cancels with zero refund. |
| GET_INBOX | afterId? | items[] and nextAfterId. User-scoped cursor; start at 0. |

Types and boundaries: positive integer account/booking/event IDs up to 2^31−1; codes and offer IDs opaque strings ≤64 characters. Date YYYY-MM-DD interpreted as local departure date of the relevant airport. API returns ISO-8601 UTC timestamps for flight times, with airport codes for local display. Three uppercase ASCII airport letters, different endpoints. Return date ≥ outbound; return departure must follow outbound arrival. pax 1–6, cabin ECONOMY or BUSINESS, sort PRICE or DEPARTURE. Page ≤20 rows and additionally under frame cap. Offer = ID, list of one or two direct segments (flight instance ID, carrier, number, route, departure and arrival UTC), totalVnd integer, cabin and availablePax (minimum across segments). Offer IDs and page cursors are opaque server-held snapshots valid for five minutes and scoped to the connection. Keep guest offers across LOGIN, clear on logout/close. Retry deduplication takes precedence over offer lookup so a committed HOLD is recoverable after disconnect. For an uncommitted HOLD whose offer disappeared, search again and create a new intent. Enforce a per-connection cap on offer snapshots and evict expired entries.

Passenger object = fullName (1–80 Unicode characters); passenger count must match offer. Username 3–32 lowercase ASCII letters, digits or underscore. Password 12–128 characters with a vetted salted adaptive password hash on server. PAY method MOCK_CARD or MOCK_WALLET, scenario APPROVE or DECLINE, simulator inputs only. Keys are client-generated UUIDs, distinct from request IDs. Currency VND, integer totals with checked arithmetic. Ticket status derives from booking status (ACTIVE or VOID); confirmed future changes preserve ticket codes and update itinerary. Inbox item = id,type (TICKET_ISSUED, DELAY, SCHEDULE_CHANGED or FLIGHT_CANCELLED), createdAt and data with relevant code/flight and changed details. Print/export uses an owned GET_TICKET response locally. UI should show current state from GET_TICKET/LIST_BOOKINGS when replay returns an old result.

## Durable processing

1. Read frame, parse, validate envelope and state, then validate operation data. Associate authenticated account from the socket and check ownership in each record lookup. Log RX metadata. Never use ticket code as proof of ownership.
2. For HOLD/PAY/CHANGE/CANCEL begin a short write transaction before checking inventory, existing result and mutable booking state. Look up unique (accountId, op, key), compare validated request fields, replay prior stored reply data for an exact match and return KEY_REUSE for a mismatch. Use normalized typed values with exact equality, or a canonical fingerprint. Echo the new request ID on replay. Persist successful results and the deterministic mock decline in the same transaction as any effects. Other failures may be re-evaluated. After a received final failure, use a new key for a new intent. Retain recorded keys for the lifetime of the demo database. Persist pending client intent before sending so reconnect can reuse the key.
3. Inventory is per flight instance and cabin. A short BEGIN IMMEDIATE transaction serializes writes. Check price, active flight and every segment's capacity, conditionally debit seats, then write booking and its segment allocations. Any partial failure rolls back the whole set. Confirmed and unexpired held allocations consume inventory. A server job expires holds periodically and booking writers also expire relevant overdue holds transactionally before checking seats. All expiration/cancel paths guard the old state and release exactly once.
4. PAY locks the hold price, rechecks owner, active flight and expiry against server time at the decision point. Decline leaves HELD, approval records simulated payment, marks CONFIRMED, inserts one unique ticket per passenger, and inserts a ticket-issued inbox event together. The mock decision is local and immediate. A real gateway would need an external-payment reconciliation design.
5. CHANGE requires same passenger count, cabin, route/direction and total price with future usable segments. Credit shared old allocations before calculating additional seats, validate every leg, then update inventory, itinerary and ticket details together. Confirmed CANCEL records one mock refund, releases allocation and voids tickets. Owner can cancel unused future bookings; cancelled-flight bookings remain eligible for cancellation even after scheduled departure. Demo flight updates are a trusted server-side action that edits flight state and inserts notifications for affected confirmed customers in one transaction. Reject holds/payments on cancelled flights. Existing ticket details show current flight status; cancellation/refund remains an explicit customer action.
6. Commit before replying. On a transient lock timeout roll back and reply BUSY. On unexpected DB failure return INTERNAL_ERROR when the outcome is known to have rolled back; on ambiguous commit close and let client retry the same key. Log TX completion/failure with sanitized metadata. Client retries BUSY with a small bounded backoff. When EOF or timeout occurs before reply, the result is unknown until replay or querying current state.

Data model: Account 1–N Booking; Airline 1–N FlightInstance; FlightInstance + Cabin → Inventory; Booking 1–N BookingLeg and PassengerTicket; Booking 1–N PaymentEvent; Account 1–N InboxItem and MutationResult. Unique username, ticket code and mutation tuple. Inventory CHECK 0 ≤ remaining ≤ capacity. Use prepared statements. For the plain-TCP classroom prototype use synthetic data and isolated LAN; real deployment needs encryption, hardened credential handling and payment compliance.

## Planned verification and ownership

| Test | Pass condition |
|---|---|
| Golden frame across C/Java | Same bytes for ASCII and Vietnamese names. Split header/body across reads and join two frames; parser emits exactly the intended objects. |
| Length and truncated input | Invalid size rejected before allocation, EOF mid-frame produces no business side effect. |
| Guest and wrong owner | Guest mutation denied; a second account cannot read, cancel or change another account's booking. |
| Race and round trip | With one remaining seat one hold wins; other gets SOLD_OUT after retry if initially BUSY. If return leg is full, outbound count stays unchanged. |
| Commit then drop reply | Retry same account/op/key after reconnect; same booking/payment IDs, no new rows; changed payload with same committed key yields KEY_REUSE. |
| Expire/cancel/pay race | One final state and correct inventory; a late payment is declined as HOLD_EXPIRED. |
| Change rollback | No capacity on replacement; original itinerary and counts remain. |
| Flight alert replay | Offline user logs in and receives committed events in ID order, sees no other account's events, deduplicates by ID. |
| LAN demo | Laptop B binds private interface, allow configured port for private network, laptop A connects by LAN IP. Seed data and inspect paired redacted logs. |

Suggested split: Quan owns C UI, wire fixtures, search/compare and demo integration. Van owns Java listener, auth, transactions and inbox. Both review the wire contract and run cross-language, concurrency and reconnect tests. First freeze the design after feedback, then build echo/framing, then booking happy path, then fault tests and report. No runtime results are asserted by this design review.

## Course material consulted

The supplied Application Protocol Design lecture (pp. 2, 5–6 and 9–13) defines protocol completeness in terms of message format, sequences and processing. The deck's wire format, session and booking state diagrams, message catalog and processing rules implement those review categories. The supplied C, networking concepts, Socket API, basic TCP, UDP and concurrent TCP materials informed the byte-buffer, addressing, transport and worker decisions.

## Error handling reference

| Code | Trigger | Client action |
|---|---|---|
| BAD_REQUEST / UNKNOWN_OP | Wrong fields or unsupported operation within a readable request | Correct the request. |
| UNSUPPORTED_VERSION | Client uses an unsupported wire version | Show version error and reconnect only with a compatible version. |
| AUTH_REQUIRED / INVALID_CREDENTIALS / USER_EXISTS | Guest action needs login, login fails, or username is taken | Sign in, correct credentials, or choose another username. |
| NOT_FOUND | Missing or unowned booking/ticket | Refresh own bookings. |
| STALE_OFFER / PRICE_CHANGED / SOLD_OUT | Offer expired, price changed, or current inventory is insufficient | Search again and confirm a new intent. |
| FLIGHT_UNAVAILABLE | Flight cancelled, departed, or no longer eligible for the operation | Select another itinerary or manage an existing booking. |
| STATE_CONFLICT / HOLD_EXPIRED | Invalid state for action or expired hold | Fetch current state. Start a new hold if appropriate. |
| PAYMENT_DECLINED | Mock decline | Keep hold until expiry. A new payment attempt uses a new key. |
| KEY_REUSE | A recorded key is paired with different data | Recover the original intent or generate a new key for a new intent. |
| BUSY / INTERNAL_ERROR | Lock timeout or known rolled-back server error | Back off on BUSY and retain key for the same intent. Show a generic failure for INTERNAL_ERROR. |

A valid search with zero results returns OK and an empty array. A failed CHANGE leaves the previous booking, ticket and allocation intact. When a transport failure hides the outcome of a mutation, use the same mutation key after reconnecting and signing in. A received structured error and a missing reply are separate cases.
