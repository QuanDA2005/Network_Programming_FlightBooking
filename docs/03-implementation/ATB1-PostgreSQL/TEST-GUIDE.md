# Tập demo và kiểm tra ATB/1

## Dữ liệu mẫu trong PostgreSQL

Dùng **4-Start-Lab.cmd** để mở PostgreSQL lab rồi chờ **PORT 5051** và **Database: PostgreSQL**. Mở **5-Open-Lab-Client.cmd**, chọn **2 Login**. Hai tài khoản mẫu là **demo_a** và **demo_b**, cùng mật khẩu thử nghiệm **DemoPass123!**. Cấu hình chạy và kiểm tra database có trong [README.md](README.md).

| Dữ liệu của demo_a | Kỳ vọng |
|---|---|
| Booking **1**, vé **T-1-1**, chuyến VN171 | CONFIRMED, vé ACTIVE. |
| Booking **2**, vé **T-2-1**, chuyến VJ511 | CANCELLED, vé VOID. |
| Booking **3**, chuyến QH101 | EXPIRED, PAY trả HOLD_EXPIRED ngay. |
| Inbox | Hai sự kiện TICKET_ISSUED. GET_TICKET trả trạng thái hiện tại của từng vé. |

Demo_b ban đầu có danh sách đặt chỗ rỗng. Để tập lại dữ liệu mẫu, tắt lab với Ctrl+C và chạy `.\4-Start-Lab.cmd 127.0.0.1 5051 atb_lab2`. Tên database mới được nạp từ lab/seed.json.

## Ngày và chuyến để nhập

Ở menu **3 Search**, thứ tự là **From → To → Departure → Return date → Passengers → Cabin → Sort**. Dấu “trống” nghĩa là bấm Enter. Danh sách trên màn hình có tối đa hai offer mỗi trang.

| Thử gì | Nhập theo thứ tự |
|---|---|
| Mặc định, dễ thử phân trang | HAN, SGN, 2030-01-15, trống, 1, ECONOMY, PRICE. Có thể Enter hết để dùng mặc định. |
| Khứ hồi và hạng thương gia | HAN, SGN, 2030-01-15, 2030-01-20, 2, BUSINESS, DEPARTURE. |
| Tuyến mới và đổi vé mẫu | HAN, DAD, 2030-01-17, trống, 1, BUSINESS, DEPARTURE. VN171 và VJ511 cùng giá, QH101 khác giá. |
| Tuyến mới khứ hồi | HAN, DAD, 2030-01-17, 2030-01-22, 1, ECONOMY, PRICE. |
| So sánh tác dụng của sort | SGN, DAD, 2030-01-18, trống, 1, ECONOMY. Chạy hai lần với PRICE và DEPARTURE. VJ620 rẻ hơn, VN130 khởi hành sớm hơn. |
| Chuyến về tuyến DAD–SGN | DAD, SGN, 2030-01-23, trống, 1, ECONOMY, PRICE. |
| Không có kết quả | HAN, SGN, 2030-01-16, trống, 1, ECONOMY, PRICE. OK, offers rỗng, nextCursor null. |

Mã offerId và nextCursor là mã tạm do server cấp riêng cho kết nối. Copy giá trị ở **reply của chính cửa sổ mình đang dùng**. Giữ nguyên ký tự, bỏ dấu ngoặc kép bao quanh. Socket mới cần SEARCH lại. Các mẫu vé cố định ở trên là dữ liệu đã lưu, nên vẫn tra được sau khi kết nối lại.

## Nhập từng lệnh

Tập tuần tự với DB mới. Để thử CHANGE và notifications, giữ booking mẫu 1 nguyên cho đến khi tập xong các bước đó.

