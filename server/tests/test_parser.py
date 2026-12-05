from pathlib import Path

from motngum.config import DEFAULTS
from motngum.parser import parse_manual, parse_order

GRAB = DEFAULTS["sources"]["com.grab.merchant"]["code_patterns"]

# Mô phỏng chữ đọc từ cây Accessibility của màn hình chi tiết đơn GrabMerchant
SCREEN_A = """
Chi tiết đơn hàng
GF-512
Nguyễn V. A
Giao hàng
3 món
1x
Trà sữa trân châu đường đen
45.000₫
Size L
50% đường
Ít đá
Ghi chú: không lấy ống hút
2x
Trà đào cam sả
70.000₫
Size M
Tạm tính
115.000₫
Chấp nhận
"""

SCREEN_B = """
Đơn hàng mới
GF-88
2x Cà phê sữa đá 58.000đ
- Ít ngọt
1x Bạc xỉu 29.000đ
Ghi chú
Giao nhanh giúp em
Tổng cộng 87.000đ
"""


def test_grab_split_qty_lines():
    o = parse_order(SCREEN_A, GRAB)
    assert o.code == "GF-512"
    assert [(i.qty, i.name) for i in o.items] == [(1, "Trà sữa trân châu đường đen"), (2, "Trà đào cam sả")]
    assert o.items[0].options == ["Size L", "50% đường", "Ít đá"]
    assert o.items[0].note == "không lấy ống hút"
    assert o.items[0].price == ""  # dòng giá riêng bị bỏ qua
    assert o.items[1].options == ["Size M"]
    assert o.cup_count == 3


def test_inline_qty_price_and_note_after_label():
    o = parse_order(SCREEN_B, GRAB)
    assert o.code == "GF-88"
    assert [(i.qty, i.name, i.price) for i in o.items] == [(2, "Cà phê sữa đá", "58.000đ"), (1, "Bạc xỉu", "29.000đ")]
    assert o.items[0].options == ["Ít ngọt"]
    assert o.items[1].note == "Giao nhanh giúp em"


def test_no_code_no_items():
    o = parse_order("Bạn có đơn hàng mới\nMở app để xem", GRAB)
    assert o.code == "" and o.items == []


def test_manual_syntax():
    o = parse_manual("#a12\n2x Trà sữa | Size L, 50% đường | ghi chú: ít ngọt\nCà phê đen x3\nghi chú: mang đi")
    assert o.code == "A12"
    assert o.items[0].qty == 2 and o.items[0].options == ["Size L", "50% đường"] and o.items[0].note == "ít ngọt"
    assert (o.items[1].name, o.items[1].qty) == ("Cà phê đen", 3)
    assert o.note == "mang đi"


def test_grab_short_order_number_suffixes():
    # Theo GrabMerchant Handbook: T tự lấy, F đặt trước, M Mix&Match, D tại chỗ, MD Mix&Match tại chỗ
    for code in ["GF-567", "GM-789", "GF-567T", "GF-12F", "GM-301M", "GF-88D", "GM-45MD"]:
        o = parse_order(f"{code}\n1x Trà sữa\nTổng", GRAB)
        assert o.code == code, code
    assert parse_order("GF-567X\n1x Trà sữa", GRAB).code == ""  # hậu tố lạ: không nhận


