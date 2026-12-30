# ATB/1 Round 3 · Thiết kế tầng truyền và cách triển khai

## 1. Đọc một yêu cầu từ đầu đến cuối

Ví dụ C gọi GET_TICKET. Nội dung thực tế dưới đây là một JSON object UTF-8 gồm **57 byte**, với header nhị phân **00 00 00 39**. C gửi bốn byte header rồi gửi đúng 57 byte body. Không gửi tên file, đường dẫn, BOM, dấu NUL kết thúc chuỗi C hoặc dấu phân cách ngoài frame. Mỗi lần gửi lại JSON có khoảng trắng hay cách escape khác thì tính lại độ dài sau khi serialize.

```json
{"v":1,"id":7,"op":"GET_TICKET","data":{"code":"T-8K2F"}}
```

1. **Socket biết bao nhiêu byte phải đọc** nhờ header ATB/1. Bên nhận đọc đủ đúng 4 byte, giải số unsigned big-endian và kiểm tra 1–65.536 trước khi cấp bộ nhớ. Đọc đúng N byte UTF-8. Một lần recv có thể nhận một phần hoặc một luồng có sẵn nhiều frame.
2. **Parser biết chỗ nào là tên, giá trị hoặc danh sách** nhờ cú pháp JSON. Object dùng dấu ngoặc nhọn, tên trường là chuỗi đặt trong ngoặc kép. Dấu hai chấm nối tên với giá trị. Dấu phẩy tách các cặp tên/giá trị. Parser tự xử lý dấu phẩy và ngoặc nằm trong chuỗi, ví dụ tên `"An, Jr."` vẫn là một giá trị. Mảng dùng ngoặc vuông. Thứ tự key trong object không quyết định ý nghĩa. Thứ tự phần tử array được giữ.
3. **Code biết trường dùng để làm gì** nhờ hợp đồng ATB/1. Java lấy `root["op"]` để chọn GET_TICKET, rồi lấy `root["data"]["code"]` theo schema của GET_TICKET. Tại một tầng object cụ thể, key phân biệt hoa thường và không được lặp. Dấu `[]` và `?` là ký hiệu trên slide, chẳng hạn tên thực trong JSON là `passengers` và `returnDate`.
4. **Ứng dụng biết kết quả thuộc yêu cầu nào** vì C đang giữ `(id=7, op=GET_TICKET)` chờ reply. Reply không cần thêm `op`. C kiểm tra `v`, `id`, cặp `ok/code` và schema dữ liệu tương ứng với lệnh đang chờ. Java lấy tài khoản từ socket đã LOGIN và kiểm tra quyền truy cập trước khi trả vé.

Ví dụ lỗi khi vé không có hoặc không thuộc tài khoản. `root.code` là mã kết quả, trong khi `root.data.code` ở request và ở reply thành công GET_TICKET là mã vé. Hai key nằm ở hai mức của cây JSON.

```json
{"v":1,"id":7,"ok":false,"code":"NOT_FOUND","data":{}}
```

## 2. Kiểu dữ liệu và lớp kiểm tra