| Menu | Lệnh | Nhập và xem gì |
|---|---|---|
| **1 Register** | REGISTER | Khi chưa đăng nhập, thử user mới, ví dụ demo_new, mật khẩu DemoPass123!. Xem accountId. Đăng ký thành công rồi mới dùng Login. |
| **2 Login** | LOGIN | demo_a và DemoPass123!. Xem OK và accountId. |
| **3 Search** | SEARCH | Chọn một hàng từ bảng ngày giờ. Xem offerId, hành trình, giá, số chỗ và nextCursor. |
| **4 Next offer page** | LIST_OFFERS | Dán nextCursor từ lần tìm có nhiều trang. Nếu giá trị là null thì đã hết trang. |
| **5 Hold seats** | HOLD | Dán offerId của chuyến còn đủ chỗ từ SEARCH, số tên bằng số Passengers, rồi tên giả của từng người. Xem bookingId, HELD, tổng giá và expiresAt. |
| **6 Pay** | PAY | Dùng bookingId vừa HOLD. Nhập MOCK_CARD, APPROVE hoặc Enter ở cả hai ô. Xem CONFIRMED và ticketCodes. Đổi MOCK_WALLET để thử phương thức còn lại. |
| **7 My bookings** | LIST_BOOKINGS | Enter cho afterId 0. Thử nhập bookingId cuối vừa thấy để xem những bản ghi sau nó. |
| **8 View/print ticket** | GET_TICKET | Dùng T-1-1 hoặc mã mới từ PAY. Chọn y để tạo **data/lab-client-a/ticket.txt**. Mở file đó bằng Notepad để xem hoặc in. |
| **9 Change** | CHANGE | Với booking 1, SEARCH tuyến HAN–DAD ngày 2030-01-17, 1 khách, BUSINESS. Dán offerId của VJ511 cho booking 1. Xem itinerary đổi còn mã T-1-1 giữ nguyên. |
| **10 Cancel** | CANCEL | Dùng booking mới vừa tạo nếu muốn giữ nguyên mẫu. Xem CANCELLED và refundVnd. Sau đó GET_TICKET cho thấy vé VOID. |
| **11 Inbox** | GET_INBOX | Enter cho afterId 0. Để thấy cập nhật, giữ booking đã CONFIRMED, tìm flightId trong vé rồi ở cửa sổ server nhập delay ID 45, schedule ID 15, cancel ID. Trở về Inbox và đọc DELAY, SCHEDULE_CHANGED, FLIGHT_CANCELLED. Lệnh cancel chuyến nên thử cuối vì làm chuyến biến mất khỏi kết quả SEARCH. |
| **12 Logout** | LOGOUT | Xem OK. Thử My bookings sẽ nhận AUTH_REQUIRED cho đến khi Login lại. |
| **13 Reconnect** | Mở socket mới | Đăng nhập lại. Kết nối mới khởi đầu chuỗi request id riêng. Booking đã lưu vẫn tra được. |
| **14 Retry pending write** | Gửi lại lệnh ghi đã lưu | Dùng khi client mất reply hoặc nhận BUSY và còn file pending. Login lại bằng đúng tài khoản rồi chọn 14. C gửi op, data và key cũ với request id của kết nối mới. Bộ test tái hiện tình huống này ổn định. |
| **0 Exit** | Đóng client | Đóng kết nối TCP. Server và database tiếp tục chạy. |

Khi trình bày, chỉ **ATB TX** ở bên gửi và **ATB RX** ở bên nhận. Header là 4 byte big-endian, body là JSON UTF-8 gốc. Trên mỗi kết nối, đối chiếu request/reply bằng id. Đừng dùng mật khẩu thật trong demo.

## Thử các mã lỗi

Các thao tác manual dưới đây dùng dữ liệu đã mô tả. Một số lỗi thuộc tầng byte hoặc PostgreSQL nên dùng bộ kiểm tra tự động để tái hiện chính xác.

