# Round 3 · Speaking script

Quan presents slides 1–6. Van presents slides 7–12. Use the demo after slide 12 if there is time.

## 1. How ATB/1 reads a message

Good morning. We are Duong Anh Quan and Dang Trong Van. Our project is an online flight ticket booking system. Last time we showed the fields we send. Today we will show how the two programs find those fields inside a message and decide what to do with them.

## 2. The booking workflow

A traveler uses the C program to search, compare, hold seats, pay and open a ticket. The client runs on one machine and Java on another. We use TCP because it gives us bytes in order. C sends one request and waits for a reply. Java checks the login, seats and tickets. SQLite is part of the full system design. Today we focus on what goes across the connection.

## 3. TCP carries bytes, ATB/1 marks the message

The client makes the JSON text and turns it into UTF-8 bytes. This body has exactly 57 bytes. The client writes the number 57 as four raw bytes, with the biggest byte first. This is the hex value shown here. The number counts only the JSON. The Java program reads four bytes and checks that the length is between 1 and 65,536. Then it loops until it has read the whole body. TCP can split one message between reads or leave the next message ready in the stream. The length tells us where the current message ends. The JSON travels as bytes in the socket. No JSON file is sent.

## 4. JSON gives each field a name

The body is one JSON object. The quotes mark a name or a string value. A colon links a name to its value. A comma separates fields at the same level. The parser handles quotes and commas inside a string, so we use a JSON library. Java asks for a field by name. The JSON can put data first and v last, and the result is the same. Brackets make an ordered list. In our protocol, the ticket code list contains strings. JSON also has numbers, true and false, and null. The number seven and the string seven are different types. Null is useful for nextCursor when there is no next page.

## 5. Request fields tell Java what to read

The outer object has four fields. Version chooses the rules to read this message. ID links the reply to the request on this socket. C creates the ID and Java copies it. Op is a string, such as GET_TICKET. Java uses it to select the handler and the data rules. Data is the object with the command inputs. We keep these names so both languages can follow the same contract. Java reads by name, not by where the character happens to be in the string.

## 6. A command decides which data is valid

A schema lists the fields a command expects and their types. GET_TICKET expects a string named code inside data. Once it has that string, Java looks up the ticket and checks the owner. HOLD expects a list of passenger objects. Each object has a fullName string. PAY expects bookingId as a number. If C sends it in quotes, the JSON parser can read it, but the PAY handler rejects the type before it runs the payment. We also check required fields, extra fields, limits and allowed choices. JSON gives us the values. The ATB/1 rules say what those values mean.

## 7. C knows which reply it is reading

This is a complete error reply. It has five fields. Version is one. ID is seven, the same number C sent. OK is false. Code is NOT_FOUND. Data is empty for this error. C remembers both ID seven and the original command GET_TICKET. That is how it knows which success fields to check even though the reply has no op. Code in the outer object gives the outcome. Code inside data in a successful ticket reply gives the ticket number. They are two separate places in the JSON tree.

## 8. One search reply can carry many offers

Each SEARCH reply contains a page of offers inside one array. A flight offer has an ID, an itinerary, a price, a cabin and available seats. The itinerary is also an array. Each item gives one flight segment with its airline, airports, times and status. C reads each object in the array and displays it. If there is another page, Java gives a nextCursor string. C sends it back as cursor in LIST_OFFERS. Null means there is no more data. The square brackets beside offers on the slide just tell us it is a list. The field name in JSON is offers.

## 9. Check the message before changing data

We check the frame first, then the JSON, then the fields, then the business rules. A bad length or broken JSON makes us close and log the reason. We also close for duplicate names or an ID we cannot use. If the message has a usable ID, a wrong command field gives BAD_REQUEST. An unknown command gives UNKNOWN_OP. An unsupported version gets an error reply and then the socket closes. If the data is valid, the handler checks login, ownership and the booking state. Java logs the receive and send steps without recording passwords or passenger names.

## 10. PAY can recover a lost reply

This keeps our Round 2 payment rule. The user first sends PAY with booking ID 42 and a key, shown here as K. The key is created by C and identifies this payment attempt. If Java saves the payment but the socket drops before the reply arrives, C signs in again and sends the same data and key with a new request ID. Java looks up the result by account, command and key. It compares the typed values with the saved values. If they agree, it returns the old code and ticket data with the new request ID. If the data differs, it returns KEY_REUSE. In the full design we save the payment and the replay result in the same database transaction.

## 11. What existing protocols helped us choose

We checked the TCP and JSON standards to understand the two layers. JSON-RPC matches a reply with a request ID. Microsoft’s Language Server Protocol uses a text length header before JSON. We use a small binary length header and our own booking fields. The paper by Birrell and Nelson and Stripe’s API both explain why a system needs to identify a repeated call. For ATB/1, the ID matches one reply and the key lets us recover a write attempt.

## 12. Run the message checks

The C demo makes a real TCP connection and sends LOGIN and HOLD. It writes the frame in parts and sends the names in a different order. Java still finds the fields and reads the Vietnamese name. Our checker also sends bad types, a wrong version, invalid UTF-8 and duplicate names. Finally it starts a payment, drops the reply, signs in again and asks for the same attempt. This small demo stores its result in memory and runs on one computer. The main system design still places C and Java on two machines.
