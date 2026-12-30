# ATB/1 · Diagrams for the design review

Copy one Mermaid block at a time into draw.io. Each diagram is also available as a separate .mmd file in **05-Mermaid-Diagrams.zip**. The arrows show operation-specific fields inside the common ATB/1 envelope. OK replies are shown without the envelope; errors use the reply envelope with ok=false and the named code.

| Slide | Diagram |
|---|---|
| 4 | Architecture |
| 5 | Frame reader |
| 6 | Account sequence |
| 7 | Search and compare |
| 8 | Hold and pay |
| 9 | Manage tickets |
| 10 | Ticket delivery and flight alerts |
| 11 | Session state and booking state |
| 12 | Message processing |

Keep the command tables as the quick lookup in the deck. Use a diagram on the corresponding slide or as a backup when explaining the order. The session and booking diagrams you drew previously still apply.

## 01 Architecture

```mermaid
flowchart LR
  subgraph A["Machine A"]
    UI["C menu and local print"] --> C["ATB/1 frame reader and writer"]
  end
  subgraph B["Machine B"]
    J["Java socket and command handlers"] --> DB[("SQLite")]
    J --> L["RX and TX log"]
  end
  C <-->|ATB/1 over TCP| J
```

## 02 Frame reader

```mermaid
flowchart LR
  A["Read exactly 4 bytes"] --> B{"Valid byte count?"}
  B -->|Yes| C["Read N bytes of UTF-8 JSON"]
  B -->|No| F["Log and close"]
  C --> D{"Readable message?"}
  D -->|Yes| E["Use op to select the request schema"]
  D -->|No| F
```

## 03 Account sequence

```mermaid
sequenceDiagram
  participant C as C client
  participant J as Java server
  Note over C,J: TCP connected, state Guest
  opt New user
    C->>J: REGISTER username, password
    J-->>C: OK accountId, or USER_EXISTS
  end
  C->>J: LOGIN username, password
  alt Valid credentials
    J-->>C: OK accountId
    Note over C,J: Socket is Signed in
    C->>J: LOGOUT empty data
    J-->>C: OK empty data, state Guest
  else Invalid credentials
    J-->>C: INVALID_CREDENTIALS, state Guest
  end
```

## 04 Search and compare

```mermaid
sequenceDiagram
  participant C as C client
  participant J as Java server
  C->>J: SEARCH from, to, departDate, optional returnDate, pax, cabin, sort
  alt Criteria valid
    J-->>C: OK offers and nextCursor
    Note over C: Show airlines, prices and times. Keep selected offerId
    opt More results
      C->>J: LIST_OFFERS cursor from previous reply
      J-->>C: OK offers and nextCursor, or STALE_OFFER
    end
  else Criteria invalid
    J-->>C: BAD_REQUEST
  end
```

## 05 Hold and pay

```mermaid
sequenceDiagram
  participant C as Signed-in C client
  participant J as Java server
  participant D as SQLite
  Note over C: offerId came from SEARCH
  C->>J: HOLD offerId, passengers, key
  J->>D: Recheck price and reserve all seats together
  alt Seats held
    J-->>C: OK bookingId, totalVnd, expiresAt, HELD
    C->>J: PAY bookingId, method, scenario, new key
    alt Approved before expiry
      J->>D: Commit payment, tickets, inbox event and retry result
      J-->>C: OK bookingId, CONFIRMED, ticketCodes
      Note over C: One code per passenger. GET_TICKET opens the full record
    else Decline or expiry
      J-->>C: PAYMENT_DECLINED or HOLD_EXPIRED
    end
  else No seats
    J-->>C: SOLD_OUT
  end
```

## 06 Manage tickets

```mermaid
sequenceDiagram
  participant C as Signed-in C client
  participant J as Java server
  C->>J: LIST_BOOKINGS optional afterId
  J-->>C: OK bookings and nextAfterId
  alt View or print
    C->>J: GET_TICKET code
    J-->>C: OK code, bookingId, passenger, itinerary, cabin, status, totalVnd, currency, issuedAt
    C->>C: Display or print locally
  else Change
    C->>J: CHANGE bookingId, replacement offerId, key
    J-->>C: OK bookingId, status, ticketCodes, itinerary, or SOLD_OUT
  else Cancel
    C->>J: CANCEL bookingId, key
    J-->>C: OK bookingId, CANCELLED, refundVnd, or STATE_CONFLICT
  end
```

## 07 Ticket delivery and flight alerts

```mermaid
sequenceDiagram
  participant C as Signed-in C client
  participant J as Java server
  participant D as SQLite inbox
  J->>D: Save TICKET_ISSUED after approved PAY
  J->>D: Save DELAY, SCHEDULE_CHANGED or FLIGHT_CANCELLED after a flight update
  C->>J: GET_INBOX optional afterId
  J->>D: Read only the signed-in account's items
  J-->>C: OK items and nextAfterId
  Note over C: Each item has id, type, createdAt and type-specific data
  opt Open the full ticket
    C->>J: GET_TICKET code from the ticket-issued item
    J-->>C: Full ticket details
  end
```

## 08 Session state

```mermaid
stateDiagram-v2
  [*] --> Disconnected
  Disconnected --> Guest: TCP connect
  Guest --> Guest: REGISTER or failed LOGIN
  Guest --> SignedIn: LOGIN OK
  SignedIn --> Guest: LOGOUT OK
  Guest --> Disconnected: EOF or timeout
  SignedIn --> Disconnected: EOF or timeout
```

## 09 Booking state

```mermaid
stateDiagram-v2
  [*] --> Held: HOLD OK
  Held --> Held: PAY declined
  Held --> Confirmed: PAY approved before expiry
  Held --> Expired: Hold deadline passes
  Held --> Cancelled: CANCEL OK
  Confirmed --> Confirmed: Eligible CHANGE OK
  Confirmed --> Cancelled: CANCEL OK
```

## 10 Message processing

```mermaid
flowchart LR
  A["Read frame and log RX"] --> B["Parse op and validate its fields"]
  B --> C["Check session, ownership and state"]
  C --> D["Process command and commit if needed"]
  D --> E["Reply with same id and log TX"]
  B -->|Invalid fields| F["BAD_REQUEST"]
  C -->|Not allowed| G["Return the operation's error"]
  F --> E
  G --> E
```

Inbox is the proposed simulated delivery channel. Ask the lecturer whether it satisfies the email/SMS requirement. The complete field schemas and JSON examples are in **03-ATB1-Message-Reference.md**.
