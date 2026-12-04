# TODO – những việc còn lại để hoàn thành MotNgum POS

Trạng thái hiện tại: code chạy được và có test tự động (12 test Kotlin, 10 test Python, CI xanh),
nhưng **chưa thử trên tablet thật, máy in thật và màn hình GrabMerchant thật**. Phần quan trọng nhất
còn lại là kiểm thử thực tế và chỉnh theo kết quả.

Ký hiệu: 👤 = chủ quán làm / cung cấp · 💻 = lập trình

---

## P0 – Bắt buộc trước khi dùng bán hàng thật

### Thông tin cần chủ quán cung cấp
- [ ] 👤 **Chuẩn bị máy Android** chạy GrabMerchant (video mẫu quay trên iPhone – iOS không cho đọc thông báo/màn hình
      app khác). Kiểm tra GrabMerchant cho đăng nhập thêm 1 máy (tài khoản nhân viên/thu ngân)
- [x] 💻 Chọn nhanh khổ tem 50×30 / 40×30 trên app (nút 📏 ở màn hình chính + Cài đặt)
- [ ] 👤 Xác nhận khổ tem đang mua — mặc định 50 × 30 × 2 mm (khổ phổ biến nhất cho tem ly trà sữa);
      nếu dùng khổ khác (40×25, 50×35, 37×30…) thì nhập lại trong Cài đặt
- [ ] 👤 Model tablet/điện thoại + phiên bản Android
- [ ] 👤 IP của máy in XP-365B (in trang self-test) và đặt IP cố định trong router

> Làm theo kịch bản [docs/TEST_PLAN.md](docs/TEST_PLAN.md) và ghi kết quả vào bảng cuối file.

### Thử máy in thật (XP-365B qua LAN)
- [ ] 👤 Chuyển máy in sang chế độ in tem, cắm LAN, nhập IP trong app → **Căn khe tem** → **In thử**
- [ ] 💻 Chỉnh theo tem in ra: tem có bị lệch, ngược chiều (`DIRECTION`), mờ/đậm quá (`DENSITY`) không
- [ ] 💻 Đưa ô chỉnh **độ đậm** và **xoay tem 180°** ra màn hình Cài đặt (độ đậm hiện chỉ có trong code)
- [ ] 💻 Kiểm tra cỡ chữ đọc rõ trên tem thật; tên món dài, nhiều topping có bị cắt không

### Thử với đơn GrabMerchant thật
- [ ] 👤 Cài APK lên tablet, cấp đủ quyền (thông báo, Trợ năng, cài đặt hạn chế, pin không hạn chế)
- [ ] 👤 Mở thêm vài đơn thật đủ kiểu (đã có 1 đơn GF-303) (1 món, nhiều món, có topping, có ghi chú, đơn dài phải cuộn),
      bấm **📄 Chữ gốc → Copy** và gửi lại
- [ ] 💻 Chỉnh `OrderParser.kt` (và `parser.py`) theo chữ thật, thêm từng đơn vào test
- [x] 💻 Mẫu mã đơn theo GrabMerchant Handbook: `GF-567`, `GM-789` + hậu tố loại đơn T/F/M/D/MD
- [x] 💻 Theo video đơn GF-229: ô ghi chú không tên ("ít đá"), dòng "N sản phẩm cho <khách>", bảng
      "Thời gian làm đơn dự kiến" có đồng hồ đếm ngược (lọc trước khi ghép các lần đọc), mẫu thông báo
      "Có đơn hàng mới: GF-xxx"
- [x] 💻 Đối chiếu với đơn Grab **Việt Nam** thật (GF-303): mã `GF-303`; tuỳ chọn dạng *tên nhóm → giá trị → giá*;
      ghi chú dạng `Tên - 'nội dung'`; emoji trong chữ — parser đã xử lý, có test
- [ ] 💻 Kiểm tra tự mở đơn khi có thông báo trên đúng phiên bản Android của tablet
      (Android 14+ hạn chế mở app từ nền; màn hình tắt / đang ở app khác)
