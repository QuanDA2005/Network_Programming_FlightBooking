# ATB | Online Flight Ticket Booking

Giải nén toàn bộ thư mục. Mở **ATB.cmd** mỗi lần cần thêm một cửa sổ. Giữ nguyên thư mục app cùng cấp. Chương trình đã biên dịch cho Windows x64. Không cần build trước khi demo.

Xem DEMO.md để chạy kịch bản cuối. Ví khởi điểm 20.000.000 VND. HOLD chỉ giữ chỗ. PAY thành công bằng ví mới trừ tiền. Đổi rẻ hơn hoặc hủy sẽ hoàn về ví tối đa phần đã trả bằng ví. Lệnh schedule dùng ngày và giờ Việt Nam, giữ nguyên thời lượng bay.

## Chạy nhanh

1. Máy chủ chọn **1 – Server**. Chọn N để thử offline với thư .eml hoặc Y để gửi email thật. Nhấn Enter nếu chạy một máy, hoặc nhập IPv4 LAN của máy chủ nếu demo hai máy. Với Y, làm theo mục Email bên dưới. Đợi dòng Server console. Giữ cửa sổ này mở để gõ flights, delay, schedule, cancel. Gõ quit khi kết thúc.
2. Máy khách mở ATB.cmd chọn **2 – GUI** hoặc **3 – Terminal**. Dùng cùng IP như bước 1. Chọn A cho cửa sổ đầu, B cho cửa sổ thứ hai. Đăng nhập bằng demo_a hoặc demo_b, mật khẩu DemoPass123!
3. Máy chủ mở thêm ATB.cmd chọn **4 – Server log** để xem bảng bản tin. Cửa sổ này chỉ hiển thị. Trên GUI nhấn Protocol log. Trên Terminal mở thêm ATB.cmd, chọn T rồi 2 hoặc 3 để xem bản tin của A hoặc B.
4. Chọn **T – Tools** khi cần log gốc, chạy demo tự động, biên dịch hoặc kiểm thử. Chọn X để thoát menu.

Bản sạch tạo DB mới khi chạy lần đầu. Chế độ N dùng atb_lab, Y dùng mail_demo. Dữ liệu lưu trong app/data. Mọi đường dẫn data/ bên dưới tính từ app/. Dùng tài khoản giả vì log chứa email và mật khẩu demo nguyên văn. Không dùng mật khẩu Gmail trong ứng dụng đặt vé. Không chia sẻ thư mục đã chạy có chứa dữ liệu cá nhân.

## Yêu cầu

- Server cần Java 17+, Python 3.10+ và PostgreSQL với initdb, pg_ctl, psql trong PATH. Cổng mặc định 5051. Không chạy hai server cùng thư mục.
- GUI và bảng log cần Java 17 x64, đã kèm JavaFX. Máy khách chỉ chạy Terminal không cần Java hoặc Python.
- Build cần JDK 17 và MinGW-w64 GCC. Kiểm thử giao diện cần desktop Windows. Tools → 4 tạo đơn thử trên server localhost đang chạy, nên dùng DB thử.

## Hai máy hoặc VS Code Terminal

Hai máy cùng mạng LAN, giải nén cùng một ZIP. Xem IPv4 bằng ipconfig trên máy chủ. Thay IP ví dụ bằng IP thật. Mỗi dòng mở trong một terminal riêng ở thư mục chứa ATB.cmd.

Máy chủ dùng hai lệnh sau. Thay server bằng mail nếu cần SMTP, dùng tên DB riêng.

    .\ATB.cmd server 192.168.1.20 5051 final01
    .\ATB.cmd log

Máy khách chọn một hoặc cả hai lệnh sau.

    .\ATB.cmd gui 192.168.1.20 5051 a
    .\ATB.cmd cli 192.168.1.20 5051 b

