# Kịch bản test thực tế – MotNgum POS (chế độ tự chạy trên tablet)

Mục tiêu: xác nhận trên **thiết bị thật** rằng app nhận đơn → mở đơn → đọc đúng món → in đúng tem,
không bỏ sót, không in trùng. Test tự động (CI) đã kiểm tra parser, lưu đơn, vẽ tem và lệnh in;
kịch bản này kiểm tra phần chỉ chạy được trên máy thật: thông báo, Trợ năng, cuộn, máy in.

Thứ tự: **Phần A (chuẩn bị) → B (máy in) → C (simulator) → D (độ bền) → E (Grab thật)**.
Không chuyển sang phần E khi phần C còn lỗi nghiêm trọng.

Ghi kết quả từng mục vào bảng ở cuối file: ✅ đạt / ❌ lỗi / ⚠️ đạt một phần.

---

## A. Chuẩn bị

### A1. Thiết bị
- [ ] Tablet/điện thoại Android dùng ở quầy. Ghi lại: model, phiên bản Android.
- [ ] Máy in Xprinter XP-365B, **chế độ in tem**, cắm dây LAN vào cùng router với tablet.
- [ ] Cuộn tem decal nhiệt (ghi lại khổ: rộng × cao × khe, mm).
- [ ] IP máy in (in trang self-test), đã đặt IP cố định trong router.

### A2. Cài app
- [ ] Tải 2 APK từ GitHub → **Actions** → lần build mới nhất có ✅ → *Artifacts*:
      `motngum-agent-apk` và `motngum-order-simulator-apk`.
- [ ] Cài cả hai (cho phép "Cài ứng dụng không rõ nguồn gốc").

### A3. Cấp quyền cho MotNgum
- [ ] Android 13+: *Thông tin ứng dụng MotNgum → ⋮ → Cho phép cài đặt hạn chế*.
- [ ] **Truy cập thông báo**: bật MotNgum.
- [ ] **Trợ năng**: bật *MotNgum – đọc đơn hàng*.
- [ ] **Pin: Không hạn chế** cho MotNgum (và GrabMerchant khi test phần E).
- [ ] Màn hình chính MotNgum hiện **✅ Đang theo dõi đơn**.

### A4. Cấu hình MotNgum (⚙ Cài đặt)
- [ ] Bật **Tự chạy trên máy này**. Nhập IP máy in, cổng `9100`, tên quán; chọn **Khổ giấy tem** đúng cuộn đang lắp (50 × 30 hoặc 40 × 30).
- [ ] **App bán hàng cần theo dõi**: `com.grab.merchant, vn.motngum.grabsimulator`
- [ ] Bật: Tự mở đơn, Tự cuộn, Tự in tem. Chờ trước khi in: `4` giây.
- [ ] Bấm **Lưu**.

### A5. Cấu hình máy test
- [ ] Mở **MotNgum Order Simulator** một lần, cho phép thông báo.
- [ ] Tablet: cắm sạc, *Khoá màn hình: Không*, *Luôn bật màn hình khi sạc* (Tuỳ chọn nhà phát triển).

---

## B. Máy in

| Mã | Bước | Kết quả mong đợi |
|---|---|---|
| B1 | Màn hình chính → **↕ Căn khe tem** | Máy in kéo vài tem rồi dừng đúng mép tem; toast "Máy in đang dò khe tem…" |
| B2 | Bấm **🖨 In thử** | Ra **1 tem**: dải đen trên cùng có `TEST` và `1/1`; tên *Trà sữa trân châu đường đen*; dòng *Size L, 50% đường, Ít đá*; `* Tem in thử`; chân tem có giờ + tên quán |
| B3 | Xem tem B2 | Chữ tiếng Việt **đủ dấu**, không lệch ra ngoài tem, không lấn sang tem sau, đọc rõ ở khoảng cách cầm ly |
| B4 | In thử 5 lần liên tiếp | 5 tem đều thẳng hàng, không trôi dần |
| B5 | Rút dây LAN máy in → **In thử** | Toast "Không in được: …" sau vài giây; app không treo |
| B6 | Cắm lại LAN → **In thử** | In bình thường |
| B7 | Thay cuộn tem **40×30** → màn hình chính bấm **📏 Tem 50×30** → chọn **40 × 30 mm** → **Căn khe tem** → **In thử** | Nút đổi thành *📏 Tem 40×30*; tem in vừa khổ 40 mm, chữ không bị cắt mép phải; tem sau không lệch |
| B8 | Gửi 1 đơn mẫu (simulator) khi đang dùng tem 40×30 | 3 tem 40×30, đủ nội dung (tên dài tự xuống dòng / thu nhỏ) |
| B9 | Thay lại cuộn **50×30**, chọn lại 50 × 30 mm → Căn khe → In thử | Tem in lại đúng khổ 50 mm |

