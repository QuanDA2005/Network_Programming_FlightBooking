# ATB · Demo hai máy trong 25 phút

## Trước giờ trình bày

Giải nén cùng ZIP vào thư mục mới trên mỗi máy. Dùng dữ liệu mới để khớp giá và số dư. Dừng máy chủ cũ bằng quit. Không xóa thư mục dữ liệu cũ.

- Máy chủ mở ATB.cmd → 1. Dùng Y cho email thật, nhập IPv4 LAN của chính máy chủ. Giữ mặc định smtp.gmail.com và 465, nhập Gmail gửi, y cho địa chỉ đăng ký, dấu - để bỏ qua ánh xạ cũ, mật khẩu ứng dụng ở ô ẩn, YES. Nếu dùng N chỉ có thư .eml. Hai chế độ dùng DB riêng.
- Kiểm tra PORT 5051. Trong cửa sổ Server console gõ flights. Kiểm tra 601, 602, 603 còn 1 / 0. Để xem bảng, mở ATB.cmd lần nữa → 4 → chọn dòng → Original hoặc Formatted JSON. Nhập lệnh ở console.
- Máy khách cùng mạng mở ATB.cmd → 2 → A, nhập IP LAN của máy chủ và 5051. Mở thêm B bằng profile B, đăng nhập demo_b với DemoPass123! để tranh chỗ. Nếu không kết nối được, thử Test-NetConnection IP_MAY_CHU -Port 5051 trong PowerShell, thay IP_MAY_CHU bằng IPv4 thực. Kiểm tra mạng nội bộ và quyền truy cập cổng trên máy chủ.
- Dùng mật khẩu thử và hộp thư do nhóm kiểm soát. Log nguyên bản hiện cả thông tin đăng ký. Không nhập mật khẩu Gmail vào client.

## Kịch bản theo slide

**0–3 phút · Trang 1–3.** Giới thiệu nhóm, ứng dụng, TCP và PostgreSQL. Mở Protocol log của A và bảng log server. So sánh TX của client với RX của server, TX của server với RX của client. Chọn Original để đối chiếu header 4 byte và toàn bộ JSON trước khi gửi, ngay khi nhận. Formatted JSON chỉ hỗ trợ đọc. Phân biệt id của cặp hỏi đáp và eventId của thông báo chủ động.

**3–5 phút · Trang 4.** Thử LIST_BOOKINGS khi chưa đăng nhập nếu giao diện cho phép, hoặc dùng Terminal mục 7 ở phiên khách. Kiểm tra AUTH_REQUIRED. A đăng ký tên mới, ví dụ atbdemo30, mật khẩu DemoPass123! và email nhận thật. Đăng nhập, kiểm tra push=true và balanceVnd 20000000.

**5–8 phút · Trang 5.** Cả A và B tìm HAN → SGN, một chiều, 2030-01-30, 1 khách, ECONOMY, PRICE. So sánh VN601 07:00 giá 1.100.000, VJ602 08:15 giá 1.150.000, QH603 09:30 giá 1.200.000. So sánh tại client. Giữ nguyên kết quả B.

**8–11 phút · Trang 6.** A chọn VN601, tên Nguyen An, HOLD. Dừng ở màn thanh toán để chỉ ra số dư không đổi. B chọn chính VN601 từ kết quả cũ và HOLD → SOLD_OUT. A chọn Wallet và Approve rồi bấm Pay now. Kiểm tra PAY thành công, ví còn 18.900.000 VND.

**11–14 phút · Trang 7.** Mở Gmail và Inbox. Đối chiếu mã vé, tên khách, hạng ghế, số hiệu chuyến, giờ đi và đến, giá vé và trạng thái với vé trên màn hình.

**14–18 phút · Trang 8.** My bookings → mở vé, kiểm tra GET_TICKET, Print ticket và chọn Microsoft Print to PDF. Change cùng ngày sang QH603 → Wallet, Approve, PAY thêm 100.000, còn 18.800.000. Đổi tiếp sang VJ602 → CHANGE hoàn 50.000, còn 18.850.000. Cancel booking → CANCEL hoàn 1.150.000, ví về 20.000.000, vé VOID. Đối chiếu mã vé hiện tại sau mỗi lần đổi.

**18–23 phút · Trang 9.** Tìm lại QH603 và mua mới bằng Card, Approve. Ví không đổi. Giữ client online. Tại server, nhập từng dòng, đợi thông báo rồi mới nhập dòng kế tiếp.

    delay 603 30
    schedule 603 2030-01-31 14:30
    cancel 603

