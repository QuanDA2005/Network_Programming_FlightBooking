# Online Flight Ticket Booking System

IT4062E · Network Programming · Project 7

Ứng dụng đặt vé máy bay qua TCP. Nhóm xây dựng giao thức ATB/1 để tìm chuyến, giữ chỗ, thanh toán mô phỏng và quản lý vé.

## Chạy bản cuối trên Windows x64

1. Tải toàn bộ nhánh main và giải nén. Mở [ATB.cmd](ATB-Final/ATB.cmd) trong thư mục ATB-Final.
2. Máy chủ chọn 1. Chọn N để lưu thư thử tại máy hoặc Y để cấu hình SMTP. Nếu chạy hai máy, nhập IPv4 LAN của máy chủ.
3. Máy khách chọn 2 cho JavaFX hoặc 3 cho Terminal. Kết nối đến IP máy chủ qua TCP 5051. Chọn 4 trên máy chủ để xem log.
4. Tìm HAN → SGN ngày 30/01/2030, một hành khách, Economy. Dùng lệnh quit để đóng server.

Máy chủ cần Java 17+, Python 3.10+ và PostgreSQL. GUI cần Java 17 x64. Xem [hướng dẫn cài đặt và kiểm thử](ATB-Final/README.md). Chỉ dùng tài khoản thử trên mạng tin cậy vì log ATB/1 hiển thị cả mật khẩu demo. Không đưa thông tin SMTP thật vào repository.

## Tài liệu cuối kỳ

- [Báo cáo PDF](docs/04-final/ATB-Report.pdf) · [Word](docs/04-final/ATB-Report.docx) · [Slide](docs/04-final/ATB-Protocol-Demo.pptx)
- [Kịch bản và các ca lỗi](docs/04-final/ATB-Demo-All.md) · [Hướng dẫn tương tác](docs/04-final/ATB-Demo.html) (tải file HTML và mở tại máy)
- [Kết quả kiểm thử đã ghi nhận](docs/04-final/Test-results.txt) · [Mã kiểm thử](ATB-Final/app/tests)

## Các mốc của dự án

Ngày trong bảng lấy theo tài liệu lưu trên máy. Lịch sử Git được tổng hợp sau khi kết thúc dự án.

| Mốc | Nội dung | Thư mục |
|---|---|---|
| 20/10/2026 | [Đề xuất ứng dụng](docs/01-proposal/Proposal.pptx) | [01-proposal](docs/01-proposal/) |
| 10/11/2026 | [Thiết kế ATB/1](docs/02-design/01-Round2-Array-Examples.pptx) | [02-design](docs/02-design/) |
| 08/12/2026 | [Demo giao thức và PostgreSQL](docs/03-implementation/03-ATB1-Demo-Checklist-Revised.pptx) | [03-implementation](docs/03-implementation/) |
| 29/12/2026 | [Báo cáo cuối kỳ](docs/04-final/ATB-Protocol-Demo.pptx) | [04-final](docs/04-final/) |

[Khảo sát thiết kế](docs/02-design/08-Survey-and-Critique.md) · [Sơ đồ Mermaid](docs/02-design/05-Mermaid-Diagrams.md)

Mốc triển khai bao gồm [demo giải mã ngày 29/11](docs/03-implementation/protocol/) và [bản PostgreSQL đầu tháng 12](docs/03-implementation/ATB1-PostgreSQL/). Các thông số giao thức trong tài liệu cũ phản ánh từng giai đoạn.