> Nếu B2–B4 lệch/mờ/ngược: ghi lại, chụp ảnh tem, báo để chỉnh độ đậm / chiều in / khổ tem.

### B-ST. Trạng thái máy in (hết giấy, mở nắp) – làm B10 trước tiên

| Mã | Bước | Kết quả mong đợi |
|---|---|---|
| B10 | ⚙ Cài đặt → **Kiểm tra máy in** 3 lần: (a) bình thường, (b) **mở nắp**, (c) **tháo cuộn giấy, đóng nắp**. Mỗi lần bấm **Copy** và gửi lại cả 3 kết quả | (a) *Kết nối được*, byte `0x00` – *Sẵn sàng*; (b) byte khác 0, hiểu là *Mở đầu in* / *Mở nắp*; (c) hiểu là *Hết giấy*. **Nếu khác** (vd. máy không trả lời, hoặc (c) hiện sai) → ghi lại, chưa làm B11–B14 |
| B11 | Mở nắp máy in → **In thử** | Không in; toast *Không in được: Mở đầu in…*; tablet kêu bíp + thông báo *⚠ In lỗi* |
| B12 | Tháo cuộn giấy → Simulator **Gửi 1 đơn mẫu** | Đơn ở tab *Mới / chờ in* với *⚠ In lỗi: Hết giấy — chưa ra tem nào…*; chuông + thông báo; thanh trên cùng *Máy in: … (Hết giấy) · ⚠ In lỗi: 1 đơn* |
| B13 | Lắp lại giấy, đóng nắp, **không bấm gì**, chờ ≤ 20 giây | App **tự in** 3 tem của đơn B12; cảnh báo biến mất; thông báo *✅ Máy in đã sẵn sàng* |
| B14 | Dùng cuộn tem **sắp hết** (còn 1–2 tem), gửi đơn 3 ly | Hết giấy giữa chừng → *⚠ In lỗi: Hết giấy khi đang in — có thể đã ra một phần tem…*; app **không** tự in lại. Lắp giấy → **Xem tem** → bấm tem còn thiếu → in đúng tem đó |
| B15 | ⚙ Cài đặt → tắt **Theo dõi trạng thái máy in** → Lưu → In thử | In bình thường, không hỏi trạng thái (dùng khi máy báo sai) |

---

## C. Luồng đơn bằng simulator

Trước mỗi ca: mở màn hình chính MotNgum, ghi lại số **Hôm nay: N đơn**. Sau mỗi ca, quay về
MotNgum để kiểm tra (nút Back hoặc mở lại app).

### C1. Một đơn mẫu
1. Simulator → **Gửi 1 đơn mẫu**.

Mong đợi:
- [ ] Trong ~3 giây app tự mở màn hình *Chi tiết đơn hàng* của simulator.
- [ ] Khoảng 4–6 giây sau in ra **3 tem**: dải đen ghi `GRABSI GF-xxxxxx` (nhãn nguồn của simulator) và `1/3`, `2/3`, `3/3`.
- [ ] Tem 1: *Trà sữa trân châu đường đen* – *Size L, 50% đường, Ít đá* – `* không lấy ống hút`.
- [ ] Tem 2, 3: *Trà đào cam sả* – *Size M*.
- [ ] MotNgum: đơn nằm ở tab **Đã in – đang pha**, *3 ly*. **Hôm nay** tăng 1.
- [ ] **📥 Hàng chờ đọc**: không còn mục nào đang chờ.

