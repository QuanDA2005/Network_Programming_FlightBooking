# ATB/1 · Message flows

## How Java reads a request

```mermaid
flowchart LR
    ByteStream["TCP byte stream"] --> Length["Read 4 bytes and check N"]
    Length --> Decode["Read N bytes and decode UTF-8"]
    Decode --> Parse["Parse one JSON object"]
    Parse --> Header["Check v and id, read op"]
    Header --> Validate["Validate data for this op"]
    Validate --> Handler["Run the command handler"]
    Handler --> Reply["Frame reply with the request id"]
```

Bad length, incomplete body, invalid UTF-8 or invalid JSON closes the socket. With a readable envelope and usable id, a wrong data type returns BAD_REQUEST. Java validates schema before the handler touches booking data.

## How C reads the reply

```mermaid
sequenceDiagram
    participant C as C client
    participant J as Java server
    Note over C: Remember id 7 and op GET_TICKET
    C->>J: GET_TICKET with id 7 and data.code T-8K2F
    Note over J: Check protocol version, types, login and owner
    J-->>C: Reply with id 7, ok, code and data
    Note over C: Match id and read data using the rules for GET_TICKET
```

The outer code describes the result. data.code in a successful GET_TICKET reply contains the ticket identifier.

## How PAY recovers after a lost reply

```mermaid
sequenceDiagram
    participant C as C client
    participant J as Java server
    participant DB as SQLite in the full design
    C->>J: PAY id 7, booking 42, key K
    J->>DB: Save payment and replay result in one transaction
    Note over C,J: Connection closes before C reads a reply
    C->>J: New connection, LOGIN id 1
    J-->>C: OK id 1
    C->>J: PAY id 2, same data and key K
    J->>DB: Find result by account, op and key
    J-->>C: OK id 2, previously issued ticket code
```
