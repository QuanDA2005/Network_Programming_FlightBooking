# ATB/1 trên PostgreSQL

Bản dùng để demo với cô. C client và Java server tiếp tục trao đổi bản tin ATB/1 qua TCP. Java đọc và ghi trạng thái qua pgJDBC vào PostgreSQL. Hai cửa sổ vẫn hiện header 4 byte và body gốc để đối chiếu.

## Mở lab

Máy server cần Windows, Java 17, Python 3 và PostgreSQL bin trên PATH. Trên máy đang làm đã có PostgreSQL 17. Máy client Windows x64 chạy exe đóng gói sẵn.

1. Bấm đúp **4-Start-Lab.cmd**. Lần đầu nút này khởi tạo một PostgreSQL lab tại data/pg-local, chỉ lắng nghe nội bộ ở cổng 55432. Launcher tạo database atb_lab. Java tạo bảng và nạp dữ liệu mẫu nếu database còn trống. Chờ **PORT 5051** và **Database: PostgreSQL**.
2. Bấm đúp **5-Open-Lab-Client.cmd**. Chọn **2 Login**, nhập **demo_a** và **DemoPass123!**. Tài khoản thử quyền là **demo_b**, cùng mật khẩu mẫu.
3. Chọn **7 My bookings** rồi Enter. Chọn **8 View/print ticket**, nhập T-1-1 và y để xuất file. Chọn **6 Pay**, nhập bookingId 3 rồi Enter hai lần để thấy HOLD_EXPIRED.
4. Mở [TEST-GUIDE.md](TEST-GUIDE.md) để có giá trị điền cụ thể cho 12 lệnh và bảng các đường lỗi. Bấm **6-Run-Checks.cmd** để chạy cả bộ kiểm tra trên một PostgreSQL tạm riêng.

Tắt lab bằng Ctrl+C trong cửa sổ server để launcher dừng Java và PostgreSQL lab. Nếu đã đóng cửa sổ đột ngột và PostgreSQL lab vẫn chạy, chạy lệnh sau trong thư mục project rồi mở lại lab:

```powershell
pg_ctl -D .\data\pg-local\pgdata -m fast stop
```

Để tập lại dữ liệu mẫu, đóng lab và đặt tên database khác:

```powershell
.\4-Start-Lab.cmd 127.0.0.1 5051 atb_lab2
```

Nếu đang có server ATB khác dùng cổng 5051, chọn cổng khác ở cả hai đầu, ví dụ 5052. **1-Start-Server.cmd** chạy database riêng tên atb1 trên 5050, chỉ seed lịch bay mặc định. Dùng **3-Run-Demo.cmd** với bản đó để tự đi qua luồng đặt vé và hiện bản tin gốc.

## Kiểm tra đúng backend

Trong pgAdmin hoặc psql, dùng đúng database của lab và chạy:

```sql
SELECT version(), current_database();
SELECT id, octet_length(body) FROM snapshot;
```

Java lưu ở bảng snapshot trên PostgreSQL. Cột body là JSON UTF-8 lưu dưới kiểu TEXT để giữ cách đọc snapshot hiện có. Một câu UPSERT nguyên tử lưu thay đổi booking và kết quả retry cùng nhau. PostgreSQL cấp advisory lock theo kết nối JDBC để một Java server giữ quyền ghi snapshot tại một thời điểm. Bộ kiểm thử cũng giữ row lock từ một kết nối PostgreSQL khác để kiểm BUSY.

Nếu dùng PostgreSQL có sẵn do bạn quản lý, tạo database riêng và một role sở hữu database đó. Trên máy server đặt các biến môi trường ATB_DB_URL dạng jdbc:postgresql://127.0.0.1:5432/atb_lab, ATB_DB_USER và ATB_DB_PASSWORD bằng thông tin đã cấu hình. Đặt thêm ATB_DB_SEED thành đường dẫn tuyệt đối của lab/seed.json nếu muốn nạp tài khoản và vé mẫu lần đầu. Chạy từ thư mục project:

```powershell
java -cp "build;lib/*" Server 127.0.0.1 5051 --trace
```

Các file pg-admin.pass và pg-app.pass do launcher tạo tại data/pg-local là thông tin của cluster lab trên máy bạn. Khi chép project, dùng ZIP đóng gói cùng seed.json. Máy mới tự tạo cluster và thông tin riêng.

## Hai máy

Máy A chạy 4-Start-Lab.cmd với IPv4 LAN của máy Java và cổng ATB 5051. Máy B chạy 5-Open-Lab-Client.cmd với cùng IPv4 và cổng. Ví dụ ở máy A:

```powershell
.\4-Start-Lab.cmd 192.168.1.90 5051
```

Ở máy B:

```powershell
Test-NetConnection 192.168.1.90 -Port 5051
.\5-Open-Lab-Client.cmd 192.168.1.90 5051
```

Thay địa chỉ ví dụ bằng IPv4 hiện tại của máy A. Máy B kết nối cổng ATB của Java. PostgreSQL lắng nghe nội bộ trên máy A. Chỉ dùng dữ liệu và tài khoản thử nghiệm khi mở trace.

## Biên dịch lại Java khi đổi mã

```powershell
javac -encoding UTF-8 -cp "lib/*" -d build server/Server.java server/Wire.java server/Booking.java server/Store.java
```

Thanh toán, hoàn tiền và giao mã qua inbox tiếp tục mô phỏng theo phạm vi đồ án. Bộ test lỗi bao gồm các mã có thể tái hiện bằng dữ liệu mẫu. INTERNAL_ERROR cho lỗi nội bộ vẫn cần một ca tái hiện riêng.

Tham khảo [pgJDBC](https://jdbc.postgresql.org/documentation/use/), [PostgreSQL advisory locks](https://www.postgresql.org/docs/17/functions-admin.html#FUNCTIONS-ADVISORY-LOCKS) và [SQLSTATE](https://www.postgresql.org/docs/17/errcodes-appendix.html).