Nếu lỗi, thử Test-NetConnection 192.168.1.20 -Port 5051 trên máy khách. Chỉ dùng mạng tin cậy vì TCP ATB/1 chưa mã hóa. PostgreSQL chỉ nghe loopback. Không mở cổng DB.

## So sánh chuyến bay

Client kết nối TCP nhưng chỉ gửi SEARCH khi bấm Find flights hoặc chọn mục 3 ở Terminal. Các tuyến mẫu trên màn hình là gợi ý cố định. Đăng nhập trước khi tìm nếu muốn đặt vé ngay. Trong My bookings → Change cũng cần bấm Find flights.

- GUI · Chọn 2–3 ô bên trái kết quả rồi bấm Compare. Chọn Select để đặt, Change để đổi hoặc Back to results để quay lại. Với vé khứ hồi, mỗi cột chứa cả chiều đi và về.
- Terminal · Chọn 15, nhập số lựa chọn (2 hoặc 3), rồi nhập lần lượt số dòng khác nhau của cùng lần tìm.
- Chênh lệch bằng tổng giá của từng phương án trừ tổng thấp nhất trong nhóm đã chọn, kể cả phương án hết chỗ. Thời lượng tính riêng từng chặng. Dữ liệu lấy từ lần tìm gần nhất. Compare không gọi server. Tìm lại để cập nhật. Server kiểm tra ghế và giá khi HOLD, CHANGE hoặc PAY.
- Máy chủ · Gõ flights trong cửa sổ ATB SERVER để xem toàn bộ lịch hiện tại. Bảng Server log chỉ để đọc.

## Thao tác GUI

1. Chọn 1 ở máy chủ, sau đó chọn 4 trong cửa sổ khác.
2. Chọn 2 ở máy khách. Kiểm tra IP và cổng.
3. Mở Protocol log để xem TX/RX riêng. Tệp đầy đủ ở data/gui-a/client.log (hoặc gui-b). Log có mật khẩu. Chỉ dùng tài khoản giả. Giao diện giao tiếp cục bộ với tiến trình C qua stdin/stdout. Client C gửi ATB/1 qua socket TCP và ghi nguyên bản tin trước khi gửi, ngay sau khi nhận. Cửa sổ log đọc lại file mỗi 250 ms.
4. Sign in → demo_a / DemoPass123! → Log in. Nút Register tạo tài khoản mới. Bấm tên tài khoản để đăng xuất.
5. Search → chọn ngày YYYY-MM-DD hoặc dùng lịch → Find flights → Select → nhập tên từng khách → Hold seats → chọn Card/Wallet và Approve/Decline → Pay now. Current ticket hiển thị vé hiện tại với một nút Print ticket. Không có giao dịch tiền thật.
6. My bookings hiển thị mới nhất trước. Bấm mã vé, Pay, Change hoặc Cancel. Khi đổi có thể sửa tuyến, ngày, chiều về, hạng và số khách. Bấm Find flights rồi chọn Change, xem tổng mới và xác nhận chênh lệch. Nếu đổi số khách, nhập lại tất cả tên rồi bấm Review change. Ví dụ VN217 ↔ VJ125 nếu còn ghế. Ticket tra cứu trực tiếp T-1-1. Inbox → Refresh sau khi thay đổi chuyến tại console server. Retry pending chỉ dùng khi còn thao tác ghi chưa rõ kết quả, trên đúng máy, slot, server, DB và tài khoản ban đầu.
7. Danh sách tự tải tiếp khi còn dữ liệu. Inbox nhớ ID cuối trong phiên. Đăng xuất hoặc kết nối lại sẽ xóa bộ nhớ này.
## Thử đủ chức năng với DB mới

