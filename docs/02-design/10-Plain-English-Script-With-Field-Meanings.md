# Round 2 · Plain-English speaking script

Quan presents slides 1–6. Van presents slides 7–13. Read the main paragraphs during the talk. The error lines under slides 6–10 cover every code on those slides. Use slides 14–15 for the common error rules and follow-up questions.

## 1. Online Flight Ticket Booking

Good morning. We are Duong Anh Quan and Dang Trong Van. We are designing a flight booking application for the Network Programming course. Today we will show what the traveler can do and what our two programs send to each other.

## 2. Contents

First, we will explain the application and the two machines. Next, we will show how to read a message, then go through accounts, search, booking, ticket management and alerts. We will finish with states, message handling, and questions for the review. The last two slides explain how we deal with errors.

## 3. What the traveler can do

A traveler can register, sign in, and look for a one-way or return flight. They enter where they want to go, their dates, the number of travelers and the cabin. They can compare prices and times from different airlines in our sample data. They can hold seats and try a simulated payment by card or wallet. After payment, they get a ticket code for each passenger and can open the full ticket. Later, they can view, print, change or cancel the booking, and check for delays, schedule changes or flight cancellations.

## 4. Client–server architecture

Machine A runs the C client. It knows what the traveler enters and what Java sends back. It shows results and prints tickets. Machine B runs the Java server and SQLite. Java checks the requests and reads and writes the data. It also remembers who signed in on each connection.

We use one server because it can decide who gets the last seat. If every client kept its own seat count, the counts could disagree. We use TCP because it delivers bytes in order. We still need our own rules so C and Java can tell where each message ends and what it means. Those rules are ATB/1.

## 5. One protocol, different message types

### How we read a frame

TCP gives us a stream of bytes. One read may give us only part of a message. So we put a length before every JSON body. A frame is the length plus the body. In this example, the first four raw bytes are 00 00 00 39. The last byte is hexadecimal 39, which means 57 in decimal. We chose four bytes with the biggest byte first so both programs read the number in the same way. The number counts the 57 bytes of UTF-8 JSON after the header. It does not count the four header bytes. We count bytes because some characters take more than one byte.

The sender writes the header and then the body. The receiver keeps reading until it has all four header bytes. It checks that the length is between 1 and 65,536. Then it keeps reading until it has exactly that many body bytes. Now it can read the JSON. If another frame is already in the stream, the next read starts with that frame's header.

### What C sends and why

C sends v, id, op and data. v and id are whole numbers. op is a JSON string, for example GET_TICKET. Java uses op to pick the command and check its fields. data is a JSON object. For GET_TICKET, it has a ticket code. For LOGIN, it has a username and password. This lets us use one reader but different fields for each command.

### What Java sends and why

Java replies with v, id, ok, code and data. A normal request and reply both contain v and id.

- v means version. We send 1 because both programs use version 1 of the rules. C checks it on the reply and Java checks it on the request. If we removed v, the demo could still work if both programs always agreed on the version in advance. We keep it so a program can spot an incompatible version instead of trying to read it using the wrong rules.
- id is a number chosen by C. Java copies that same number into its reply. C uses it to check that the reply belongs to the request it is waiting for. We send one request at a time, so matching by order would also work on a healthy connection. We keep id to catch mismatches and to link receive and send log lines. It is not a booking ID or a payment retry key.
- ok is a Boolean, true or false. It answers a simple question: did the operation work? code is a string that says exactly what happened. When it works, ok is true and code is OK. When it fails, ok is false and code can be SOLD_OUT, for example. We keep both so C can test success first and then choose an action by code. We could use code alone if we agreed that only OK meant success.
- data holds the result when the command works. For a normal error, we send an empty object. C already has code and can show a clear message in its own language.

Java detects a problem when it checks the request or runs the command. If Java sees that all seats are gone, it sends ok false and code SOLD_OUT in the reply to C. C reads that code and offers another search. C can also detect problems on its side, such as a wrong reply ID or no reply before the deadline. In that case, C closes the connection and handles the problem locally. It does not send an error reply back to Java.

## 6. Account: register, sign in and out

When the socket opens, we start as Guest. REGISTER sends a username and password. Java checks the fields and creates the account. It sends back accountId, but the connection stays Guest. LOGIN sends the username and password again. If they match, Java returns accountId and links the account to that socket. Later requests use this link, so C does not need to send the account ID again. LOGOUT sends an empty object. Java clears the link and returns an empty object with OK. If the socket closes, the login ends too. Van will now explain search and booking.