Giờ Việt Nam. Trễ 30 phút chuyển 09:30–11:40 thành 10:00–12:10. Đổi lịch sang hôm sau cho 14:30–16:40. Kiểm tra DELAY, SCHEDULE_CHANGED, FLIGHT_CANCELLED ở log, Inbox và email. B không có vé chuyến này nên không nhận cảnh báo. Kiểm tra vé DISRUPTED. Hủy chuyến ở server khác hủy đơn của một khách.

**23–25 phút.** Đăng nhập lại xem Inbox để chứng minh lưu bền. Tổng kết và trả lời câu hỏi. Gõ quit trên server khi kết thúc. Lần demo sau dùng thư mục giải nén mới nếu cần đúng dữ liệu ban đầu.


## Tra nhanh tại máy chủ

Mở ATB.cmd. 1 = server, 2 = GUI, 3 = Terminal, 4 = bảng log server, T = Tools, X = đóng menu. Gõ lệnh ở cửa sổ Server console. Đây là thao tác cục bộ của người vận hành, không phải op của client.

| Gõ lệnh | Hiệu lực |
|---|---|
| flights | Xem ID, giờ Việt Nam, trạng thái và số ghế trống Economy / Business. |
| pretty on | Hiện thêm JSON dễ đọc. Khi trình bày luôn chỉ cả bản Original. |
| pretty off | Tắt phần định dạng thêm, vẫn in bản gốc. |
| delay 603 30 | Cộng 30 phút vào giờ đi và đến. Cho phép 1–1440 phút. |
| schedule 603 2030-01-31 14:30 | Đặt giờ đi mới, giữ nguyên thời lượng. |
| cancel 603 | Hủy cả chuyến. Làm cuối cùng vì có lưu vào DB. |
| delaypay once 10 | Chậm trả lời PAY thành công kế tiếp 10 giây, sau đó tự hết. Cho phép 1–10 giây. |
| delaypay once 10 drop | Sau khi lưu PAY thành công, chờ rồi ngắt kết nối trước khi trả lời. |
| delaypay 0 | Bỏ chế độ chờ chưa kích hoạt, không dừng lần đang chờ. |
| quit | Dừng server. |

## Câu trả lời nhanh về ví

Server tính số dư và lưu cùng booking vào PostgreSQL trước khi trả kết quả. Client chỉ hiển thị. Với cùng một vé giá 1.100.000 đồng, xét hai trường hợp độc lập, mỗi trường hợp bắt đầu từ 20 triệu.

| PAY thành công | balanceVnd | walletDebitVnd | walletRefundVnd |
|---|---:|---:|---:|
| MOCK_WALLET | 18900000 | 1100000 | 0 |
| MOCK_CARD | 20000000 | 0 | 0 |

Card mô phỏng thanh toán bên ngoài ví. Hệ thống không có tài khoản ngân hàng thật. Hủy vé mua hoàn toàn bằng Card có refundVnd là tổng hoàn nhưng walletRefundVnd bằng 0. Nếu thanh toán kết hợp, server hoàn vào ví tối đa phần đã trả bằng ví còn lại. HOLD không trả trường số dư. PAY lỗi trả data = {}. LOGIN thành công trả lại số dư đang lưu. Retry trùng key có thể nhận kết quả đã lưu tại thời điểm giao dịch.

**Nói bằng tiếng Anh:** The server saves the booking and wallet balance together. Both payment methods return the wallet balance. A wallet payment reduces it. A simulated card payment leaves it unchanged.

## Nhìn vào log nào?

Request có {v, id, op, data}. Reply có {v, id, ok, code, data}. v = phiên bản 1, id = số request tăng trên kết nối, op = lệnh, ok = thành công hay thất bại, code = kết quả. key giữ nguyên khi thử lại cùng giao dịch. Dấu ? dưới đây là trường tùy chọn. Dấu [] là mảng nằm trong một message. Bốn byte đầu là độ dài phần JSON UTF-8, không tính chính bốn byte này. Parser đọc theo tên trường và cấp object.

