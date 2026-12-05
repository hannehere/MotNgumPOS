package vn.motngum.agent

import org.junit.Assert.assertEquals
import org.junit.Test

/** Cùng các mẫu với server/tests/test_parser.py để 2 bản parser luôn giống nhau. */
class OrderParserTest {
    private val grab = listOf(Regex(Prefs.DEFAULT_CODE_REGEX))

    private val screenA = """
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
    """.trimIndent().lines()

    private val screenB = """
        Đơn hàng mới
        GF-88
        2x Cà phê sữa đá 58.000đ
        - Ít ngọt
        1x Bạc xỉu 29.000đ
        Ghi chú
        Giao nhanh giúp em
        Tổng cộng 87.000đ
    """.trimIndent().lines()

    @Test
    fun grabSplitQtyLines() {
        val o = OrderParser.parse(screenA, grab)
        assertEquals("GF-512", o.code)
        assertEquals(listOf(1 to "Trà sữa trân châu đường đen", 2 to "Trà đào cam sả"), o.items.map { it.qty to it.name })
        assertEquals(listOf("Size L", "50% đường", "Ít đá"), o.items[0].options)
        assertEquals("không lấy ống hút", o.items[0].note)
        assertEquals(listOf("Size M"), o.items[1].options)
        assertEquals(3, o.cupCount)
    }

    @Test
    fun inlineQtyPriceAndNoteAfterLabel() {
        val o = OrderParser.parse(screenB, grab)
        assertEquals("GF-88", o.code)
        assertEquals(
            listOf(Triple(2, "Cà phê sữa đá", "58.000đ"), Triple(1, "Bạc xỉu", "29.000đ")),
            o.items.map { Triple(it.qty, it.name, it.price) },
        )
        assertEquals(listOf("Ít ngọt"), o.items[0].options)
        assertEquals("Giao nhanh giúp em", o.items[1].note)
    }

    @Test
    fun noCodeNoItems() {
        val o = OrderParser.parse(listOf("Bạn có đơn hàng mới", "Mở app để xem"), grab)
        assertEquals("", o.code)
        assertEquals(0, o.items.size)
    }

    @Test
    fun manualSyntax() {
        val o = OrderParser.parseManual("#a12\n2x Trà sữa | Size L, 50% đường | ghi chú: ít ngọt\nCà phê đen x3\nghi chú: mang đi")
        assertEquals("A12", o.code)
        assertEquals(2, o.items[0].qty)
        assertEquals(listOf("Size L", "50% đường"), o.items[0].options)
        assertEquals("ít ngọt", o.items[0].note)
        assertEquals("Cà phê đen" to 3, o.items[1].name to o.items[1].qty)
        assertEquals("mang đi", o.note)
    }

    @Test
    fun expandCupsNumbersAcrossOrder() {
        val o = OrderParser.parse(screenA, grab)
        val cups = Labels.expandCups(o.items)
        assertEquals(3, cups.size)
        assertEquals(listOf("Trà sữa trân châu đường đen", "Trà đào cam sả", "Trà đào cam sả"), cups.map { it.name })
    }

    @Test
    fun grabShortOrderNumberSuffixes() {
        // GrabMerchant Handbook: T tự lấy, F đặt trước, M Mix&Match, D tại chỗ, MD Mix&Match tại chỗ
        for (code in listOf("GF-567", "GM-789", "GF-567T", "GF-12F", "GM-301M", "GF-88D", "GM-45MD")) {
            assertEquals(code, OrderParser.parse(listOf(code, "1x Trà sữa", "Tổng"), grab).code)
        }
        assertEquals("", OrderParser.parse(listOf("GF-567X", "1x Trà sữa"), grab).code)
    }

    /** Đơn thật GF-303 từ GrabMerchant Việt Nam (ảnh chụp màn hình của quán). */
    private val grabVnSplit = listOf(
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
    )