1. Chọn 7 khi chưa login để thấy AUTH_REQUIRED. Chọn 1 đăng ký test_final với DemoPass123! (12 ký tự). Nhấn Enter ở Email nếu không muốn nhận thư. Thử đăng ký trùng, mật khẩu ngắn. Chọn 2 đăng nhập demo_a / DemoPass123! hoặc demo_b cùng mật khẩu ở client b.
2. Chọn 3, Enter 7 lần. Chọn 15 → 3 → 1 → 2 → 3 để so sánh ba kết quả. Mục 5 và 9 vẫn dùng số dòng gốc. 4 xem lại hoặc chuyển trang cục bộ. Đối chiếu TX bên gửi với RX bên nhận trong hai log. 4 byte đầu là độ dài JSON UTF-8 theo byte, big-endian. TX in trước gửi, RX in khi nhận đủ và trước parse. Dữ liệu hiển thị giờ Việt Nam, bản tin gốc dùng UTC.
3. Thử SGN → DAD ngày 2030-01-18 với PRICE rồi DEPARTURE để thấy thứ tự đổi. Khứ hồi HAN → SGN 2030-01-15 về 2030-01-20, 2 người BUSINESS. Chọn cặp VJ125/VN216 sẽ có tổng 8.500.000 VND. Ngày đi 2030-01-16 không có kết quả, 2030-02-30 trả BAD_REQUEST.
4. Tìm mặc định lại. Chọn 5, nhập số dòng VJ125 (thường là 2), nhập tên. Client dùng offerId từ dòng đã chọn, server trả bookingId, ví dụ 4. Báo giá và giữ chỗ có hạn 5 phút riêng. Chọn 6, nhập bookingId, 2 rồi 2 để thử ví bị từ chối. Chọn lại 6, cùng bookingId, 1 rồi 1 để duyệt thẻ. Thử thêm ví thành công với booking khác bằng 2 rồi 1. Không dùng tiền thật.
5. Chọn 7 xem lịch sử từ cũ đến mới. Chọn 11 để xem toàn bộ Inbox. Chọn 8 nhập mã như T-4-1, kiểm tra tên, chuyến, hành trình, giờ, hạng, trạng thái, ngày phát hành và tổng booking. Gõ y để mở hộp thoại in Windows hoặc Enter để bỏ qua. demo_b tra vé demo_a phải thấy NOT_FOUND. Với demo_a thử T-1-1 còn hiệu lực, T-2-1 đã hủy, thanh toán booking 3 sẽ báo HOLD_EXPIRED.
6. Chọn 9, nhập bookingId rồi số dòng chuyến thay thế từ tìm kiếm mới nhất. Chọn 3 tìm hành trình mới trước khi chọn 9. Nếu đổi số khách, nhập đủ danh sách mới. Xem chênh lệch và gõ y để đồng ý. Nếu cần trả thêm, chọn 1 thẻ hoặc 2 ví rồi 1 duyệt hoặc 2 từ chối. VN601 → QH603 ngày 2030-01-30 thu thêm 100.000 VND với một khách Economy. Chọn 8 kiểm tra lại.
7. Trên server nhập flights, rồi lần lượt delay 101 30, schedule 101 2030-01-16 14:30, cancel 101 nếu khách hiện đi VN217. Đợi cảnh báo tự hiện rồi chọn 11 để đối chiếu. Kiểm tra tài khoản không liên quan. Vé bị ảnh hưởng hiện DISRUPTED. Chọn 10 và bookingId để hủy, kiểm tra hoàn mô phỏng, sau đó 8 thấy VOID. Nếu hủy khi chỉ giữ chỗ, hoàn 0.
8. Chọn 12 đăng xuất. 13 kết nối lại, dùng 2 đăng nhập. Nếu mất phản hồi thao tác ghi, dùng 14 sau khi đăng nhập đúng tài khoản trên cùng server và DB. Gửi lại cùng key và dữ liệu, id theo kết nối mới. Dùng 7 kiểm tra trạng thái hiện tại vì kết quả retry là kết quả của thao tác ban đầu. Tránh đổi DB khi còn pending.
9. Với DB sạch khác, hai client cùng tìm mặc định, cùng chọn 5 cho VN217 còn một ghế. Chỉ một bên thành công. Bên kia nhận SOLD_OUT.