| Lệnh | data gửi | data nhận khi thành công |
|---|---|---|
| REGISTER | username, password, email? | accountId, balanceVnd |
| LOGIN | username, password, push? | accountId, balanceVnd |
| SEARCH | from, to, departDate, returnDate?, pax, cabin, sort | offers[] |
| HOLD | offerId, passengers[], key | bookingId, status, totalVnd, expiresAt |
| PAY mua mới | bookingId, method, scenario, key | bookingId, status, ticketCodes[], tickets[] và ba trường ví |
| LIST_BOOKINGS | {} | bookings[] |
| GET_TICKET | code | Vé đầy đủ |
| GET_INBOX | {} | items[] |
| PAY đổi đắt hơn | bookingId, offerId, deltaVnd, method, scenario, key, passengers[]? | Kết quả đổi vé, method, tickets[] |
| CHANGE | bookingId, offerId, key, deltaVnd?, passengers[]? | Kết quả đổi vé |
| CANCEL | bookingId, key | bookingId, status, refundVnd và ba trường ví |
| LOGOUT | {} | {} |

- Ba trường ví là balanceVnd, walletDebitVnd và walletRefundVnd. Kết quả đổi vé có cả ba trường này cùng bookingId, status, cabin, previousTotalVnd, totalVnd, deltaVnd, chargedVnd, refundVnd, ticketCodes[], itinerary[].
- offers[] gồm offerId, cabin, totalVnd, availablePax, itinerary[]. pax là số hành khách. passengers[] ví dụ [{"fullName":"Nguyen An"}]. ticketCodes[] ví dụ ["T-4-1"].
- bookings[] gồm bookingId, status, cabin, totalVnd, expiresAt, ticketCodes[], itinerary[]. Mỗi vé gồm code, bookingId, cabin, status, totalVnd, currency, issuedAt, itinerary[], passenger, fareVnd. Mỗi chặng có flightId, airline, flightNumber, from, to, departAt, arriveAt, flightStatus.
- items[] chứa sự kiện đã lưu. Bản tin push {v, event, eventId, createdAt, data} không cần request. DELAY và SCHEDULE_CHANGED gửi flightId, flightNumber, oldDepartAt, oldArriveAt, newDepartAt, newArriveAt. FLIGHT_CANCELLED gửi flightId, flightNumber, departAt.
- Compare và Print xử lý tại client. Email do worker đọc dữ liệu PostgreSQL khoảng 2 giây một lần, gửi qua SMTP/TLS cổng 465. SMTP chấp nhận thư chưa chứng minh thư đã vào Inbox. Kiểm tra hộp thư thật.

## Demo lỗi tùy thời gian

Ưu tiên AUTH_REQUIRED, SOLD_OUT và PAYMENT_DECLINED. Thử Decline trước khi Approve trong cùng thời hạn giữ vé. Chỉ dùng kịch bản sau thay cho lần Approve bình thường nếu muốn thử mất mạng.

1. Ngay trước PAY, server gõ delaypay once 10 drop. A chọn Wallet → Approve → Pay now đúng một lần.
2. Chờ ngắt kết nối. Dùng cùng máy, profile và tài khoản để Connect → Login → Retry pending.
3. So sánh key, mã vé và số dư 18.900.000. Không tạo booking mới. Nếu đã nhận PAYMENT_DECLINED thì đó là từ chối rõ ràng, lần thanh toán mới cần key mới.

### Đối chiếu 20 mã lỗi với các bài kiểm thử đã chạy

Đã đối chiếu kết quả cũ và mã kiểm thử, không chạy lại trong lần chỉnh tài liệu. 16 mã đầu thuộc error_matrix.py. Bốn mã cuối có test riêng. Đây là độ phủ theo mã lỗi, không phải mọi tổ hợp dữ liệu hay mọi thao tác trên GUI. Khi có phản hồi lỗi thông thường, kiểm tra ok=false, code và data={}.