- **USER_EXISTS** — The name is already in use. C asks for another name or offers sign-in.
- **INVALID_CREDENTIALS** — Java cannot match the username and password. C stays on the sign-in screen.
- **STATE_CONFLICT** — REGISTER or LOGIN arrived while the socket was already signed in. C uses the current session or signs out first.
- **AUTH_REQUIRED** — A guest tried to log out. C shows that there is no active login. For protected actions on later slides, C offers sign-in.
- **BUSY** — The database did not become available in time. C can wait briefly and retry a limited number of times.
- **INTERNAL_ERROR** — A read failed or Java knows the write did not commit. C shows a general error and does not keep retrying automatically.

### Data fields · quick reference

**REGISTER · C sends**

- `username` — The account name typed by the user. Java checks it for registration or sign-in.
- `password` — The password typed by the user. Java uses it to create or verify the account.

**REGISTER · Java returns on success**

- `accountId` — The number Java uses to identify the account. After LOGIN, Java remembers the account on this socket.

**LOGIN · C sends**

- `username` — The account name typed by the user. Java checks it for registration or sign-in.
- `password` — The password typed by the user. Java uses it to create or verify the account.

**LOGIN · Java returns on success**

- `accountId` — The number Java uses to identify the account. After LOGIN, Java remembers the account on this socket.

**LOGOUT · C sends**

- Empty object `{}` — This command needs no fields, or this reply has no extra result data.

**LOGOUT · Java returns on success**

- Empty object `{}` — This command needs no fields, or this reply has no extra result data.

## 7. Find and compare flights

SEARCH sends the airport codes, departure date, optional return date, number of passengers, cabin and sort choice. Java checks the fields, finds matching flights and sends offers and nextCursor. An offer has an ID, flight details, total price and seat count. C uses this data to compare airlines by price or departure time. It saves the chosen offerId for HOLD.

The brackets in offers[] mean a list. Java sends the whole page as one JSON reply, not one message per flight. An empty list with OK means nothing matched. If more results exist, Java gives C a nextCursor string. C sends the same string as cursor in LIST_OFFERS, so Java knows which page to return. A null nextCursor means stop. We use pages so one reply stays small even when many flights match.

- **STALE_OFFER** — The cursor is no longer valid for that connection. C starts a fresh SEARCH.
- **BUSY / INTERNAL_ERROR** — Wait and retry a limited number of times for BUSY. Show a general failure for INTERNAL_ERROR.

**What is in offers[]?** Each offer has offerId, itinerary[], totalVnd, cabin and availablePax. The itinerary has one segment for a one-way trip or two for a return trip. Each segment has flightId, airline, flightNumber, from, to, departAt, arriveAt and flightStatus. Java sends the whole page in one reply. If Java returns nextCursor=P-2, C sends cursor=P-2 in LIST_OFFERS. A null nextCursor means there is no next page.

### Data fields · quick reference

**SEARCH · C sends**

- `from` — The departure airport code, such as HAN.
- `to` — The arrival airport code, such as SGN.
- `departDate` — The local date of the outbound flight.
- `returnDate` (optional) — The local date of the return flight. Leave it out for a one-way trip.
- `pax` — The number of passengers. Java uses it to check how many seats are needed.
- `cabin` — The seat class, such as ECONOMY or BUSINESS.
- `sort` — The order for the results, by price or departure time.

**SEARCH · Java returns on success**

- `offers` — One page of flight options. Each option has an ID, itinerary, price, cabin and available seats.
- `nextCursor` — A string Java gives C for the next page. Null means there is no next page.

**LIST_OFFERS · C sends**

- `cursor` — The previous nextCursor sent back unchanged so Java can find the next page.

**LIST_OFFERS · Java returns on success**

- `offers` — One page of flight options. Each option has an ID, itinerary, price, cabin and available seats.
- `nextCursor` — A string Java gives C for the next page. Null means there is no next page.

## 8. Book and pay

HOLD sends the offerId from SEARCH, the list of passenger names and a key for this attempt. Java checks the latest price and seats. We check again because another traveler may have booked since the search. If the hold works, Java returns bookingId, totalVnd, expiresAt and status HELD. The booking ID points to this reservation. The expiry tells C how long it has to pay.

PAY sends that bookingId, the mock card or wallet method, an approve or decline test choice, and a new key for this payment attempt. Java checks who owns the booking and whether the hold is still valid. On approval it returns bookingId, status CONFIRMED and ticketCodes, one per passenger. We use a key so a lost reply can be recovered without paying twice. For the same attempt, C resends the same data and key. A new payment attempt gets a new key.