### C2. Ba đơn liên tiếp (hàng đợi FIFO)
1. Simulator → **Gửi 3 đơn liên tiếp**.

Mong đợi:
- [ ] App mở và đọc **lần lượt từng đơn** theo thứ tự mã tăng dần, không mở chồng.
- [ ] In **9 tem** (3 đơn × 3 ly); mỗi tem đúng mã đơn của nó, không trộn món giữa các đơn.
- [ ] 3 đơn riêng biệt trong tab Đã in. **Hôm nay** tăng 3.
- [ ] Hàng chờ đọc trống sau khi xong.

### C3. Đơn kiểu Grab Việt Nam
1. Simulator → **Gửi đơn kiểu Grab Việt Nam**.

Mong đợi – **2 tem**:
- [ ] Tem 1: *Cà phê kem dẻo Buôn Mê* – *Size M 500ml, Đá Chung, Ngọt Xíu Xiu (50%), Trộn đều kem muối* – `* Như: ÍT ĐÁ`.
- [ ] Tem 2: *Bạc-Xỉu* – *Trà đá, Size L 700ml, Sữa tươi, Ngọt Xíu Xiu (50%)* – `* vợ hồ đông quan: sốp ghi hộ em…` (ghi chú dài, có thể bị cắt "…" ở cuối).
- [ ] **Không** xuất hiện tên nhóm (*Size Cf, Độ Ngọt, Đá Hong, Loại Sữa…*) trên tem.
- [ ] Không có ô vuông lỗi (emoji đã bị bỏ).

### C3b. Đơn GF-229 (ô ghi chú "ít đá", topping, đồng hồ đếm ngược)
1. Simulator → **Gửi đơn GF-229**. Màn hình chi tiết có banner *1 đơn hàng mới* và bảng *Thời gian làm đơn dự kiến* với đồng hồ chạy.

Mong đợi – **2 tem**:
- [ ] Tem 1: *Cacao Mint* – *size M 500ml, Sữa tươi, Ngọt Đúng Nè (100%), Đá Riêng, Choco tảng (khúc bạch choco), Have a good day bae*.
- [ ] Tem 2: *Hojicha Latte* – *Have a good day bae, Sữa tươi, Ngọt Nhiều (150%), Đá Chung, size L 700ml* – `* ít đá`.
- [ ] Không in tên nhóm (*Kích cỡ, Loại Sữa, Topping, Lời nhắn nhủ…*), không in *Chỉnh sửa đơn hàng*, *Xác nhận*, giờ đếm ngược.
- [ ] Không bị nhân đôi món dù đồng hồ đổi trong lúc app tự cuộn.
- [ ] Thông báo của simulator có dạng *Có đơn hàng mới: GF-…* / *Vui lòng bắt tay chuẩn bị đơn ngay.* (giống Grab thật).

### C4. Đơn dài (tự cuộn)
1. Simulator → **Gửi đơn dài**.

Mong đợi:
- [ ] App **tự cuộn** danh sách xuống tới hết.
- [ ] In **4 tem** (4 món × 1 ly), mỗi tem 3 tuỳ chọn (size, độ ngọt, đá) và `* đơn mô phỏng 1…4`.
- [ ] Không thiếu món cuối, không lặp món.
- [ ] Đơn **không** nằm trong mục *Cần kiểm tra*.

### C5. Chuông lặp (chống mở trùng)
1. Simulator → **Đổ chuông lặp 3 lần cùng 1 đơn** (đăng lại cùng thông báo 3 lần, cách 4 giây).

Mong đợi:
- [ ] App chỉ mở đơn **1 lần**, không giật màn hình lần 2, lần 3.
- [ ] Chỉ in **3 tem** (1 đơn). **Hôm nay** tăng 1.
- [ ] Nhật ký (⚙ Cài đặt → Nhật ký) có dòng *"Bỏ qua thông báo lặp lại…"*.

### C6. Tắt "Tự mở đơn" – nhân viên tự mở (đọc thụ động)
1. ⚙ Cài đặt → tắt **Tự mở đơn** → Lưu.
2. Simulator → **Gửi 1 đơn mẫu**. App **không** tự mở đơn (đúng).
3. Kéo thanh thông báo, **tự bấm** vào thông báo đơn.