- [ ] 💻 Kiểm tra tự cuộn chỉ cuộn danh sách, không bấm nhầm nút Chấp nhận/Từ chối
- [ ] 💻 Kiểm tra GrabMerchant có chặn chụp màn hình không (nếu chặn: tắt tính năng ảnh, chỉ dùng chữ)
- [ ] 💻 Kiểm tra mã đơn Grab dùng lại trong ngày có làm gộp nhầm 2 đơn khác nhau không

### Chạy thử ca bán thật
- [ ] 👤 Chạy song song với cách làm cũ 1–2 ca, ghi lại đơn nào in sai / thiếu / trùng
- [ ] 💻 Sửa các lỗi phát hiện được

---

## P1 – Ổn định để dùng hằng ngày

- [ ] 💻 **Khoá ký APK cố định** (lưu trong GitHub Secrets) để cập nhật bằng cách cài đè,
      không phải gỡ app và cấp quyền lại
- [x] 💻 **Báo hết giấy / mở nắp / mất kết nối** (chuông + thông báo), tự in lại đơn chưa ra tem khi máy sẵn sàng
- [ ] 👤 Xác nhận bit trạng thái trên XP-365B thật (kịch bản B10 trong docs/TEST_PLAN.md)
- [ ] 💻 **Cảnh báo khi app ngừng theo dõi đơn**: Trợ năng hoặc quyền thông báo bị hệ thống tắt
- [x] 💻 Kiểm tra máy in định kỳ khi có đơn lỗi, hiện trạng thái máy in trên màn hình chính
- [ ] 💻 Phát hiện **đơn bị huỷ** trên Grab → đánh dấu huỷ, báo nhân viên bỏ ly
- [ ] 💻 Món số lượng ≥ 2 có ghi chú khác nhau từng ly (vd. "1 ly ít đá, 1 ly nhiều đá") — hiện in cả câu lên mọi tem
- [ ] 💻 Âm báo đơn mới trong app (tuỳ chọn)
- [ ] 💻 Sao lưu / xuất đơn ra CSV
- [ ] 👤 Thiết lập tablet riêng: cắm sạc, không khoá màn hình, "Stay awake", tắt tối ưu pin, Autostart (Xiaomi…)

---

## P2 – Mở rộng tính năng

- [ ] 💻 ShopeeFood, Be: tên package, mẫu mã đơn, chỉnh parser theo màn hình thật (cần 👤 gửi chữ gốc)
- [ ] 💻 Menu + giá bán, báo cáo doanh thu / số ly theo ngày
- [ ] 💻 In hoá đơn (ESC/POS) cho khách mua tại quầy
- [ ] 💻 In qua Bluetooth cho máy in không có cổng LAN
- [ ] 💻 Nhiều tablet dùng chung đơn (đồng bộ qua server) nếu quán mở rộng
- [ ] 💻 Tích hợp chính thức **Grab Partner API** (cần đăng ký đối tác với Grab) thay cho đọc màn hình
- [ ] 💻 Icon app riêng thay icon mặc định

---

## P3 – Hoàn thiện dự án mã nguồn mở

- [ ] 💻 Thêm file **LICENSE** (đề xuất MIT) — repo mã nguồn mở cần có giấy phép
- [ ] 💻 Tạo Pull Request gộp nhánh vào `main`, gắn tag `v0.1.0` và đính kèm APK vào Release
- [ ] 💻 Quyết định giữ hay bỏ server Python (chế độ B): nếu giữ thì dùng chung bộ đơn mẫu (JSON)
      cho test của cả 2 parser để không lệch nhau
- [ ] 💻 README: thêm ảnh chụp màn hình app, ảnh tem in thật, hướng dẫn cài đặt từng bước có hình
- [ ] 💻 Rà soát bảo mật chế độ B: đổi API key mặc định, chỉ mở server trong mạng LAN
