# ATB/1 · Full error and recovery reference

This reference defines the error paths for the slide revision. See 03 for the success schemas and 04 for exact byte examples. The earlier per-command examples in 03 are illustrative. This file defines the complete error set for this revision.

## Wire vs. log

C sends an actual frame: four raw bytes containing the unsigned big-endian UTF-8 body length, then that many body bytes. For the GET_TICKET example with id 7 and code T-8K2F, the header is 00 00 00 39 (57 decimal). It is binary, not the characters “00 00 00 39”. JSON stores v and id as numbers, op and code as quoted strings, ok as a Boolean, and data as an object. v=1 selects the interpretation. Positive id increases on each connection and is echoed. C waits for one reply; id helps match and trace, and is distinct from the key used to retry a write. Server logs are separate metadata records and omit credentials/passenger data. No log message crosses the socket.

## Rules common to every command

For normal errors Java replies with v=1, the same request id, ok=false, a string code, and data={}. There is no extra payload. Example:

```json
{"v":1,"id":7,"ok":false,"code":"NOT_FOUND","data":{}}
```

Success uses ok=true and code=OK. A readable frame with invalid shape, field, operation ordering by id or type yields BAD_REQUEST if version and ID can be interpreted. An unsupported integer version with usable ID gets UNSUPPORTED_VERSION and then close. If the length is invalid, the frame is incomplete, UTF-8/JSON is unreadable or the ID is unusable, log the reason and close without a reply. Clean EOF between frames closes normally. If the client sees an invalid reply, unmatched id, unexpected version or response timeout, it closes and treats a pending write as uncertain. This is a transport failure path, not an application reply code.

| Code | Java detects | C handles |
|---|---|---|
| BAD_REQUEST | Invalid envelope, non-increasing id, or invalid command fields/types/values | Correct the request, use a new request id. |
| UNKNOWN_OP | Unrecognized op string | Show protocol incompatibility or use supported command. |
| UNSUPPORTED_VERSION | Unsupported integer version and usable id | Report version incompatibility; reconnect with a supported version. |
| AUTH_REQUIRED | Guest invokes signed-in command | Sign in, then retry if still appropriate. |
| STATE_CONFLICT | Login/register while signed in, or action invalid for current booking state | Refresh own list or return to the proper session state. |
| USER_EXISTS | Username already registered | Choose another username or sign in. |
| INVALID_CREDENTIALS | Username/password do not match | Stay Guest and correct credentials. |
| STALE_OFFER | Structurally valid offer ID/cursor is unknown or expired on this connection | Run SEARCH again. |
| PRICE_CHANGED | Current price differs from offer or replacement cannot meet the same-price rule | Search again and confirm a new offer. |
| SOLD_OUT | Requested capacity no longer available on one or more legs | Choose another offer. Failed CHANGE preserves original seats. |
| FLIGHT_UNAVAILABLE | Flight cancelled, departed or no longer eligible | Choose another flight; manage the existing booking if needed. |
| HOLD_EXPIRED | PAY targets a hold past its deadline | Search/hold again. |
| PAYMENT_DECLINED | Mock simulator declines | Show decline. While held, a new payment attempt uses a new key. |
| NOT_FOUND | Object absent or not owned by the signed-in account | Refresh own bookings. |
| KEY_REUSE | Same committed key with different input | Recover original intent or use a new key for a genuinely different intent. |
| BUSY | Temporary database lock timeout; no write committed for this attempt | Bounded backoff; preserve the same key for the same write. |
| INTERNAL_ERROR | DB read failed or a write is known to have rolled back | Show generic failure. No automatic retry loop. |

If Java cannot establish whether a write committed, it closes rather than sending INTERNAL_ERROR. C signs in again and sends the same write data and key. Java replays a stored result when available. If there is no stored HOLD result and its connection-bound offer is gone, Java returns STALE_OFFER and C searches again.

## Complete command dispatch

Every row below additionally shares BAD_REQUEST, UNKNOWN_OP and UNSUPPORTED_VERSION at the protocol entry point. UNKNOWN_OP and UNSUPPORTED_VERSION are handled before dispatch. The order is framing/envelope, operation lookup, field validation, session guard, then handler. Each handler returns on the first applicable failure. Mutation handlers look up the attempt key before checking current offer or booking state.

| Operation | Handler and success | Additional errors |
|---|---|---|
| REGISTER | Validate account fields and create a unique account. Stay Guest. | USER_EXISTS, STATE_CONFLICT, BUSY, INTERNAL_ERROR |
| LOGIN | Verify credentials and bind the socket to the account. | INVALID_CREDENTIALS, STATE_CONFLICT, BUSY, INTERNAL_ERROR |
| LOGOUT | Clear identity and connection-scoped offers. | AUTH_REQUIRED |
| SEARCH | Validate search criteria, query and sort offers, return a page. | BUSY, INTERNAL_ERROR |
| LIST_OFFERS | Resolve cursor on this connection and return the next page. | STALE_OFFER, BUSY, INTERNAL_ERROR |
| HOLD | Recheck offer, price and both legs, reserve inventory and commit a hold. | AUTH_REQUIRED, STALE_OFFER, PRICE_CHANGED, SOLD_OUT, FLIGHT_UNAVAILABLE, KEY_REUSE, BUSY, INTERNAL_ERROR |
| PAY | Verify ownership, expiry and state. Approve and issue tickets or record decline. | AUTH_REQUIRED, NOT_FOUND, HOLD_EXPIRED, STATE_CONFLICT, FLIGHT_UNAVAILABLE, PAYMENT_DECLINED, KEY_REUSE, BUSY, INTERNAL_ERROR |
| LIST_BOOKINGS | Return up to one page of owned booking summaries with IDs, state and ticket codes. | AUTH_REQUIRED, BUSY, INTERNAL_ERROR |
| GET_TICKET | Check ownership and return complete ticket record. Client handles print. | AUTH_REQUIRED, NOT_FOUND, BUSY, INTERNAL_ERROR |
| CHANGE | Check ownership and replacement conditions. Swap inventory atomically. | AUTH_REQUIRED, NOT_FOUND, STATE_CONFLICT, STALE_OFFER, PRICE_CHANGED, SOLD_OUT, FLIGHT_UNAVAILABLE, KEY_REUSE, BUSY, INTERNAL_ERROR |
| CANCEL | Check ownership and state. Release seats once, void tickets and record refund if applicable. | AUTH_REQUIRED, NOT_FOUND, STATE_CONFLICT, KEY_REUSE, BUSY, INTERNAL_ERROR |
| GET_INBOX | Return only signed-in account events after afterId. | AUTH_REQUIRED, BUSY, INTERNAL_ERROR |

## Arrays and pagination

One successful SEARCH or LIST_OFFERS reply contains one page of offers in the offers array. An offer is an object with ID, itinerary, fare, cabin and available seats. All entries in that page travel inside one frame, even if TCP delivers the frame in pieces. No match returns offers=[] and nextCursor=null. A non-null nextCursor is an opaque, temporary string. Send it unchanged as LIST_OFFERS.data.cursor. LIST_BOOKINGS and GET_INBOX instead use a numeric afterId from their own list; a response contains one array and its nextAfterId.