Mong đợi:
- [ ] Màn hình chi tiết mở ra; app tự đọc và in **3 tem** sau ~4 giây.
- [ ] Nhật ký có *"Đọc đơn GF-… đang mở trên màn hình"*.
- [ ] Bấm Back rồi mở lại đúng đơn đó → **không in thêm tem**.

4. Simulator → **Gửi đơn dài**, tự bấm thông báo, **tự cuộn** xuống từ từ tới cuối.
- [ ] Ở chế độ này app **không tự cuộn**; khi mình cuộn tới đâu đơn cập nhật tới đó.
- [ ] Cuối cùng in đủ **4 tem**. Nếu in trước khi cuộn xong: ghi lại số tem in ra (xem mục *Lưu ý*).

5. Bật lại **Tự mở đơn** → Lưu.

### C7. Màn hình tắt
1. Tablet không đặt khoá màn hình.
2. Simulator → **Gửi 3 đơn liên tiếp**, rồi **bấm nút nguồn tắt màn hình ngay** (trong vòng 1 giây).

Mong đợi:
- [ ] Màn hình tự sáng lên, app mở và đọc đủ đơn, in đủ tem.

> Nếu tablet có khoá màn hình bằng mã/vân tay: app **không** đọc được (giới hạn của Android) – đơn sẽ vào
> *Cần kiểm tra* sau 2 phút. Ghi lại để xác nhận cần tắt khoá màn hình.

### C8. Thông báo bị xoá trước khi đọc
1. Tắt Trợ năng MotNgum (Cài đặt Android → Trợ năng).
2. Simulator → **Gửi 1 đơn mẫu**. Nhật ký MotNgum: *"Đơn đã xếp hàng; bật Trợ năng để bắt đầu đọc"*.
3. Simulator → **Huỷ notification mô phỏng**.
4. Bật lại Trợ năng MotNgum.

Mong đợi:
- [ ] Đơn **không** bị âm thầm mất: màn hình chính hiện *Cần kiểm tra: 1*;
      **📥 Hàng chờ đọc** hiện mục đó với lý do *"Thông báo không còn hoạt động…"*.

### C9. Trợ năng bật lại khi thông báo còn
1. Tắt Trợ năng MotNgum. Simulator → **Gửi 1 đơn mẫu** (để nguyên thông báo).
2. Bật lại Trợ năng.

Mong đợi:
- [ ] App tự mở đơn đang chờ, đọc và in **3 tem**.

### C10. Máy in mất kết nối khi có đơn
1. Rút LAN máy in. Simulator → **Gửi 1 đơn mẫu**.
- [ ] Đơn vẫn được lưu (tab *Mới / chờ in*) với cảnh báo *"⚠ Chưa in được — kiểm tra máy in…"*.
- [ ] App không tự in lại liên tục.
2. Cắm lại LAN → bấm **🖨 In tem** trên đơn đó.
- [ ] In đủ 3 tem, đơn chuyển sang *Đã in*.

### C11. Thao tác trên đơn
- [ ] **👁 Xem tem**: hiện đúng số tem, nội dung giống tem in ra.
- [ ] Bấm 1 tem trong *Xem tem* → in **riêng** tem đó.
- [ ] **🖨 In lại** → in lại toàn bộ tem của đơn.
- [ ] **✔ Xong** → đơn sang tab *Xong*. **↺ Mở lại** → quay về *Đã in*.
- [ ] **✕ Huỷ** → hỏi xác nhận, đơn biến khỏi danh sách đang làm.
- [ ] **📄 Chữ gốc** → hiện chữ đọc được; **Copy** dán được sang Zalo/ghi chú.
- [ ] **📷 Ảnh** (Android 11+) → hiện ảnh chụp màn hình đơn.

### C12. Đơn tại quầy
1. **+ Tạo đơn** → nhập:
   ```
   2x Trà sữa | Size L, 50% đường | ghi chú: ít ngọt
   1x Cà phê muối | Ít đá
   ```
   → **Tạo & in tem**.
- [ ] In **3 tem**, mã `T…`, nhãn nguồn trống (không có chữ GRAB).
- [ ] **Hôm nay** **không** tăng (đơn tại quầy không tính vào lưu trữ đơn nhận).

