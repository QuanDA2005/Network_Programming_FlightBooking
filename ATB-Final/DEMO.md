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

**8–11 phút · Trang 6.** A chọn VN601, tên Nguyen An, HOLD. Dừng ở màn thanh toán để chỉ ra số dư không đổi. B chọn chính VN601 từ kết quả cũ và HOLD → SOLD_OUT. A chọn Wallet và Decline → PAYMENT_DECLINED. Giữ đơn này, chuyển ngay sang bước sau trong thời hạn 5 phút.

**11–14 phút · Trang 7.** Trước khi A chọn Wallet và Approve, server gõ:

    delaypay once 10 drop

A bấm Pay now một lần. Server lưu thanh toán và ngắt kết nối sau 10 giây trước khi trả lời. A dùng lại đúng profile, Connect, đăng nhập cùng tài khoản rồi Retry pending. Đối chiếu key cũ, cùng mã vé, ví còn 18.900.000. Mở Gmail và Inbox xem mã, tên, hành trình, giờ, giá và trạng thái. Nếu đã thanh toán thành công bình thường ở trang 6 thì không thanh toán lại, dùng một đơn khác cho thử nghiệm này.

Muốn chỉ làm chậm phản hồi, dùng delaypay once 10. Chỉ tác động một PAY thành công kế tiếp. delaypay 0 bỏ chế độ chờ chưa kích hoạt. Không cần reset sau khi đã chạy.

**14–18 phút · Trang 8.** My bookings → mở vé, kiểm tra GET_TICKET, Print ticket và chọn Microsoft Print to PDF. Change cùng ngày sang QH603 → Wallet, Approve, PAY thêm 100.000, còn 18.800.000. Đổi tiếp sang VJ602 → CHANGE hoàn 50.000, còn 18.850.000. Cancel booking → CANCEL hoàn 1.150.000, ví về 20.000.000, vé VOID. Đối chiếu mã vé hiện tại sau mỗi lần đổi.

**18–23 phút · Trang 9.** Tìm lại QH603 và mua mới bằng Card, Approve. Ví không đổi. Giữ client online. Tại server, nhập từng dòng, đợi thông báo rồi mới nhập dòng kế tiếp.

    delay 603 30
    schedule 603 2030-01-31 14:30
    cancel 603

Giờ Việt Nam. Trễ 30 phút chuyển 09:30–11:40 thành 10:00–12:10. Đổi lịch sang hôm sau cho 14:30–16:40. Kiểm tra DELAY, SCHEDULE_CHANGED, FLIGHT_CANCELLED ở log, Inbox và email. B không có vé chuyến này nên không nhận cảnh báo. Kiểm tra vé DISRUPTED. Hủy chuyến ở server khác hủy đơn của một khách.

**23–25 phút.** Đăng nhập lại xem Inbox để chứng minh lưu bền. Tổng kết và trả lời câu hỏi. Gõ quit trên server khi kết thúc. Lần demo sau dùng thư mục giải nén mới nếu cần đúng dữ liệu ban đầu.