## Email

Mặc định lưu thư .eml tại data/mail/<tên DB>/user-demo_a/ trên máy server sau thanh toán, thường trong vài giây. Mở bằng ứng dụng đọc email. Đây là bản thư tại chỗ, chưa gửi ra Internet. PAY và mục 11 (Inbox) trả cả ticketCodes và tickets. Mỗi vé trong tickets có mã vé, bookingId, tên khách, hạng ghế, trạng thái, giá từng khách, tổng tiền nhóm, đơn vị tiền, lúc phát hành và từng chặng (hãng, số hiệu, sân bay, giờ đi/đến và tình trạng chuyến). Thông báo TICKET_ISSUED lưu thông tin lúc phát hành. Thư cũ thiếu chi tiết được bổ sung từ dữ liệu hiện tại và có nhãn Current ticket details. Cập nhật cả hai máy bằng cùng bản ZIP. Thư phản ánh lúc phát hành, xem trạng thái mới nhất bằng 8 và 11.

### Gửi email thật từ server

1. Dùng Gmail của nhóm, bật xác minh hai bước và tạo [mật khẩu ứng dụng](https://myaccount.google.com/apppasswords). Tài khoản trường có thể bị hạn chế. Không dùng mật khẩu Gmail thường, không gửi mật khẩu qua chat hay qua client.
2. Dừng server cũ bằng quit. Mở **ATB.cmd → 1 → Y**. Nếu demo hai máy, chạy trên server với IP LAN thực tế và tên DB mới, ví dụ

       .\ATB.cmd mail 192.168.1.20 5051 mail01

3. Enter hai lần chọn Gmail và 465. Nhập Gmail gửi. Tại Send to addresses supplied at registration nhập y để bật email cho tài khoản mới. Legacy username cho phép gán thủ công tài khoản cũ chưa có email. Gõ dấu - để bỏ qua hoặc Enter chọn demo_a rồi nhập hộp thư nhận và n. Nhập mật khẩu ứng dụng ở ô ẩn, xác nhận YES. Nếu đã gán tài khoản cũ, y gửi thư thử.
4. Khi đăng ký, điền email mình quản lý sau mật khẩu, hoặc để trống để chỉ dùng Inbox. REGISTER gửi data gồm username, password và email tùy chọn. Server kiểm tra định dạng email, trả BAD_REQUEST nếu sai. PostgreSQL lưu email theo tài khoản. LOGIN không cần email. Khi thanh toán thành công và khi chuyến bị trễ, đổi lịch hoặc hủy, hệ thống lấy địa chỉ theo chủ đơn. Tài khoản có email không dùng địa chỉ gán thủ công. Chế độ 1 → N luôn chỉ lưu .eml. Dùng bản mới trên cả server và client.
   
   Chỉ dùng mạng lab và người thử tin cậy. Email chưa được xác minh quyền sở hữu, hiển thị trong log như mật khẩu demo. Kiểm tra kỹ địa chỉ trước khi đăng ký. Không đưa mật khẩu ứng dụng vào client. Cửa sổ ATB SERVER nhận lệnh flights, delay, schedule, cancel, quit. Bảng Protocol log chỉ để đọc.
5. Nếu gửi lỗi, giữ server chạy để thử lại. Khi khởi động lại dùng đúng DB, cùng ánh xạ và chế độ 1 → Y. Thư .eml đánh dấu đã xử lý, kể cả khi dùng chế độ cục bộ. Không xóa dấu này. Không dùng chế độ 1 → N cho DB còn thư đang chờ gửi thật. Có thể trùng thư nếu tiến trình dừng sau khi SMTP nhận nhưng trước khi ghi dấu. SMTP chấp nhận thư chưa chứng minh thư vào Inbox.

## Thử server push khi client đứng yên

Với DB mới, đăng nhập demo_a / DemoPass123! có vé T-1-1. Để client đứng yên, không bấm Refresh. Mở thêm demo_b nếu cần kiểm tra phân quyền. Tại console server gõ từng dòng, dừng để xem cảnh báo mỗi lần. Lệnh cuối hủy chuyến trong DB thử.

    delay 301 30
    schedule 301 2030-01-18 14:30
    cancel 301

Khi LOGIN có push=true trong data, server gửi ngay trên socket đang mở đến phiên bị ảnh hưởng. Quan sát TX server và RX client, dòng FLIGHT ALERT trên terminal hoặc thông báo trên GUI. Khung 4 byte độ dài và JSON như cũ. Body gồm v, event (DELAY, SCHEDULE_CHANGED hoặc FLIGHT_CANCELLED), eventId, createdAt, data. Không có id ghép yêu cầu vì đây là sự kiện chủ động. Nếu mất mạng, đăng nhập lại rồi mở Inbox để lấy lịch sử từ PostgreSQL. Với client cũ không bật push, dùng Inbox.

SEARCH trả offers. LIST_BOOKINGS và GET_INBOX gửi data rỗng {}, nhận bookings hoặc items. Mỗi lần nhận trọn danh sách trong một bản tin. Nếu JSON vượt 65.536 byte, server trả RESULT_TOO_LARGE và vẫn giữ kết nối.

GUI chỉ có nút Print ticket trên vé hiện tại. Terminal chọn 8, nhập mã vé và gõ y để in. Trong hộp thoại in có thể chọn máy in hoặc Microsoft Print to PDF. In tại máy khách, không phát sinh lệnh mới trên mạng.

## Kiểm thử

Chạy .\ATB.cmd test với JDK và công cụ PostgreSQL. Tests tạo DB và thư mục tạm riêng. Bộ chính kiểm tra giao thức, cạnh tranh, mất phản hồi, restart, quyền sở hữu, khung lỗi, 16 mã lỗi qua TCP và INTERNAL_ERROR bằng mô phỏng lỗi hàm băm. launch_check.py chạy lại ATB.cmd với hai profile trên một máy. Kiểm thử SMTP dùng máy nhận TLS trên localhost, cần openssl trong PATH. Kiểm tra dòng SKIP. Không gửi ra Internet. Demo thực tế vẫn cần hai máy, hộp thư được phép dùng và kiểm tra in trên Windows.

## Đối chiếu bản tin

Mở Protocol log ở client và ATB.cmd → 4 ở server. Hai cửa sổ chỉ đọc file log trên máy tương ứng. TX bên gửi khớp RX bên nhận. Cột Body (B) đếm byte của JSON UTF-8, chưa tính 4 byte header. Với nhiều kết nối, đối chiếu cả Conn phía server và ID vì mỗi kết nối có thể bắt đầu lại từ ID 1. Số thứ tự # chỉ là số dòng trong bảng.

- Original hiển thị bản ghi của frame đã chọn từ tệp. Header được biểu diễn bằng hex. JSON gốc nằm giữa dòng ATB và END ATB. Hai dòng đánh dấu chỉ có trong log.
- Fields tách đường dẫn, kiểu và giá trị. Formatted JSON thụt dòng để đọc. Không dùng hai chế độ này để đếm byte. Command trên dòng phản hồi được tra từ yêu cầu tương ứng trong cùng kết nối.
- Chọn một dòng trước đó để dừng tự cuộn. Latest quay lại theo dõi. Tệp vẫn nhận toàn bộ bản tin khi dừng cuộn. Không sử dụng mật khẩu thật khi demo.

## Đổi vé

Cập nhật cả hai máy. Chỉ đổi đơn đã thanh toán của chính mình, chưa khởi hành. Cho phép đổi tuyến, số chặng, hạng ghế và số khách (1–6 theo SEARCH). Hệ thống kiểm tra báo giá, giờ bay và sức chứa, trừ phần ghế của chính đơn cũ khi tính chỗ. Nếu không đổi được, đơn cũ vẫn còn.

Khi giá bằng hoặc thấp hơn, CHANGE gửi bookingId, offerId, key, deltaVnd (tổng mới trừ tổng cũ) và passengers khi cần thay danh sách. Client cũ bỏ deltaVnd được hiểu là đồng ý chênh lệch 0. Server tự tính lại tiền. PRICE_CHANGED chỉ báo giá hoặc chênh lệch không còn khớp. Phản hồi có previousTotalVnd, totalVnd, deltaVnd, chargedVnd, refundVnd, cabin, itinerary, bookingId, status và ticketCodes. Thu và hoàn chỉ mô phỏng, không có số dư ngân hàng. Hủy sau khi đổi hoàn theo tổng mới.

Cùng danh sách khách giữ nguyên mã. Đổi danh sách thì tất cả mã cũ thành VOID, mã mới có trong My bookings, Inbox và thư cấp lại nếu bật gửi email. Email cũ là bản tại thời điểm phát hành. Dùng Ticket để xem hiện trạng.

## Thử tranh ghế cuối

Mở server bằng ATB.cmd mục 1. Mỗi lần khởi động, server chỉ bổ sung các ID 501–503 còn thiếu trong dữ liệu lab. Các vé và thay đổi chuyến trước đó được giữ nguyên. Tìm HAN → SGN ngày 2030-01-19, một chiều, ECONOMY, một người. VN221 (501) lúc 08:00, VJ129 (502) lúc 11:00 và QH215 (503) lúc 15:00 đều có một ghế ban đầu. Hai tài khoản tìm trước, cùng chọn một chuyến. Người giữ trước nhận HELD, người sau nhận SOLD_OUT. Hủy booking đang giữ để dùng lại ghế.

Cửa sổ server in nguyên TX/RX và lưu app/data/server.log. Mở thêm ATB.cmd mục 4 trên cùng máy để xem bảng. Chỉ dùng mật khẩu thử nghiệm.

## Thanh toán phần chênh lệch

Dùng cùng bản cập nhật trên máy chủ và máy khách. My bookings → Change → chọn vé đắt hơn → chọn Card hoặc Wallet và Approve hoặc Decline → Pay now. Keep current ticket quay lại và giữ vé cũ. Terminal dùng mục 9, xác nhận rồi chọn phương thức và kết quả. Nếu từ chối, thực hiện lại mục 9 để thử lại.

PAY cho vé mới dùng bookingId, method, scenario, key. PAY cho đổi vé đắt hơn gửi thêm offerId và deltaVnd dương, kèm passengers nếu đổi nhóm. Đây là một lệnh duy nhất cho thanh toán và đổi vé. Server kiểm tra lại giá và ghế trước khi chấp nhận. CHANGE với chênh lệch dương bị từ chối bằng PAYMENT_REQUIRED. PAYMENT_DECLINED giữ nguyên vé cũ. Phê duyệt trả dữ liệu đổi vé cùng method và tickets. Ví mô phỏng trừ số dư trong PostgreSQL. Thẻ mô phỏng không trừ ví. Nếu mất phản hồi, dùng Retry pending. Nếu có kết quả từ chối và muốn thử lại, lần thanh toán mới có key mới.

## Log và lệnh vận hành

ATB.cmd → 4 mở Formatted JSON mặc định. Original chứa bản tin gốc. Console mục 1 in TX/RX gốc, sau đó thêm bản trình bày dễ đọc. Gõ pretty off để ẩn bản trình bày, pretty on để bật lại. Tệp data/server.log chỉ ghi bản gốc kèm thông tin frame.

flights, delay, schedule, delaypay, cancel, pretty và quit là lệnh cục bộ trên máy chủ. Khi lưu thay đổi chuyến bay, server gửi event cho các phiên đăng nhập có bật push và bị ảnh hưởng. CANCEL của client chỉ hủy một booking.
