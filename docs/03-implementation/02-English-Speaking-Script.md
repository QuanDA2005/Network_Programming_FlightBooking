# ATB/1 speaking script

Quan presents slides 1–6. Van presents slides 7–11 and runs the demo.

## 1. How ATB/1 reads a message

Good morning. We are Duong Anh Quan and Dang Trong Van. Our project is an online flight booking system. We will show what the client and server actually send, how they find each field, and how we can see the same messages during the demo.

## 2. Contents

First we will show which program runs on each machine. Then we will follow the exact bytes of a request and see how Java reads the JSON. Next we will show search, booking and history. Finally, we will compare the original messages on the two consoles and say which parts are classroom simulations.

## 3. One TCP connection, two programs

The C terminal can run on one machine. It sends a request over a TCP socket and waits for the reply. Java can run on the second machine. It signs users in, handles flight searches, bookings, tickets and alerts, and uses PostgreSQL through JDBC. Clients get information through ATB/1 messages. TCP gives us the bytes in order, which is useful for making a length-prefixed frame. The ATB/1 format supplies the boundary between frames. Java stores the application snapshot in PostgreSQL, including bookings and retry results.

## 4. What the client actually sends

Read the first four bytes as one big-endian number. The bytes are zero, zero, zero, thirty-eight in hex. Hex thirty-eight equals fifty-six, so we read exactly fifty-six more bytes. A socket read can return just part of a frame, so the code keeps reading until the count is met. The frame is sixty bytes in total. Frame positions zero through three hold the header. Positions four through fifty-nine hold the UTF-8 JSON. The hex view shows every original byte. The JSON line shows how the same body reads as text. The header counts the body only.

## 5. How those bytes become the field v

Hex is how we display the bytes. For example, the socket carries the one byte whose bits are zero one one one one zero one one. We write those bits as seven B in hex. Its first bit is zero, so UTF-8 uses the byte value directly as the Unicode code point U plus zero zero seven B. That code point means open brace. UTF-8 also turns byte seventy-six in hex into v. At this point the parser sees characters. An opening brace opens the object. The first quote starts a name, v is the name text, and the second quote ends the name. The colon starts its value. The digit one is read as a number and the comma ends the pair. The parser uses the punctuation to find the field. Changing the field order changes these byte positions. The letter ễ in Nguyễn uses E1 BB 85, three bytes for one character.

## 6. How each side knows what to read

The request has v, id, op and data. The integer v is the protocol version. The current programs support version one. If both sides always agreed on one format, we could design a protocol without this field. We keep it because the server can distinguish versions. For example, a version of two gets UNSUPPORTED_VERSION. The integer id links one reply to one request. The op string selects a command. Java reads the ticket code under data for GET_TICKET. The reply echoes the id. The Boolean ok tells C whether the command succeeded, and the root code is a result such as OK or NOT_FOUND. On GET_TICKET success, data.code gives the ticket identifier. In this compact JSON, version plus its following comma costs six bytes per message. The one-way search frame has one hundred and thirty-two bytes. At one megabit per second, the frame bytes alone take about one millisecond to put on the link. Real response time also includes network delay and server work.

## 7. SEARCH shows how types are checked

C sends from, to, departDate, an optional returnDate, pax, cabin and sort. Pax means number of passengers. In the valid request, one is a JSON number. Putting quotes around it adds two bytes. Jackson can still read the JSON, but Java expects an integer from one to six for SEARCH, so Java sends BAD_REQUEST with the same request id. A successful reply holds an offers array. Each offer gives an offer ID, total price in VND, cabin, seats available and an itinerary. C uses the price and flight times to compare results. If nextCursor is a string, C can send it as cursor in LIST_OFFERS. Null means that there is no next page.

## 8. From holding seats to getting a ticket

The client signs in before booking. It first uses the offerId from SEARCH. HOLD sends the offerId, a passenger list and a client-generated key. Each passenger is an object with a fullName. Java makes a HELD booking and returns its ID, price and expiry time. PAY sends the booking ID, payment method, demo scenario and its own key. An approved payment before expiry moves the booking to CONFIRMED and returns one code per passenger. If the reply is lost, sign in again and retry the same pending data and key using menu fourteen. Java can return the saved outcome with the new request id. GET_TICKET asks for a code and returns the ticket with passenger and itinerary details. C can export it for printing. CHANGE keeps an eligible booking confirmed on the new itinerary. CANCEL changes its state to cancelled and voids its issued tickets. Java checks ownership using the signed-in account.

## 9. Where afterId appears in booking history

Menu seven asks Last seen ID. Press Enter for zero on the first page. C sends afterId inside data. The id at the root is the request number, so the reply echoes it. In the clean lab, demo_a has booking IDs one, two and three. Java scans the signed-in account’s rows in the stored order. Bookings are appended with increasing IDs, so the normal display is oldest created first. Java only adds booking IDs greater than afterId, up to twenty rows. The reply gives three rows and nextAfterId three. To ask for the next page, choose menu seven again and type three. With no newer booking, the array is empty and nextAfterId stays three. If you type one in a clean lab, you get bookings two and three. GET_INBOX uses the same idea with notification IDs. This field helps the client continue through a list. It does not match requests to replies.

## 10. Compare the original messages live

Start 4-Start-Lab.cmd on the Java machine and wait for Database: PostgreSQL. On the other machine, start 5-Open-Lab-Client.cmd with the Java machine’s LAN address and port 5051. Use the classroom account demo_a. Choose menu eight and enter T-1-1. Point to C TX and Java RX for the request, and Java TX and C RX for the reply. Each trace prints the header in hex and the original JSON bytes from the buffer. It prints just before writing and as soon as the full frame arrives, before parsing. Use demo passwords because the login trace contains the password. Next open My Bookings and press Enter for zero, then repeat with afterId three on a fresh lab. If there is time, try PAY for booking three to show HOLD_EXPIRED.

## 11. What runs in the current build

The live build connects C and Java over TCP with ATB/1 and stores state in PostgreSQL. It implements account registration and login, search and comparison, booking, ticket details and export, changes and cancellation. It also has an inbox that receives ticket codes and flight updates for delays, schedule changes and cancellations. In this build payment and refunds are simulated, and delivery is through the in-app inbox. Real payments and external email or SMS delivery would require integrations beyond what we can show today.

## Demo prompts

- Start with a clean lab for the booking IDs shown in the deck. Use `demo_a` / `DemoPass123!`.
- The exact request on slide 4 uses ID 7. A live request can have a different ID, and the length can change if that number has more digits.
- For the two exact SEARCH examples, use the same compact fields and omit `returnDate`. Treat them as separate examples or advance the ID when sending both on one connection.
- Optional follow-up on booking retry. A request ID matches one reply. The write key survives reconnects and identifies a retried operation. `afterId` is a list position.