| Mã | Tình huống thử | Xử lý |
|---|---|---|
| AUTH_REQUIRED | Khách xem booking | Login |
| BAD_REQUEST | pax sai kiểu hoặc trường sai | Sửa dữ liệu, tăng id |
| BUSY | Test giữ khóa DB | Chờ, thử lại cùng key |
| FLIGHT_UNAVAILABLE | Chuyến bị hủy sau khi tìm | Chọn chuyến khác |
| HOLD_EXPIRED | Quá 5 phút giữ chỗ | Tìm và giữ lại |
| INVALID_CREDENTIALS | Mật khẩu sai nhưng đủ độ dài | Nhập lại |
| KEY_REUSE | Dùng lại key với dữ liệu khác | Khôi phục yêu cầu cũ hoặc tạo key mới cho việc mới |
| NOT_FOUND | B đọc vé của A | Dùng mã vé của chính mình |
| PAYMENT_DECLINED | Chọn Decline | Thử lại bằng key mới |
| PRICE_CHANGED | Chênh lệch không khớp | Xác nhận giá mới |
| SOLD_OUT | B giữ ghế sau A | Chọn chuyến khác |
| STALE_OFFER | Dùng offer của phiên khác | SEARCH lại |
| STATE_CONFLICT | Hủy đơn đã hủy | Xem trạng thái hiện tại |
| UNKNOWN_OP | Test gửi FAKE_OP | Dùng đúng lệnh |
| UNSUPPORTED_VERSION | Gửi v=2 | Kết nối lại với v=1 |
| USER_EXISTS | Đăng ký trùng tên khi chưa login | Đổi tên |
| PAYMENT_REQUIRED | Dùng CHANGE để đổi đắt hơn, final_checks.py | Gửi PAY |
| RESULT_TOO_LARGE | Inbox quá giới hạn, final_checks.py | Giảm dữ liệu demo, không nhận danh sách bị cắt |
| INSUFFICIENT_FUNDS | Trả ví vượt số dư, wallet_check.py | Dùng Card hoặc chọn vé rẻ hơn |
| INTERNAL_ERROR | Giả lập lỗi xử lý mật khẩu trong FailureCheck.java | Kiểm tra server và trạng thái trước khi thử lại |

**10 ca đóng socket được kiểm thử riêng:** độ dài 0, quá giới hạn, thiếu header, thiếu body, UTF-8 lỗi, JSON lỗi, BOM, trùng op trong JSON, thừa giá trị sau JSON, id không dùng được. Không chờ một JSON báo lỗi ở những ca này. GUI có thể chặn dữ liệu sai trước khi gửi. Không cần sửa code hoặc làm hỏng DB khi trình bày.

## Lời nói tiếng Anh theo 9 trang

**Slide 1** — We are Duong Anh Quan and Dang Trong Van. We will show our flight booking system on two computers. We will follow a passenger from a search to a ticket, then show how we handle a flight change.

**Slide 2** — The client runs on one computer. It sends a request over TCP to the server on the other computer. Only the server side talks to PostgreSQL. For example, the server checks the fare, updates the wallet and saves the booking through JDBC. The client displays the balance in the reply.

**Slide 3** — The first four bytes give the number of bytes in the JSON body. We read that many bytes. The JSON parser finds each field by name. Version one is our protocol. Request eight asks for my bookings. It needs no extra fields. The server copies ID eight. The guest has not signed in, so ok is false, the code is AUTH_REQUIRED and data is empty. TX means sent and RX means received. Compare both original messages in the two logs.

**Slide 4** — The empty object means this command needs no input. A guest gets AUTH_REQUIRED. I register with my username, password and email. The server gives me my account ID and wallet balance. The wallet starts with twenty million dong. Login connects this account to the socket and enables alerts. Another account cannot read my tickets.

**Slide 5** — I send the route, date, passenger count, cabin and sort order. Pax is the passenger count. A return date is optional. The server sends all offers in one list. I select three airlines. The client compares prices and times locally. QH603 leaves two and a half hours later than VN601 and costs a hundred thousand dong more.

**Slide 6** — A holds VN601 with an offer ID, a list of names and a key. The reply gives the booking ID, price and time limit. B tries the same flight and sees SOLD_OUT. A sends the booking ID, wallet method, approval and a new key. The server returns codes and full tickets. It deducts 1,100,000 dong. The balance is now 18,900,000. A card payment would return the same balance as before.

**Slide 7** — I request my bookings with empty data and use a code to open a ticket. I compare it with the email. The mail worker reads saved receipts and sends mail through Gmail using SMTP over TLS. I open the inbox with an empty object. Each item is a saved event. The ticket email arrives even if I do not open this inbox.

**Slide 8** — I open the ticket and show the print dialog. I choose QH603 and pay the difference. A refused payment keeps the old ticket. I send the price difference and new offer. I can include a new passenger list. The cheaper flight returns fifty thousand dong. Cancellation returns the rest. Logout uses empty data. I stay signed in for the flight alerts.

**Slide 9** — I buy QH603 with a simulated card. The operator delays it by thirty minutes, then sets a new departure for January thirty-first at two thirty. The new arrival is four forty. I show the event ID and the old and new times. No request is needed. I cancel the flight last. I check the ticket, email and inbox, then log out.