| Kết quả | Cách thử | Xử lý của hệ thống |
|---|---|---|
| BAD_REQUEST | REGISTER mật khẩu ngắn, hoặc SEARCH ngày 2030-02-30. | Reply lỗi có cùng id, data rỗng. Sửa dữ liệu rồi gửi lại. |
| USER_EXISTS | Đăng ký demo_a khi đang Guest. | Không tạo bản ghi mới. Đăng nhập hoặc đổi username. |
| INVALID_CREDENTIALS | LOGIN demo_a với mật khẩu sai nhưng ít nhất 12 ký tự. | Kết nối vẫn Guest. |
| AUTH_REQUIRED | Sau Logout, chọn My bookings. | Server yêu cầu phiên đã đăng nhập. |
| STATE_CONFLICT | LOGIN lần nữa trong cùng phiên hoặc CANCEL lại booking 2. | Trạng thái hiện tại không cho phép thao tác. |
| NOT_FOUND | Demo_b nhập mã T-1-1 hoặc nhập một mã không tồn tại. | Không mở vé của tài khoản khác. |
| STALE_OFFER | SEARCH rồi Reconnect và Login, sau đó dùng offerId hoặc nextCursor của kết nối cũ. | Cần SEARCH lại trên socket mới. |
| SOLD_OUT | Hai client tìm VN217, ECONOMY, 1 khách và dùng hai offerId tương ứng. Client thứ nhất HOLD ghế cuối. Client thứ hai HOLD cùng chuyến. | Chỉ một lần giữ thành công. Phiên A và B dùng thư mục pending riêng. |
| PRICE_CHANGED | Với booking 1 còn CONFIRMED, CHANGE sang QH101, BUSINESS, 1 khách. Dùng trang sau để lấy offerId. | Cùng tuyến nhưng khác giá. Vé cũ vẫn giữ. |
| FLIGHT_UNAVAILABLE | Lấy offerId của một chuyến, rồi ở server cancel flightId trước khi client HOLD. | Server kiểm tra lại và từ chối. |
| HOLD_EXPIRED | PAY booking 3 từ demo_a. | Không thu tiền mô phỏng. Giữ chỗ lại bằng offer mới nếu muốn. |
| PAYMENT_DECLINED | PAY một booking HELD với DECLINE. | Booking còn HELD tới khi hết hạn. Một lần thử mới dùng key mới. |
| KEY_REUSE | Chạy check. Test gửi cùng key với method hoặc dữ liệu khác. | Server trả lỗi thay vì thực hiện thao tác thứ hai. Menu tạo key tự động. |
| BUSY | Chạy check. Test dùng giao dịch PostgreSQL riêng để khóa dòng snapshot. | Server trả BUSY. Retry cùng payload và key sau khi hết khóa. |
| UNKNOWN_OP | Chạy check. Fixture gửi tên lệnh không tồn tại. | Trả code cùng id. |
| UNSUPPORTED_VERSION | Chạy check. Fixture gửi v=2 với id hợp lệ. | Trả lỗi rồi đóng socket. |
| INTERNAL_ERROR | Đường dự phòng xử lý lỗi nội bộ, chưa có ca môi trường tái tạo trong bộ test. | Client xem code lỗi. Nếu mất reply của lệnh ghi, khôi phục bằng cùng key. |

**Lỗi frame** cũng có trong tests/fixtures.json. Bộ test gửi header 0, độ dài quá lớn, header/body thiếu, UTF-8 sai, JSON hỏng, BOM, key JSON trùng, dữ liệu JSON thừa và id không dùng được. Server đóng socket khi không đọc được request đáng tin cậy. Client cũng có test từ chối reply sai id sau khi in nguyên byte.

### Hai client trên cùng máy

Trong VS Code terminal, để cửa sổ server lab mở và chạy thêm client phiên B trong terminal khác:

```powershell
.\5-Open-Lab-Client.cmd 127.0.0.1 5051 b
```

Bấm đúp file 5 mở phiên A. Với phiên A dùng demo_a, phiên B dùng demo_b. Dùng một cửa sổ cho mỗi phiên.

## Test trên hai máy qua LAN

Server dùng Java 17 trở lên. Máy client Windows x64 mở cùng ZIP và dùng exe có sẵn. Database nằm trên máy Java. C cần IP LAN thật của máy Java, ví dụ 192.168.1.90. Trên máy server, xem IPv4 của Wi-Fi hoặc Ethernet bằng ipconfig để lấy địa chỉ hiện tại. Hai máy dùng chung mạng LAN cho phép thiết bị nói chuyện với nhau.

**Máy A — server**. Thay địa chỉ ví dụ bằng IPv4 thực tế:

```powershell
.\4-Start-Lab.cmd 192.168.1.90 5051
```

**Máy B — client**. Kiểm tra đường tới server rồi mở menu:

```powershell
Test-NetConnection 192.168.1.90 -Port 5051
.\5-Open-Lab-Client.cmd 192.168.1.90 5051
```

Nếu TcpTestSucceeded là False, kiểm tra server còn chạy, đúng IPv4/cổng và máy A thực sự bind theo địa chỉ đó. Sau đó kiểm tra Windows Firewall có cho Java/cổng TCP 5051 trên mạng dùng để demo không. Mạng trường hoặc Wi-Fi khách có thể chặn hai thiết bị liên lạc. Thử mạng LAN riêng được phép sử dụng và giới hạn quyền vào cổng cần demo. TCP trace có thông tin xác thực thử nghiệm, vì vậy chỉ dùng dữ liệu giả.

Trên máy B, Login demo_a, chạy SEARCH và GET_TICKET. Chỉ cùng request tại C TX và Java RX trên hai màn hình. Đổi người giữ ghế cuối giữa các máy để minh họa trạng thái tập trung do Java quản lý.