### C13. Lưu trữ ngày
- [ ] **📊 Lưu trữ ngày**: số đơn hôm nay = số đơn simulator đã gửi thành công ở phần C
      (mỗi đơn tính 1 lần dù đọc lại nhiều lần), tách theo nguồn (`grabsimulator`).

---

## D. Độ bền

| Mã | Bước | Kết quả mong đợi |
|---|---|---|
| D1 | Khởi động lại tablet, **không** mở MotNgum | Sau khi máy lên, gửi 1 đơn mẫu → vẫn tự đọc & in (Trợ năng, quyền thông báo tự bật lại) |
| D2 | Để tablet ở quầy **≥ 2 giờ** không đụng vào, rồi gửi 1 đơn mẫu | Vẫn đọc & in (không bị hệ thống tắt ngầm). Nếu không: kiểm tra pin / Autostart theo hãng máy |
| D3 | Tắt WiFi 1 phút rồi bật lại, gửi đơn | Đọc & in bình thường sau khi có mạng; trong lúc mất mạng đơn vẫn được lưu, in lỗi có cảnh báo |
| D4 | Gửi liên tục 10 đơn (3 lần *Gửi 3 đơn liên tiếp* + 1 đơn) | Đủ 10 đơn, 30 tem, đúng thứ tự, Hàng chờ đọc trống ở cuối |

---

## E. GrabMerchant thật

> ⚠️ App **không bấm** Chấp nhận/Từ chối; chỉ mở, đọc, cuộn. Vẫn nên có người đứng cạnh trong lần đầu.
> Để không tốn tem khi thử, có thể tắt **Tự in tem** ở E1–E2, chỉ xem bằng **👁 Xem tem**.

| Mã | Bước | Kết quả mong đợi |
|---|---|---|
| E1 | Mở GrabMerchant, **tự mở** một đơn có sẵn (đơn đang làm hoặc lịch sử) | MotNgum tạo đơn đúng mã `GF-…`; *Xem tem* đúng món/tuỳ chọn/ghi chú như trên màn hình Grab |
| E2 | Lặp E1 với 5–10 đơn **đủ kiểu**: 1 món; nhiều món; món 2x trở lên; có topping; có ghi chú; đơn dài phải cuộn; đơn tự đến lấy (mã có `T`); đơn đặt trước (`F`) | Mỗi đơn: tem đúng. Đơn nào sai → **📄 Chữ gốc → Copy** gửi lại kèm ảnh chụp màn hình Grab |
| E3 | Bật lại *Tự in tem*. Để GrabMerchant **chạy nền** (đang ở màn hình MotNgum) khi có đơn mới thật | Thông báo Grab → app tự mở đơn → in tem đúng. Đơn **chưa** chấp nhận cũng đọc được? (ghi lại) |
| E4 | Để GrabMerchant **mở sẵn** trên màn hình khi có đơn mới thật | Ghi lại: Grab có bắn thông báo không? App có tự in không? Nếu chưa in, mở chi tiết đơn → app phải đọc thụ động và in |
| E5 | Đơn mới đổ chuông lặp nhiều lần trước khi chấp nhận | App không mở lại đơn liên tục; chỉ in 1 bộ tem |
| E6 | Chạy song song **1 ca bán** với cách làm cũ | Ghi mọi đơn: in đủ / thiếu món / sai tuỳ chọn / in trùng / không in |

---

## Lưu ý khi đánh giá kết quả

- **Đơn đã in rồi mới có thêm món** (đọc chậm, Grab cập nhật): app **không** in lại tự động mà hiện
  *"⚠ Đơn thay đổi sau khi đã in"* – bấm **In lại**. Ghi lại nếu gặp.
- **Đọc thụ động + đơn dài**: nếu nhân viên mở đơn rồi để yên > 4 giây trước khi cuộn, app có thể in phần
  đã thấy trước; phần cuộn sau sẽ hiện cảnh báo thay đổi. Ghi lại tần suất để quyết định có cần chỉnh.