| Trường | Kiểu trên wire | Kiểm tra và lý do |
|---|---|---|
| Header | 4 byte nhị phân, số không dấu big-endian | Giá trị là độ dài body theo byte. Java kiểm tra bằng long trước khi đổi sang int. C dùng uint32_t và ntohl/htonl. |
| v, id | Số nguyên JSON, viết dạng số nguyên | v=1 chọn hợp đồng. id trong 1..2³¹−1 tăng theo socket và reply lặp lại. `"7"`, `7.0` và `7e0` không dùng thay `7`. |
| op, code | Chuỗi phân biệt hoa thường | op ở request chọn handler. code ở reply chọn kết quả. `ok=true` đi với `code="OK"`, `ok=false` đi với mã lỗi và `data={}`. |
| ok | true hoặc false | Boolean thật. Chuỗi `"true"` sai kiểu. |
| data | Object | Các trường bắt buộc, tùy chọn và kiểu khác nhau theo op hoặc loại reply. Kiểm tra đúng cả object lồng nhau. |
| bookingId, accountId, flightId | Số nguyên dương JSON | ID bản ghi. Cần kiểm tra quyền ở Java. Không suy quyền sở hữu từ ID. |
| offerId, cursor, mã vé, key | Chuỗi | Giữ nguyên giá trị. offerId/cursor có phạm vi và hạn dùng của lần tìm. key là UUID do C tạo cho thao tác ghi. |
| totalVnd, refundVnd | Số nguyên JSON không âm, theo dong | Kiểm tra giới hạn khi chuyển kiểu, cộng/trừ tiền nguyên. Với C và Java, quy ước giá trị tối đa 2³¹−1 VND cho demo. |
| departDate, returnDate, departAt, expiresAt | Chuỗi thời gian | Ngày YYYY-MM-DD theo lịch sân bay. Timestamp UTC ISO 8601 có Z. Kiểm tra lịch và thứ tự giờ. |
| passengers, itinerary, offers, bookings, ticketCodes, items | Array | Đọc từng phần tử theo schema, ví dụ passengers chứa object fullName, ticketCodes chứa string. Giữ thứ tự danh sách. |
| nextCursor, expiresAt trong booking summary | String hoặc null theo schema | null chủ động báo không còn trang hoặc trạng thái không có hạn giữ. Trường tùy chọn bị bỏ hẳn chỉ khi schema cho phép. |

**Schema** là bảng/quy tắc của hai chương trình. Parser JSON chỉ cho biết giá trị đang là number hay string. Ví dụ `"bookingId":"42"` hợp lệ theo cú pháp JSON, nhưng sai schema PAY vì bookingId phải là số nguyên. Khi kiểm tra field chọn API nhận kiểu thật, tránh API tự ép chuỗi sang số. Quy tắc cho từng lệnh và các object lồng nhau có trong bản tham chiếu 03. Đề xuất giới hạn lồng 32 mức, chặn BOM và từ chối key trùng trước khi lấy giá trị. Tách thêm giới hạn kích thước theo use case, chẳng hạn số hành khách và số mục trên một trang. Chọn parser C và Java có thể áp các quy tắc này.

| Tình huống ở Java | Hành động ATB/1 |
|---|---|
| EOF giữa hai frame | Đóng kết nối bình thường. |
| Header sai, thiếu byte, UTF-8/JSON lỗi, key trùng, id thiếu/sai hoặc không xác định | Đóng socket, log lý do. |
| Đọc được id nhưng v là số nguyên phiên bản khác | Trả UNSUPPORTED_VERSION với v=1 rồi đóng. |
| Envelope đọc được với id đáng tin nhưng sai shape/kiểu hoặc id không tăng | Trả BAD_REQUEST. |
| op hợp lệ về kiểu chuỗi nhưng lệnh không tồn tại | Trả UNKNOWN_OP. |
| Body của lệnh sai trường hoặc sai kiểu | Trả BAD_REQUEST trước khi gọi nghiệp vụ. |
| Schema hợp lệ nhưng chưa login, hết hạn, sai chủ vé hoặc hết ghế | Trả lỗi nghiệp vụ theo bảng 06. |
| C đọc reply sai id, v, shape hoặc cặp ok/code | C đóng socket. Với lệnh ghi, lấy lại kết quả theo quy tắc retry. |

## 3. Kế hoạch triển khai C và Java