- **AUTH_REQUIRED** — The connection is a guest. Sign in before trying again.
- **STALE_OFFER / PRICE_CHANGED / SOLD_OUT / FLIGHT_UNAVAILABLE** — The offer expired, the price changed, there are too few seats, or a flight is no longer usable. C asks the traveler to search or choose again.
- **NOT_FOUND** — The booking is missing or belongs to someone else. C refreshes the user's bookings.
- **HOLD_EXPIRED** — Java checks its clock and sees that the hold expired. C asks the user to hold again.
- **STATE_CONFLICT** — The booking is in a state that does not allow payment, for example it is already cancelled. C refreshes the booking.
- **PAYMENT_DECLINED** — The mock payment was declined. C shows the decline. If there is still time, the user can try again with a new key.
- **KEY_REUSE** — Java has already stored this key with different data. C uses the original data to recover that attempt or makes a new key for a new action.
- **BUSY / INTERNAL_ERROR** — Retry BUSY with a short wait and the same key. Show a general error for INTERNAL_ERROR.

**What is in passengers[] and ticketCodes[]?** Each passengers entry is an object with one field, fullName. C sends all the names in the same HOLD request. Each ticketCodes entry is a string such as T-8K2F. Java sends one code per passenger in the same PAY reply.

### Data fields · quick reference

**HOLD · C sends**

- `offerId` — The ID from SEARCH. Java uses it to look up the selected flight option and recheck the fare and seats.
- `passengers` — A list of passenger objects. Each has fullName so Java knows who should get each ticket.
- `key` — A string C creates for one write attempt. If the reply is lost, C sends the same data and key so Java can find the saved result.

**HOLD · Java returns on success**

- `bookingId` — The reservation number returned by HOLD or LIST_BOOKINGS. Java uses it to find the booking.
- `totalVnd` — The total price of the booking in Vietnamese dong.
- `expiresAt` — The time when the hold runs out. After that, the seats can be released.
- `status` — The current state. The meaning depends on the reply, for example HELD for a booking or ACTIVE for a ticket.

**PAY · C sends**

- `bookingId` — The reservation number returned by HOLD or LIST_BOOKINGS. Java uses it to find the booking.
- `method` — The simulated way to pay, MOCK_CARD or MOCK_WALLET.
- `scenario` — The test choice, APPROVE or DECLINE. It tells the mock payment system which result to produce.
- `key` — A string C creates for one write attempt. If the reply is lost, C sends the same data and key so Java can find the saved result.

**PAY · Java returns on success**

- `bookingId` — The reservation number returned by HOLD or LIST_BOOKINGS. Java uses it to find the booking.
- `status` — The current state. The meaning depends on the reply, for example HELD for a booking or ACTIVE for a ticket.
- `ticketCodes` — A list of ticket code strings, one per passenger after approval. C can use a code to fetch the full ticket.

### What happens if the PAY reply is missing?

C cannot tell whether Java received PAY or saved the payment. C signs in again, chooses a request ID for the new connection and sends the same PAY data with the same key. Java looks for a saved result using the signed-in account, PAY and the key.

- If Java never got the full request, there is no saved result. Java checks the hold and runs PAY if it is still valid. If the hold expired, Java replies HOLD_EXPIRED.
- If Java saved the payment but the reply was lost, Java compares the new PAY data with the data saved for that key. If they match, it returns the saved result and the same ticket codes. It does not pay again.
- If the key is already saved with different PAY data, Java replies KEY_REUSE.

Java saves the payment, the tickets and the retry result together. The retry checks for a saved outcome, not just whether the old request reached the server.

## 9. Manage tickets

LIST_BOOKINGS is the command for the My Bookings screen. We need it because a new C program does not remember the user's earlier purchases. It sends afterId to continue after the last booking it showed, or starts at zero. Java uses the account on the socket and returns bookings and nextAfterId. A booking summary gives C the booking ID, status, flight details and any ticket codes. From that list, C knows what it can open, change or cancel.

GET_TICKET sends one ticket code. Java checks that it belongs to the signed-in account. It returns the code, booking ID, passenger, itinerary, cabin, ticket status, booking total, currency and issue time. C displays or prints that data locally. Printing needs no separate request.

CHANGE sends the booking ID, the replacement offer ID from a new search and a key. Java checks that the change is allowed, the total stays the same and the replacement seats are available. It returns the booking ID, status, ticket codes and updated itinerary. If the change fails, the old booking stays in place.

