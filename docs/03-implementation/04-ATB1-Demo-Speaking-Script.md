# ATB/1 Live Demo — Speaking Script

For the 11-slide deck `03-ATB1-Demo-Checklist-Revised.pptx`. Use `DEMO-CHECKLIST.md` for the values and menu steps. Italic lines are cues for the presenters.

## Slide 1 — Online Flight Ticket Booking System

Good morning. We are Duong Anh Quan and Dang Trong Van. Our topic is Project 7, the Online Flight Ticket Booking System, for Network Programming. Today we will show how our client and server communicate using our own protocol, ATB/1. Then we will run the booking system and compare the messages on both terminals.

## Slide 2 — Contents

We will start with the request and reply. Then we will take one ticket request and show how the receiver reads the bytes and finds the first JSON field. After that, we will follow the live demo from account access and flight search to booking, ticket changes, flight alerts and reconnecting.

## Slide 3 — Request and reply structure

*Point to the top example, then the reply underneath.*

The client sends a request over TCP. The server reads it and sends back a reply. Both bodies are JSON objects. This request asks for ticket `T-1-1`. The version and request ID are integers. The operation and result codes are strings. The `data` field is an object in both directions.

- `v` is the protocol version. Both sides use version one in this demo. The server checks it before it runs the command.
- `id` is the request number. The server copies it into the reply so the client can match the two messages. Both messages here have ID seven.
- `op` is the command name. `GET_TICKET` tells the server to look for a ticket code inside `data`.
- `data` holds the fields for that command. In this request, `data.code` is the ticket code.
- `ok` in the reply is a Boolean. It tells the client whether the request succeeded.
- `code` at the top of the reply names the result. Here it is `NOT_FOUND`, so `ok` is false and `data` is an empty object.

In the terminal, TX means transmit and RX means receive. Client TX matches server RX for the request. Server TX matches client RX for the reply. TX prints the original frame just before sending. RX prints it as soon as the whole frame arrives, before the program parses it.

## Slide 4 — From bytes to the first JSON field

*Point to the header, then follow the three aligned rows from left to right.*

TCP gives us a stream of bytes. Our first four bytes tell the receiver how many more to read for this message. Here the header is `00 00 00 38`. We read that as a big-endian number. Hex `38` is 56 in decimal, so the server reads 56 body bytes. That makes 60 bytes in all, including the four-byte header.

The body starts at offset four because we count from zero. The first byte is `7B` in hex. The socket carries the bits `01111011`. The first bit is zero, so UTF-8 reads it as a single-byte character using the byte’s value. That gives `U+007B`, the opening brace. The next bytes, `22 76 22 3A 31 2C`, give us a quote, the letter `v`, another quote, a colon, the digit one and a comma.

Now the JSON parser reads those characters. The opening brace starts an object. The two quotes tell it that `v` is the field name. The colon starts the value, and the digit becomes the number one. The comma ends that pair and moves the parser to the next field. These byte positions belong to this example. If the field moves, the parser can still find it by its name and the JSON syntax.

## Slide 5 — Check access, register and log in

First, we try to read the booking list as a guest. The request has `afterId` in `data`. The server checks the session first, so the reply has `AUTH_REQUIRED` at the top and an empty `data` object.

For `REGISTER`, the client sends a `username` and a `password`. If registration succeeds, the server sends back `accountId`. The server saves the new account in PostgreSQL with a salt and password hash. Registration leaves this socket signed out.

For `LOGIN`, the client sends `username` and `password`. The server checks the password and returns `accountId`. It also remembers that account ID in RAM for this connection. For example, if this connection belongs to account 1, the server uses account 1 when the client asks for bookings. The login ends when the connection closes, so the client signs in again after reconnecting.

## Slide 6 — Search, compare and read the next page

Now we search for flights. These are the fields inside the `SEARCH` request.

- `from` is the departure airport.
- `to` is the destination airport.
- `departDate` is the date of the outward flight.
- `returnDate` is the date of the return flight. The question mark on the slide means we can omit it for a one-way search.
- `pax` is the number of passengers.
- `cabin` is the seat class.
- `sort` chooses the order, for example by price or departure time.

The reply has `offers`, an array of results, and `nextCursor`, the code for the next page. Square brackets indicate an array. Each offer has:

- `offerId`, which we can use later to hold seats for this offer.
- `totalVnd`, the total price in Vietnamese dong.
- `cabin`, the seat class for the offer.
- `availablePax`, the number of available seats.
- `itinerary`, the list of flight segments, with the airline and flight times.