# Đơn thật GF-303 từ GrabMerchant Việt Nam (ảnh chụp màn hình của quán)
GRAB_VN_SPLIT = [
    "GF-303",
    "1x", "Cà phê kem dẻo Buôn Mê", "33.000",
    "Như - 'ÍT ĐÁ'",
    "Size Cf", "Size M 500ml", "6.000",
    "Đá Hong", "Đá Chung", "0",
    "Độ Ngọt", "Ngọt Xíu Xiu (50%)", "0",
    "Trộn kem muối nha", "Trộn đều kem muối", "0",
    "1x", "Bạc-Xỉu", "28.000",
    "vợ hồ đông quan - 'sốp ghi hộ em lời nhắn “cày",
    "một ngày hà an huy gần thêm một hàng” cho",
    "em có động lực với'",
    "Khách thêm trà đá chọn giúp sốp nha 🥰", "Trà đá", "0",
    "Size Cf", "Size L 700ml", "9.000",
    "Loại Sữa", "Sữa tươi", "0",
    "Độ Ngọt", "Ngọt Xíu Xiu (50%)", "0",
]
GRAB_VN_MERGED = [
    "GF-303",
    "1x Cà phê kem dẻo Buôn Mê 33.000",
    "Như - 'ÍT ĐÁ'",
    "Size Cf", "Size M 500ml 6.000", "Đá Hong", "Đá Chung 0",
    "Độ Ngọt", "Ngọt Xíu Xiu (50%) 0", "Trộn kem muối nha", "Trộn đều kem muối 0",
    "1x Bạc-Xỉu 28.000",
    "vợ hồ đông quan - 'sốp ghi hộ em lời nhắn “cày một ngày hà an huy gần thêm một hàng” cho em có động lực với'",
    "Khách thêm trà đá chọn giúp sốp nha 🥰", "Trà đá 0",
    "Size Cf", "Size L 700ml 9.000", "Loại Sữa", "Sữa tươi 0", "Độ Ngọt", "Ngọt Xíu Xiu (50%) 0",
]


def test_grab_vietnam_real_order():
    for lines in (GRAB_VN_SPLIT, GRAB_VN_MERGED):
        o = parse_order(lines, GRAB)
        assert o.code == "GF-303"
        assert [i.name for i in o.items] == ["Cà phê kem dẻo Buôn Mê", "Bạc-Xỉu"]
        assert o.items[0].options == ["Size M 500ml", "Đá Chung", "Ngọt Xíu Xiu (50%)", "Trộn đều kem muối"]
        assert o.items[0].note == "Như: ÍT ĐÁ"
        assert o.items[1].options == ["Trà đá", "Size L 700ml", "Sữa tươi", "Ngọt Xíu Xiu (50%)"]
        assert o.items[1].note == ("vợ hồ đông quan: sốp ghi hộ em lời nhắn “cày một ngày hà an huy "
                                   "gần thêm một hàng” cho em có động lực với")
        assert o.note == ""


# Đơn thật GF-229 (video GrabMerchant VN): banner, bảng "Thời gian làm đơn dự kiến" có đồng hồ đếm ngược,
# ô ghi chú "ít đá" ngay dưới tên món (không có dạng `Tên - '...'`), nhóm tuỳ chọn + giá.
GF229_TOP = ["1 đơn hàng mới", "Xem", "GF-229", "2 sản phẩm cho bảo hân", "Khách hàng mới",
             "Tải lên bằng chứng chuẩn bị", "Không cần dụng cụ ăn uống"]
GF229_ITEMS = [
    "1x", "Cacao Mint", "35.000",
    "Kích cỡ", "size M 500ml", "0", "Loại Sữa", "Sữa tươi", "0", "Độ Ngọt", "Ngọt Đúng Nè (100%)", "0",
    "Đá Hong", "Đá Riêng", "0", "Topping", "Choco tảng (khúc bạch choco)", "10.000",
    "Lời nhắn nhủ cho khách iu 🫶", "Have a good day bae", "0",
    "1x", "Hojicha Latte", "33.000", "ít đá",
    "Lời nhắn nhủ cho khách iu 🫶", "Have a good day bae", "0", "Loại Sữa", "Sữa tươi", "0",
    "Độ Ngọt", "Ngọt Nhiều (150%)", "0", "Đá Hong", "Đá Chung", "0", "Kích cỡ", "size L 700ml", "8.000",
]
GF229_SHEET = ["Thời gian làm đơn dự kiến", "9:01", "phút", "Vui lòng chuẩn bị xong đơn hàng trong thời gian này", "Xác nhận"]
GF229_BOTTOM = ["Chỉnh sửa đơn hàng", "Tổng (tạm tính)", "86.000₫", "Bao gồm thuế (0₫)", "Giảm giá", "BATMANEXPP16T0VU", "-16.125"]