- Khi báo lỗi, gửi kèm: mã test (vd. `C3`), ảnh tem in ra, ảnh màn hình nguồn, **📄 Chữ gốc**, và vài dòng
  **Nhật ký** trong ⚙ Cài đặt.

---

## Bảng kết quả

Thiết bị: Realme RMX3939 · Android: 14 · Khổ tem: 50 × 30 · Ngày test: 2026-12-05 (phần C) · Người test: Claude qua adb + chủ quán xem tem

| Mã | Kết quả (✅/❌/⚠️) | Ghi chú |
|---|---|---|
| B1 | | |
| B2 | | |
| B3 | | |
| B4 | | |
| B5 | | |
| B6 | | |
| B7 | | |
| B8 | | |
| B9 | | |
| B10 | | (dán 3 kết quả Kiểm tra máy in) |
| B11 | | |
| B12 | | |
| B13 | | |
| B14 | | |
| B15 | | |
| C1 | ⚠️ | Đọc đúng 3 ly, tem đúng nội dung, ra đủ 3 tem. Lần in đầu: máy in rớt mạng (ARP lỗi). Lần tự in lại: app báo *"Mở đầu in khi đang in"* dù tem ra đủ, nắp đóng → báo sai, chưa lặp lại được (probe ESC!? luôn trả `0x00`, kể cả lúc đang in). Chạy lại sau sửa: ✅ |
| C2 | ✅ | 91812 → 91813 → 91814 đọc lần lượt, 9 tem đúng thứ tự |
| C3 | ✅ | 2 tem đúng, không tên nhóm, không ô vuông lỗi |
| C3b | ✅ | 2 tem đúng; không in tên nhóm / giờ đếm ngược / "Chỉnh sửa đơn hàng"; không nhân đôi; thông báo đúng dạng Grab |
| C4 | ✅ | Tự cuộn, 4 tem × 3 tuỳ chọn + "đơn mô phỏng 1…4"; không vào *Cần kiểm tra* |
| C5 | ✅ | Mở 1 lần, 3 tem, nhật ký có 2 dòng "Bỏ qua thông báo lặp lại…" |
| C6 | ❌ → ✅ | **Lỗi**: màn hình 720×1600 chỉ thấy món đầu → sau 4 giây in **1/3 tem** dù màn hình ghi "3 món" (cuộn sau đó mới báo "Đơn thay đổi sau khi đã in"). **Đã sửa**: parser đọc "N món" / "N sản phẩm cho …"; đọc được ít ly hơn thì không tự in, thẻ đơn hiện "⚠ Mới đọc x/N món". Test lại trên máy: để yên 12 giây không in, cuộn tới đủ 3 ly → in 3 tem. Bước 4 (đơn dài, tự cuộn tay): app không tự cuộn, in đủ 4 tem ✅. Mở lại đơn không in thêm ✅. Lưu ý: trên Realme, bấm vào **nhóm** thông báo (≥ 2 thông báo gộp) chỉ mở app và xoá cả nhóm, đơn không được đọc |
| C7 | ❌ → ✅ | Lần 1 (máy còn **khoá vuốt**): màn hình sáng lại nhưng keyguard che → 3 đơn hết hạn 2 phút, vào *Cần kiểm tra*; mở khoá xong app **không** tự đọc lại. Đặt *Khoá màn hình: Không* rồi chạy lại: đọc đủ 3 đơn, 9 tem ✅ |
| C8 | ✅ | Nhật ký "Đơn đã xếp hàng; bật Trợ năng…"; sau khi huỷ thông báo: *Cần kiểm tra* với lý do "Thông báo không còn hoạt động…" |
| C9 | ✅ | Bật lại Trợ năng → tự mở, đọc, in 3 tem |
| C10 | ✅ | Rút LAN: đơn lưu ở *Mới / chờ in* với "⚠ In lỗi: Không kết nối được máy in…", thanh trên "Mất kết nối · ⚠ In lỗi: 1 đơn"; không in lại liên tục. Cắm lại LAN → app **tự** in 3 tem sau ~10 giây (không cần bấm In tem), đơn sang *Đã in* |
| C11 | ⚠️ | Xem tem, in riêng 1 tem, In lại, Xong/Mở lại, Huỷ (có hỏi), Chữ gốc + Copy, Ảnh đều đúng. Một lần bấm **In lại** ngay sau khi in xong bị mất (danh sách vẽ lại đúng lúc bấm) – bấm lại thì in. Chưa thử dán sang Zalo |
| C12 | ✅ | 3 tem, mã `T17`, không có nhãn GRAB, *Hôm nay* không tăng. (Nhập không dấu do adb; "ghi chu:" không dấu từng bị in thành tuỳ chọn → đã sửa parser) |
| C13 | ✅ | 2026-12-05: 16 đơn, grabsimulator: 16 (= 1 đơn phần B + 15 đơn đọc được ở phần C; đơn tại quầy không tính) |
| D1 | ❌ → ✅ | Lần 1: máy còn khoá **mã PIN/hình vẽ** → sau khởi động dừng ở "Unlock for all features and data", MotNgum không chạy, Trợ năng không bind. Bỏ khoá màn hình (Không) rồi khởi động lại: Trợ năng + nghe thông báo tự lên, đơn mẫu đọc & in 3 tem không cần mở app |
| D2 | — | Chưa làm (để chung với E3–E6 ngày mai: đơn thật đầu tiên sau ≥ 2 giờ máy để yên) |
| D3 | ✅ | Tắt WiFi: đơn vẫn lưu, "In lỗi … Network is unreachable"; có mạng lại → tự in 3 tem. Lưu ý: Realme tự bật lại WiFi sau ~30 giây nên thời gian mất mạng < 1 phút |
| D4 | ⚠️ | 10 đơn (3 + 3 + 3 + 1), 30 tem, đúng thứ tự, Hàng chờ đọc trống. Nhưng khi đơn tới liên tục, đơn đã đọc xong vẫn **chờ tới khi yên 4 giây mới in** (GF-82329 đọc 14:29:45, in 14:30:14) – bộ hẹn giờ in dùng chung bị đặt lại mỗi lần có đơn thay đổi |
| E1 | ❌ → ✅ | GrabMerchant 4.203.0 giao diện **tiếng Anh**, viết bằng Flutter. Lỗi 1: một số đơn (GF-517) đọc ra chỉ 2 dòng ("GF-517 \| Booking ID") vì Flutter đặt cả khối món vào content-desc của nút có biểu tượng con, app chỉ đọc content-desc ở nút lá → **không tạo đơn**. Lỗi 2: dòng "2 items for …" không được hiểu (không biết số món). **Đã sửa** (ScreenText + parser), cài lại: GF-517 đọc đủ 2 ly ngay khi mở. Lỗi 3: mở lại đơn **đã giao** trong lịch sử → app coi là đơn mới và tự in (đã in nhầm 13 tem của 6 đơn cũ khi bật lại Tự in). **Đã sửa**: màn hình có dòng trạng thái *Delivered / Completed / Cancelled / Đã giao / Hoàn thành / Đã huỷ* → chỉ lưu ở *Xong*, không tự in, không tính vào *Hôm nay*. Thử trên máy (Tự in bật): mở GF-863 (đơn 04/12) → "đã giao/huỷ – chỉ lưu", không ra tem |
| E2 | ✅ | 14 đơn đã hoàn thành hôm nay (GF-110, 611, 915, 115, 517, 974, 979, 947, 114, 899, 650, 737, 033, 015): 1 món / 2 món / 3 món, topping, ô ghi chú món ("Ít đá", "Toping riêng", "Để riêng topping và đá"), đơn nhóm có tên từng người, lời nhắn dài, đồ nóng – **tất cả tách đúng** (đối chiếu chữ trên màn hình Grab). Chưa có đơn món 2x, tự đến lấy (T), đặt trước (F) để thử |
| E3 | — | Chưa làm: 05/12 Grab báo quán đóng tới CN 6:00, không có đơn thật. Lưu ý khi test: GrabMerchant đang để **tiếng Anh**; thông báo tiếng Anh cần khớp "Từ khoá thông báo" (`đơn\|order\|món`) |
| E4 | — | Chưa làm (như E3) |
| E5 | — | Chưa làm (như E3) |
| E6 | — | Chưa làm (như E3) |