CANCEL sends the booking ID and a key. Java checks who owns the booking and whether it can be cancelled. It releases the seats and makes issued tickets void. The reply has bookingId, status CANCELLED and refundVnd. A cancelled hold has no refund.

- **AUTH_REQUIRED / NOT_FOUND** — Sign in if needed. If the booking or ticket is missing or not yours, refresh My Bookings.
- **STATE_CONFLICT** — The current state blocks the change or cancellation. Refresh the booking.
- **STALE_OFFER / PRICE_CHANGED / SOLD_OUT / FLIGHT_UNAVAILABLE** — The replacement offer expired, has a different price, has too few seats or includes an unusable flight. Choose another offer. Keep the old booking.
- **KEY_REUSE / BUSY / INTERNAL_ERROR** — Keep the original input for an old key. For BUSY, wait and try a limited number of times using the same key for a write. For INTERNAL_ERROR, show a general failure.

**What is in bookings[], itinerary[] and ticketCodes[]?** Each booking summary has bookingId, status, ticketCodes[], expiresAt, totalVnd, cabin and itinerary[]. The codes are strings. The list is empty before tickets are issued. Each itinerary segment has flightId, airline, flightNumber, from, to, departAt, arriveAt and flightStatus. In GET_TICKET, passenger is one object with fullName. C uses the same segment structure when it reads the updated itinerary from CHANGE.

### Data fields · quick reference

**LIST_BOOKINGS · C sends**

- `afterId` (optional) — The last record ID C has processed in this list. Leave it out to start from the beginning.

**LIST_BOOKINGS · Java returns on success**

- `bookings` — A page of the signed-in account’s booking summaries. C uses it to find booking IDs and ticket codes.
- `nextAfterId` — The position returned by Java. It is the last record ID returned, or the input position if the page was empty.

**GET_TICKET · C sends**

- `code` — The electronic ticket code. GET_TICKET uses it to find one passenger’s ticket. This field inside data is separate from the result code in the reply header.

**GET_TICKET · Java returns on success**

- `code` — The electronic ticket code. GET_TICKET uses it to find one passenger’s ticket. This field inside data is separate from the result code in the reply header.
- `bookingId` — The reservation number returned by HOLD or LIST_BOOKINGS. Java uses it to find the booking.
- `passenger` — The passenger object for this ticket. It contains fullName.
- `itinerary` — The list of flight segments, including airports, times and flight status.
- `cabin` — The seat class, such as ECONOMY or BUSINESS.
- `status` — The current state. The meaning depends on the reply, for example HELD for a booking or ACTIVE for a ticket.
- `totalVnd` — The total price of the booking in Vietnamese dong.
- `currency` — The money unit used for the price, VND.
- `issuedAt` — The date and time when Java issued the ticket.

**CHANGE · C sends**

- `bookingId` — The reservation number returned by HOLD or LIST_BOOKINGS. Java uses it to find the booking.
- `offerId` — The ID from SEARCH. Java uses it to look up the selected flight option and recheck the fare and seats.
- `key` — A string C creates for one write attempt. If the reply is lost, C sends the same data and key so Java can find the saved result.

**CHANGE · Java returns on success**

- `bookingId` — The reservation number returned by HOLD or LIST_BOOKINGS. Java uses it to find the booking.
- `status` — The current state. The meaning depends on the reply, for example HELD for a booking or ACTIVE for a ticket.
- `ticketCodes` — A list of ticket code strings, one per passenger after approval. C can use a code to fetch the full ticket.
- `itinerary` — The list of flight segments, including airports, times and flight status.

**CANCEL · C sends**

- `bookingId` — The reservation number returned by HOLD or LIST_BOOKINGS. Java uses it to find the booking.
- `key` — A string C creates for one write attempt. If the reply is lost, C sends the same data and key so Java can find the saved result.

**CANCEL · Java returns on success**

- `bookingId` — The reservation number returned by HOLD or LIST_BOOKINGS. Java uses it to find the booking.
- `status` — The current state. The meaning depends on the reply, for example HELD for a booking or ACTIVE for a ticket.
- `refundVnd` — The simulated amount refunded in VND. It is zero when cancelling an unpaid hold.

## 10. Ticket delivery and flight alerts

We store alerts on Java so they are still there if the client was offline. GET_INBOX sends afterId, the last inbox item C processed. Java reads only this account's inbox and sends items and nextAfterId. Each item has an ID, a type, a creation time and data. The ID lets C remember where to continue. The type tells C how to read data.