the server uses the flights and bookings it already loaded. For the next page, the client sends `LIST_OFFERS` and puts the last reply’s `nextCursor` into `data.cursor`. The reply again contains `offers` and `nextCursor`. If `nextCursor` is null, we have reached the last page.

## Slide 7 — Hold seats, pay and receive ticket codes

We choose an offer and send `HOLD` to reserve the seats for a short time.

- `offerId` tells the server which offer we chose.
- `passengers` is an array. Each item has one `fullName`.
- `key` comes from the client. If a reply is lost, the client can retry the same write with the same key, and the server can return a result it already saved.

the server saves the hold and replies with `bookingId`, `totalVnd`, `expiresAt` and `status`. The booking ID identifies this reservation. The other fields give the price, the time when the hold ends and its current state.

For `PAY`, the client sends `bookingId`, the mock payment `method`, the `scenario` for approval or decline, and a key for this payment request. On approval, the server returns `bookingId`, `status` and `ticketCodes`. The booking becomes confirmed and each passenger gets one ticket code. The server saves the payment result and adds a `TICKET_ISSUED` event to the inbox. This is a simulated payment.

To read the inbox, the client sends `GET_INBOX` with `afterId`. The reply has `items`, the events we received, and `nextAfterId`, the position to use next time.

## Slide 8 — Check the last seat and ticket ownership

Here both clients want the last seat. Each client uses the `offerId` from its own search and sends `HOLD` with `passengers` and `key`. The server checks availability again. The first successful request gets a `bookingId` and the hold details. By the time the other request is checked, there is no seat left. Its reply has `SOLD_OUT` and empty `data`.

If we search again, the flight can still appear with its price. It has `availablePax` equal to zero. The search reply still uses `offers` and `nextCursor`.

We also test ticket ownership. The second account sends `GET_TICKET` with a ticket `code` owned by the first account. The server checks the signed-in owner and returns `NOT_FOUND` with empty `data`.

## Slide 9 — View, print, change and cancel tickets

For `LIST_BOOKINGS`, the client sends `afterId`. This is the last booking ID we have seen. Zero starts the list from the beginning. The server returns `bookings` with IDs greater than that value, in creation order, and `nextAfterId`. The next request can use that value as its new `afterId`.

For `GET_TICKET`, the client sends the ticket `code`. Here is what comes back inside `data`.

- `code` is the ticket code.
- `bookingId` links it to the booking.
- `passenger` holds the passenger information.
- `cabin` is the seat class.
- `status` tells us if the ticket is active or void.
- `totalVnd` is the booking total in Vietnamese dong.
- `currency` says which currency the amount uses.
- `issuedAt` is when the ticket was issued.
- `itinerary` lists the flight segments with the airports and flight times.

the client can export these details to a local file for printing.

For `CHANGE`, the client sends `bookingId`, the replacement `offerId`, and `key`. If the change is allowed, the server returns `bookingId`, `status`, `ticketCodes` and the updated `itinerary`. The ticket code stays the same.

For `CANCEL`, the client sends `bookingId` and `key`. The server returns `bookingId`, `status` and `refundVnd`, which is the simulated refund amount. If we open the cancelled ticket again, its status is `VOID`. The server saves the updated booking after either action succeeds.

## Slide 10 — Read flight alerts from the inbox

When the operator updates a flight on the server, the server saves the change and an inbox event for affected users. We can show a delay, a schedule change or a flight cancellation. We then read the events as the signed-in user.

the client sends `GET_INBOX` with `afterId`. In this command, it means the last **event** ID we have seen. The server returns `items`, the list of events, and `nextAfterId`, the last event position in the reply. Each item has four fields.

- `id` identifies the event.
- `type` tells us whether it is `DELAY`, `SCHEDULE_CHANGED` or `FLIGHT_CANCELLED`.
- `createdAt` is when the server created the event.
- `data` gives the flight details. A delay or schedule change includes the old and new times.

When we check again, we use the inbox’s `nextAfterId` to get only events after that point. The inbox request reads existing events. The update on the server is what writes them to PostgreSQL.

## Slide 11 — Reconnect and check saved data

Reconnect opens a new TCP socket. This action has no JSON body. The client uses `LOGIN` on the new socket, sends the username and password, and receives the account ID. Then the client can send `GET_TICKET` with the same ticket code and read the saved status again.

When the server starts with the same database, it asks PostgreSQL for the saved snapshot through JDBC. That snapshot holds accounts, flights, bookings, ticket codes and inbox events. The server uses the loaded data to answer the client. When a booking changes, the server saves the updated snapshot and PostgreSQL reports the result of that SQL write. So even after the server restarts and the client signs in again, we can still see that the cancelled ticket is void.

That is the end of our demo. Thank you. We are ready for your questions.