    private fun checkGrabVn(o: ParsedOrder) {
        assertEquals("GF-303", o.code)
        assertEquals(listOf("Cà phê kem dẻo Buôn Mê", "Bạc-Xỉu"), o.items.map { it.name })
        assertEquals(2, o.cupCount)
        assertEquals(listOf("Size M 500ml", "Đá Chung", "Ngọt Xíu Xiu (50%)", "Trộn đều kem muối"), o.items[0].options)
        assertEquals("Như: ÍT ĐÁ", o.items[0].note)
        assertEquals(listOf("Trà đá", "Size L 700ml", "Sữa tươi", "Ngọt Xíu Xiu (50%)"), o.items[1].options)
        assertEquals(
            "vợ hồ đông quan: sốp ghi hộ em lời nhắn “cày một ngày hà an huy gần thêm một hàng” cho em có động lực với",
            o.items[1].note,
        )
        assertEquals("", o.note)
    }

    @Test
    fun grabVietnamRealOrderSplitLines() = checkGrabVn(OrderParser.parse(grabVnSplit, grab))

    @Test
    fun grabVietnamRealOrderMergedLines() {
        // Trường hợp Trợ năng gộp số lượng + tên + giá, giá trị + giá vào cùng một dòng
        val merged = listOf(
            "GF-303",
            "1x Cà phê kem dẻo Buôn Mê 33.000",
            "Như - 'ÍT ĐÁ'",
            "Size Cf", "Size M 500ml 6.000", "Đá Hong", "Đá Chung 0",
            "Độ Ngọt", "Ngọt Xíu Xiu (50%) 0", "Trộn kem muối nha", "Trộn đều kem muối 0",
            "1x Bạc-Xỉu 28.000",
            "vợ hồ đông quan - 'sốp ghi hộ em lời nhắn “cày một ngày hà an huy gần thêm một hàng” cho em có động lực với'",
            "Khách thêm trà đá chọn giúp sốp nha 🥰", "Trà đá 0",
            "Size Cf", "Size L 700ml 9.000", "Loại Sữa", "Sữa tươi 0", "Độ Ngọt", "Ngọt Xíu Xiu (50%) 0",
        )
        checkGrabVn(OrderParser.parse(merged, grab))
    }

    @Test
    fun orderCodeSuffixIsSameOrder() {
        assertEquals(true, OrderCodes.sameOrder("GF-567", "GF-567T"))
        assertEquals(true, OrderCodes.sameOrder("gf-45md", "GF-45"))
        assertEquals(false, OrderCodes.sameOrder("GF-567", "GF-568"))
        assertEquals(false, OrderCodes.sameOrder("GF-567", "GM-567"))
    }

    // ---- Đơn thật GF-229 (video GrabMerchant VN) ------------------------------------------
    private val gf229Top = listOf("1 đơn hàng mới", "Xem", "GF-229", "2 sản phẩm cho bảo hân", "Khách hàng mới",
        "Tải lên bằng chứng chuẩn bị", "Không cần dụng cụ ăn uống")
    private val gf229Item1 = listOf("1x", "Cacao Mint", "35.000",
        "Kích cỡ", "size M 500ml", "0", "Loại Sữa", "Sữa tươi", "0", "Độ Ngọt", "Ngọt Đúng Nè (100%)", "0",
        "Đá Hong", "Đá Riêng", "0", "Topping", "Choco tảng (khúc bạch choco)", "10.000",
        "Lời nhắn nhủ cho khách iu 🫶", "Have a good day bae", "0")
    private val gf229Item2 = listOf("1x", "Hojicha Latte", "33.000", "ít đá",
        "Lời nhắn nhủ cho khách iu 🫶", "Have a good day bae", "0", "Loại Sữa", "Sữa tươi", "0",
        "Độ Ngọt", "Ngọt Nhiều (150%)", "0", "Đá Hong", "Đá Chung", "0", "Kích cỡ", "size L 700ml", "8.000")
    private fun sheet(timer: String) = listOf("Thời gian làm đơn dự kiến", timer, "phút",
        "Vui lòng chuẩn bị xong đơn hàng trong thời gian này", "Xác nhận")
    private val gf229Bottom = listOf("Chỉnh sửa đơn hàng", "Tổng (tạm tính)", "86.000₫", "Bao gồm thuế (0₫)",
        "Giảm giá", "BATMANEXPP16T0VU", "-16.125")