A TICKET_ISSUED item contains the booking ID and ticket codes. A DELAY or SCHEDULE_CHANGED item has the flight ID and number, plus the old and new departure and arrival times. A FLIGHT_CANCELLED item has the flight ID, number and departure time. C uses the code from the ticket item with GET_TICKET to show the full record. The inbox is our proposed simulated delivery channel. We need to check if it counts for the email or SMS requirement.

- **AUTH_REQUIRED** — Sign in to read your own inbox.
- **BUSY / INTERNAL_ERROR** — Retry BUSY a limited number of times. Show a general error for INTERNAL_ERROR.

**What is in items[]?** Each inbox entry has id, type, createdAt and data. For TICKET_ISSUED, data has bookingId and ticketCodes[], a list of code strings. For DELAY or SCHEDULE_CHANGED, data has flightId, flightNumber, oldDepartAt, oldArriveAt, newDepartAt and newArriveAt. For FLIGHT_CANCELLED, data has flightId, flightNumber and departAt. One reply carries the page of items. C reads type to know which fields to expect.

### Data fields · quick reference

**GET_INBOX · C sends**

- `afterId` (optional) — The last record ID C has processed in this list. Leave it out to start from the beginning.

**GET_INBOX · Java returns on success**

- `items` — A page of inbox entries. Each has an ID, event type, creation time and event details.
- `nextAfterId` — The position returned by Java. It is the last record ID returned, or the input position if the page was empty.

## 11. Session and booking states

We need two sets of states because the connection and the booking have different lifetimes. A TCP connection moves from Disconnected to Guest. LOGIN moves it to Signed in and LOGOUT takes it back to Guest. Closing the socket ends that login.

A successful HOLD creates a Held booking. An approved PAY changes it to Confirmed. A decline leaves it Held. When the time runs out, it becomes Expired and Java releases the seats. Cancellation changes it to Cancelled. An eligible change updates a Confirmed booking and keeps it Confirmed. The booking stays in the database when the socket closes, so the traveler can sign in and find it again.

## 12. How Java processes every command

RX means receive. On the Java server, it means a message came in from C. TX means transmit. On Java, it means the server sent a reply to C. We log both so we can follow one exchange using its request ID. These are records on the server. They do not go into the request or reply. We leave passwords and passenger details out of the logs.

Every command goes through the same first steps. Java reads the frame, checks the version and ID, reads op and picks the matching handler. It checks the fields and the session. The handler then does work specific to the command. LOGIN checks credentials. SEARCH finds flights. HOLD checks price and seats. CANCEL checks ownership and state before releasing seats. When a write works, Java saves the change before sending OK. If it detects an error it can report, it sends a reply with the same ID and an error code. If it cannot read the frame or JSON, it logs the reason and closes the socket.

## 13. Demo plan and questions

For the final demo we plan to use two machines. We will sign in, compare flights, hold seats, simulate payment and view the ticket. Then we will show printing, change or cancellation, and a flight alert. We will show the RX and TX lines on Java. We will also let two clients ask for the last seat. One should hold it, and the other should get SOLD_OUT.

For this review, can we use sample flights and simulated card or wallet payments? Can our inbox count as simulated email or SMS delivery? Is a same-price change enough for this project?

## 14. When Java replies and when it closes

If Java can read the request and its ID, it can usually tell C what went wrong. BAD_REQUEST means the message shape, the fields or the order of IDs was wrong. For example, Java returns this code if SEARCH contains an invalid date. C fixes the request and uses a fresh ID. UNKNOWN_OP means Java does not know the command. C uses a supported command or reports that the two programs do not agree.

UNSUPPORTED_VERSION means Java could read the ID but does not support that version. It sends a version 1 error with that ID, then closes. If the length is invalid, the frame ends early, the text or JSON cannot be read, or the ID cannot be used, Java logs the reason and closes without a reply. It cannot safely match a reply to a request. A normal error reply has v, id, ok false, the error in code, and data as an empty object.

## 15. What C does after an error

C uses the result code to choose the next step. It fixes bad input, offers sign-in for a guest, or refreshes a booking after a state conflict. An old offer, a changed price or a sold-out flight calls for a new search. An expired hold needs a new hold. A declined mock payment may be tried again before expiry with a new key. A temporary BUSY gets a short, limited retry.

A missing reply is different. C may not know if Java saved the change. C closes the old socket, reconnects and signs in. Then it sends the same write data and the same key with an ID for the new connection. Java can return the saved outcome if it already committed the write. This is why we use the key. It keeps a missing reply from turning into a second payment or a second seat hold.

