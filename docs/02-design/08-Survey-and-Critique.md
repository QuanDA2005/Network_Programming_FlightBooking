# Round 2 · Survey và phản biện thiết kế

## Kết luận đề xuất

Giữ **C CLI → ATB/1 qua TCP → Java → SQLite** từ định hướng Round 1. Nhóm có thể chứng minh hai chương trình độc lập hiểu cùng một giao thức, kể cả khi byte đến thành từng phần, hai khách giữ ghế cùng lúc hoặc kết nối đứt sau khi server ghi dữ liệu. Giữ dữ liệu hãng, thanh toán và giao vé ở chế độ mô phỏng cho bản thiết kế; quyết định phương án đáp ứng rubric sau khi hỏi cô.

## 1. Đọc đúng ba nguồn yêu cầu

- **Rubric đề tài** yêu cầu socket, log hai chiều, đăng ký/đăng nhập, tìm và so sánh chuyến, đặt và thanh toán, nhận mã qua email hoặc SMS, quản lý và in vé, thông báo thay đổi chuyến. Đây là tiêu chí đánh giá, kể cả khi nhóm đề xuất thực hiện một phần bằng mô phỏng.
- **Kế hoạch design review và bài 06** yêu cầu trình bày ứng dụng, kiến trúc, chức năng và đặc biệt là format, trạng thái, chuỗi bản tin và xử lý từng use case. Trang khóa học công khai có lịch cũ. Dùng lịch hiện hành của cô để xác định buổi báo cáo. [Trang IT4062E](https://users.soict.hust.edu.vn/linhtd/courses/NetworkProg/)
- **Round 1** có cover, overview, features và hai trang technical approach. Nhóm đã chọn hướng C, Java và TCP, còn cú pháp cụ thể, lỗi và trạng thái cần quyết định. **Bản nháp đồng đội** là đề xuất để phản biện. CRLF, token, push và trường số thẻ đều là quyết định trong bản nháp, không phải yêu cầu môn học.

## 2. So sánh phương án

| Quyết định | Phương án và đánh đổi | Đề xuất cho nhóm |
|---|---|---|
| Nơi giữ dữ liệu | P2P/hybrid cần đồng bộ ghế và giải quyết xung đột giữa các máy. Server tập trung làm chủ tồn kho nhưng là một điểm lỗi. | Một server và một DB. Sau khi server chạy lại, login lại và đọc dữ liệu đã commit. |
| Transport | UDP giữ ranh giới datagram nhưng cần tự thiết kế retry, thứ tự và xử lý trùng khi ghi dữ liệu. TCP đã cung cấp stream có thứ tự, tuy vậy app phải đóng khung và xử lý mất phản hồi. | TCP. Trình diễn short read và hai frame liền nhau. [RFC 9293](https://www.rfc-editor.org/rfc/rfc9293.html) |
| Framing và payload | CRLF dễ nhìn và có thể dùng nếu buffer đúng, escape ký tự và giới hạn chiều dài. Gửi C struct phụ thuộc ABI. Prefix 4 byte + JSON xử lý được mảng hành khách, chặng bay và dữ liệu UTF-8; đổi lại phải đếm byte và có parser. | Dùng uint32 big-endian + UTF-8 JSON, tối đa 64 KiB. C xử lý số byte trả về; Java dùng exact-read với deadline; tránh Java modified UTF-8. [Winsock recv](https://learn.microsoft.com/en-us/windows/win32/api/winsock2/nf-winsock2-recv), [Java DataInputStream](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/io/DataInputStream.html), [RFC 8259](https://www.rfc-editor.org/rfc/rfc8259.html) |
| Session | Token hữu ích khi muốn chuyển session giữa các kết nối, nhưng phải phát hành, hết hạn và bảo vệ token. Socket-bound session chỉ cần lưu account theo kết nối. | Gắn account với socket. Reconnect phải LOGIN lại. Trạng thái vé và inbox lưu bền; retry key độc lập với socket. |
| Concurrency | Server tuần tự bị một client chậm giữ cả hệ thống. Mỗi kết nối một thread không giới hạn sẽ tăng tài nguyên theo client. Selector xử lý nhiều kết nối hiệu quả hơn nhưng tăng độ phức tạp buffer/state. | 16 worker nhận kết nối trực tiếp, có timeout và giới hạn frame. SQLite chỉ cho một writer; dùng giao dịch ngắn và BUSY có retry giới hạn. [SQLite isolation](https://www.sqlite.org/isolation.html), [SQLite transactions](https://www.sqlite.org/lang_transaction.html) |
| Thông báo | Push giảm độ trễ nhưng phải phân loại event/reply, dùng một reader và serialize writes; vẫn cần lưu sự kiện cho người offline. Polling đơn giản hơn nhưng có độ trễ, phụ thuộc lúc UI rảnh. | Inbox bền + GET_INBOX. Poll 10 giây khi idle nếu vòng lặp UI hỗ trợ timed input, và catch-up ngay sau LOGIN. Hỏi cô nếu yêu cầu realtime. |
| Thanh toán | Cổng thật kéo theo tiền thật, trạng thái ngoài DB, callback và đối soát. Mock card/wallet vẫn thể hiện approve/decline và sinh vé sau commit. | Không nhận dữ liệu thẻ. Tách payment simulator khỏi xử lý socket và ghi kết quả mô phỏng trong DB. |
| Giao mã | PAY trả mã ngay; inbox cho phép đọc lại mã sau reconnect. Email thật dùng giao thức hoặc API riêng và có lỗi giao hàng độc lập. | Inbox là đề xuất mô phỏng. Nếu cô cho phép email thật ở server, ghi outbox cùng giao dịch, gửi sau commit và ghi trạng thái gửi. [SMTP](https://www.rfc-editor.org/rfc/rfc5321.html) |

## 3. Khảo sát hệ thống đặt vé thực tế

Amadeus tách **Flight Offers Search → Flight Offers Price → Flight Create Orders → Flight Order Management**. Search trả lựa chọn, Price xác nhận giá/khả dụng, Create Orders tạo reservation và Order Management tra cứu/quản lý. ATB/1 áp dụng ý tưởng tách tìm kiếm, kiểm tra lại và quản lý, với HOLD/PAY và mã vé mô phỏng riêng. Tài liệu của nhà cung cấp dùng API web và môi trường thử nghiệm có dữ liệu giới hạn, nên phù hợp làm nguồn khảo sát nghiệp vụ. Các chuyến mẫu được seed tại server để demo chạy độc lập. [Amadeus Flight APIs Tutorial](https://github.com/amadeus4dev/developer-guides/blob/master/docs/resources/flights.md), [Amadeus Flight Offers Search specification](https://github.com/amadeus4dev/amadeus-open-api-specification/blob/main/spec/yaml/FlightOffersSearch_v2_swagger_specification.yaml)

## 4. Tình huống phản biện cần chạy

| Tình huống | Câu trả lời thiết kế | Kết quả cần quan sát |
|---|---|---|
| SEARCH thấy 1 ghế, hai máy cùng HOLD | Search chỉ là ảnh chụp. Worker kiểm tra dưới write transaction. | Một booking HELD. Client kia SOLD_OUT sau khi retry BUSY nếu có. |
| Vé khứ hồi có chỗ đi nhưng hết chỗ về | Check và debit cả hai chặng trong cùng transaction. | HOLD thất bại, tồn kho chặng đi giữ nguyên. |
| Server commit PAY rồi mất kết nối | Client lưu intent trước khi gửi. Cùng account, op và key thì đọc kết quả đã lưu. | Cùng mã vé và đúng một payment sau retry. |
| Client đổi payload nhưng tái dùng key đã commit | So sánh payload đã xác thực. | KEY_REUSE, không ghi thêm. |
| Khách đóng app trước khi nhận thông báo | Event nằm trong inbox theo account; cursor cập nhật sau khi xử lý. | Catch-up sau LOGIN, dedup theo ID. |
| Hãng huỷ chuyến | Demo operator cập nhật chuyến và tạo alert cùng transaction. Không nhận HOLD/PAY mới cho chuyến đó. | Vé đã xác nhận thấy trạng thái chuyến và có thể CANCEL để ghi hoàn tiền mock. |
| Giá đổi hoặc chuyến mới không đủ chỗ khi CHANGE | Chỉ đổi trong phạm vi cùng giá và đủ chỗ. Kiểm tra trước khi ghi, rồi swap trong một transaction. | Vé cũ và ghế cũ được giữ nếu giao dịch không thành công. |

## 5. Thứ tự triển khai và phạm vi còn mở

1. **Review** — xác nhận chấp nhận mô phỏng email/SMS, thanh toán, polling, đổi cùng giá và in/xuất file. Hỏi có được dùng thư viện JSON và SQLite JDBC cho phần biểu diễn/dữ liệu hay không.
2. **Interoperability** — chốt một môi trường cho C client, ví dụ Windows/Winsock hoặc Linux/POSIX, rồi thống nhất wire examples. Chạy echo, short reads, malformed frame và log có redaction.
3. **Core booking** — auth, catalog có ít nhất hai hãng, HOLD/PAY, chi tiết vé, ownership và replay. Kiểm thử giao dịch trước khi nối UI.
4. **Lifecycle** — CHANGE/CANCEL, local print/export, ba loại flight event, inbox catch-up. Chạy hai laptop qua LAN và ghi lại kết quả cho final report.

Các giá trị 5 phút giữ chỗ, 10 giây polling, 16 worker, 64 KiB và port 5050 là mặc định đề xuất cho demo. Cần đo và điều chỉnh sau khi có chương trình. Phần thời lượng 10–12 phút của script là ước tính để tập nói.
