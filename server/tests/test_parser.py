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