def check_gf229(o):
    assert o.code == "GF-229"
    assert o.customer == "bảo hân"
    assert [(i.qty, i.name) for i in o.items] == [(1, "Cacao Mint"), (1, "Hojicha Latte")]
    assert o.items[0].options == ["size M 500ml", "Sữa tươi", "Ngọt Đúng Nè (100%)", "Đá Riêng",
                                  "Choco tảng (khúc bạch choco)", "Have a good day bae"]
    assert o.items[0].note == ""
    assert o.items[1].options == ["Have a good day bae", "Sữa tươi", "Ngọt Nhiều (150%)", "Đá Chung", "size L 700ml"]
    assert o.items[1].note == "ít đá"
    assert o.note == ""


def test_grab_vn_gf229_sheet_after_list():
    check_gf229(parse_order(GF229_TOP + GF229_ITEMS + GF229_BOTTOM + GF229_SHEET, GRAB))


def test_grab_vn_gf229_sheet_in_the_middle_of_partial_screen():
    # Lần đọc khi chưa cuộn tới phần tổng: bảng thời gian nằm ngay sau món cuối đang thấy
    check_gf229(parse_order(GF229_TOP + GF229_ITEMS + GF229_SHEET + GF229_BOTTOM, GRAB))


def test_expected_count_from_header_detects_unread_items():
    # Màn hình 720×1600: đọc thụ động mới thấy món đầu, dòng "3 món" cho biết còn thiếu
    top = SCREEN_A.strip().splitlines()[:12]
    o = parse_order(top, GRAB)
    assert o.expected_count == 3
    assert o.cup_count == 1
    assert parse_order(SCREEN_A, GRAB).expected_count == 3


def test_expected_count_from_grab_vn_items_for_line():
    o = parse_order(GF229_TOP + GF229_ITEMS + GF229_BOTTOM, GRAB)
    assert o.expected_count == 2
    assert o.customer == "bảo hân"


def test_expected_count_absent():
    assert parse_order(SCREEN_B, GRAB).expected_count == 0


def test_note_label_without_diacritics():
    o = parse_manual("2x Tra sua | Size L | ghi chu: it ngot")
    assert o.items[0].options == ["Size L"]
    assert o.items[0].note == "it ngot"
    s = parse_order(["GF-1", "1x", "Trà sữa", "Ghi chu: không đá"], GRAB)
    assert s.items[0].note == "không đá"


# GrabMerchant giao diện tiếng Anh (Flutter), đơn GF-517 đọc trên máy quầy 2026-12-05 (mã booking / voucher đã thay)
GF517_EN = (Path(__file__).parent / "fixtures" / "grab_en_gf517.txt").read_text(encoding="utf-8").splitlines()


def test_english_items_for_line():
    o = parse_order(GF517_EN, GRAB)
    assert o.code == "GF-517"
    assert o.expected_count == 2
    assert o.customer == ""  # "***" là tên bị che
    o1 = parse_order(["GF-1", "1 item for Lan", "1x", "Trà sữa"], GRAB)
    assert (o1.expected_count, o1.customer) == (1, "Lan")


def test_english_gf517_items():
    o = parse_order(GF517_EN, GRAB)
    assert [(i.qty, i.name) for i in o.items] == [(1, "Trà Đẹp “Đạp gió rẽ sóng”"), (1, "Lục trà sữa Kem Bắp")]
    assert o.items[0].options == ["Have a good day bae", "Thạch dừa", "Đá Riêng"]
    assert o.items[0].note == "Toping riêng"
    assert o.items[1].options == ["Đá Riêng", "Ngọt Xíu Xiu (50%)", "size M 500ml", "Mệt thì nghỉ còn Matcha,CF để sốp lo nha"]


def test_closed_order_screen_is_flagged():
    assert parse_order(GF517_EN, GRAB).is_closed  # có dòng "Delivered"
    assert not parse_order(GF229_TOP + GF229_ITEMS + GF229_BOTTOM, GRAB).is_closed
    for status in ["Completed", "Cancelled", "Đã giao", "Đã hoàn thành", "Đã huỷ", "Đơn đã hủy"]:
        assert parse_order(["GF-1", status, "1x", "Trà sữa"], GRAB).is_closed, status
    assert not parse_order(["GF-1", "1x", "Trà sữa", "Completed"], GRAB).is_closed