- **C** dùng Winsock recv/send theo vòng lặp. Khi xây chương trình đầy đủ, dùng thư viện JSON như Jansson. Giữ số byte từ serializer để gửi, dùng `json_loadb` với `JSON_REJECT_DUPLICATES` trên body đầy đủ, kiểm tra root object rồi `json_object_get` theo tên. Dùng `json_is_integer`, `json_is_string`, `json_is_array` trước khi đọc. Giữ lệnh đang chờ cùng id để kiểm đúng kiểu reply. [Jansson API](https://jansson.readthedocs.io/en/latest/apiref.html)
- **Java** đọc đủ phần length và N byte bằng DataInputStream, dùng UTF-8 decoder ở chế độ REPORT và Jackson với STRICT_DUPLICATE_DETECTION và FAIL_ON_TRAILING_TOKENS. Tách bước frame, JSON parse, envelope validation, command validation và handler. Khi đọc trực tiếp token hoặc tree, duy trì cùng quy tắc kiểu số trên hai phía. [Oracle DataInput](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/io/DataInput.html), [Oracle CharsetDecoder](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/nio/charset/CharsetDecoder.html)
- **Retry PAY** giữ quy trình Round 2. C sinh key trước lần gửi đầu, lưu payload; sau khi kết nối và LOGIN lại, gửi cùng data/key với id của kết nối mới. Java tra account/op/key rồi so dữ liệu đã kiểm kiểu theo giá trị, bỏ qua thứ tự key, giữ thứ tự array. Khớp thì trả lại code/data cũ kèm id mới. Khác thì KEY_REUSE. Kết quả nghiệp vụ và dữ liệu chống trùng cần lưu trong cùng transaction của bản đầy đủ. Demo minh họa trong bộ nhớ, qua các socket trong một tiến trình JVM. [SQLite transactions](https://www.sqlite.org/lang_transaction.html)
- Deadline thiết kế đầy đủ nên giới hạn tổng thời gian nhận frame. Một timeout theo từng lần đọc có thể được kéo dài nếu byte đến đều đặn. Demo dùng timeout theo lần đọc để chạy ca thử trên loopback.

## 4. Survey và quyết định

| Tiền lệ | Phần áp dụng vào ATB/1 | Giới hạn của phép so sánh |
|---|---|---|
| TCP RFC 9293 §2.2 và RFC 3117 §2 | Tách byte stream và ranh giới message. Giữ prefix 4 byte phía ngoài JSON. | RFC không bắt ATB/1 dùng header này. Đây là lựa chọn của nhóm. |
| JSON RFC 8259 §§3–8 | Parser cho object, array, string, number, Boolean và null. Đọc theo key. UTF-8 cho dữ liệu liên hệ thống. | RFC khuyên key duy nhất. ATB/1 áp quy tắc nghiêm hơn, từ chối key trùng và sai kiểu theo lệnh. |
| JSON-RPC 2.0 §§4–5 và Microsoft LSP Base Protocol | Dùng tên phương thức, tham số và id để ghép reply. LSP dùng Content-Length để đóng khung JSON. | LSP dùng header văn bản. ATB/1 dùng 4 byte và quy ước op/data/ok/code riêng. Hai giao thức không tương thích. |
| Redis RESP | Một hệ thống thực tế tách loại và độ dài dữ liệu để parse byte stream. | RESP dựa trên ký hiệu theo kiểu và CRLF. Với object lồng của vé, UTF-8 JSON dễ diễn giải trong buổi review. |
| Birrell & Nelson 1984 §3.1 và Stripe API idempotency | Giữ định danh, phân biệt kết quả cũ với việc chạy lại. ATB/1 dành id cho ghép reply và key cho thao tác ghi qua reconnect. | Bài báo dùng call identifier theo thiết kế riêng. Stripe có chính sách lưu lỗi và thời hạn riêng. ATB/1 áp chính sách đã định nghĩa trong 03/06. |

- [RFC 9293 §2.2](https://www.rfc-editor.org/rfc/rfc9293.html#section-2.2) và [RFC 3117 §2](https://www.rfc-editor.org/rfc/rfc3117.html#section-2).
- [RFC 8259](https://www.rfc-editor.org/rfc/rfc8259.html) và [JSON Schema validation](https://json-schema.org/draft/2020-12/json-schema-validation).
- [JSON-RPC 2.0](https://www.jsonrpc.org/specification), [Microsoft LSP 3.17](https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#baseProtocol) và [Redis RESP](https://redis.io/docs/latest/develop/reference/protocol-spec/).
- [Birrell & Nelson, Implementing Remote Procedure Calls, ACM TOCS 1984](https://www.cs.cmu.edu/~dga/15-712/S11/papers/birrell842.pdf) và [Stripe idempotent requests](https://docs.stripe.com/api/idempotent_requests).

## 5. Một câu trả lời trước cô

> We send UTF-8 JSON bytes over TCP. The first four bytes tell us how much to read. The JSON parser turns the body into named fields. We use the field name and its place in the object to find the value. Then ATB/1 tells us what type and meaning each value must have for this command.