    private fun checkGf229(o: ParsedOrder) {
        assertEquals("GF-229", o.code)
        assertEquals("bảo hân", o.customer)
        assertEquals(listOf("Cacao Mint", "Hojicha Latte"), o.items.map { it.name })
        assertEquals(2, o.cupCount)
        assertEquals(listOf("size M 500ml", "Sữa tươi", "Ngọt Đúng Nè (100%)", "Đá Riêng",
            "Choco tảng (khúc bạch choco)", "Have a good day bae"), o.items[0].options)
        assertEquals("", o.items[0].note)
        assertEquals(listOf("Have a good day bae", "Sữa tươi", "Ngọt Nhiều (150%)", "Đá Chung", "size L 700ml"), o.items[1].options)
        assertEquals("ít đá", o.items[1].note)
        assertEquals("", o.note)
    }

    @Test
    fun grabVnGf229FullScreen() = checkGf229(OrderParser.parse(gf229Top + gf229Item1 + gf229Item2 + gf229Bottom + sheet("9:01"), grab))

    /**
     * Mô phỏng 2 lần đọc khi tự cuộn: đồng hồ đếm ngược đã đổi (9:01 -> 8:59) giữa 2 lần.
     * Sau khi lọc chữ giao diện (như OrderReaderService làm), ghép lại không bị nhân đôi món.
     */
    @Test
    fun grabVnGf229ScrolledSnapshotsWithTickingTimer() {
        fun read(lines: List<String>) = lines.filterNot(OrderParser::isUiNoise)
        val first = read(gf229Top + gf229Item1 + gf229Item2.take(8) + sheet("9:01"))
        val second = read(listOf("1 đơn hàng mới", "Xem", "GF-229") + gf229Item1.takeLast(6) + gf229Item2 + gf229Bottom + sheet("8:59"))
        val merged = ScreenMerger.merge(first, second)
        checkGf229(OrderParser.parse(merged, grab))
    }

    @Test
    fun uiNoiseLines() {
        listOf("1 đơn hàng mới", "9:01", "10:53 phút", "Thời gian làm đơn dự kiến", "Làm xong đơn trong",
            "Có vẻ đơn hàng cần nhiều thời gian chuẩn bị. Chúng tôi sẽ giúp bạn thông báo đến khách hàng.",
            "Nhấn nút quay lại hai lần sẽ đóng ứng dụng").forEach { assertEquals(it, true, OrderParser.isUiNoise(it)) }
        listOf("ít đá", "size L 700ml", "Ngọt Nhiều (150%)", "GF-229").forEach { assertEquals(it, false, OrderParser.isUiNoise(it)) }
    }

    // ---- Số món màn hình báo (C6: đọc thụ động trên máy 720×1600 chỉ thấy món đầu) ---------
    @Test
    fun expectedCountFromHeaderDetectsUnreadItems() {
        val top = OrderParser.parse(screenA.take(12), grab)
        assertEquals(3, top.expectedCount)
        assertEquals(1, top.cupCount)
        assertEquals(3, OrderParser.parse(screenA, grab).expectedCount)
    }

    @Test
    fun expectedCountFromGrabVnItemsForLine() {
        val o = OrderParser.parse(gf229Top + gf229Item1 + gf229Item2 + gf229Bottom, grab)
        assertEquals(2, o.expectedCount)
        assertEquals("bảo hân", o.customer)
    }

    @Test
    fun expectedCountAbsent() = assertEquals(0, OrderParser.parse(screenB, grab).expectedCount)

    @Test
    fun noteLabelWithoutDiacritics() {
        val m = OrderParser.parseManual("2x Tra sua | Size L | ghi chu: it ngot")
        assertEquals(listOf("Size L"), m.items[0].options)
        assertEquals("it ngot", m.items[0].note)
        val s = OrderParser.parse(listOf("GF-1", "1x", "Trà sữa", "Ghi chu: không đá"), grab)
        assertEquals("không đá", s.items[0].note)
    }
}
