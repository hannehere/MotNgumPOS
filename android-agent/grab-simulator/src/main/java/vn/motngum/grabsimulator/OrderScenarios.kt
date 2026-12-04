package vn.motngum.grabsimulator

data class SimulatedOrder(
    val code: String,
    val notificationTitle: String,
    val notificationText: String,
    val lines: List<String>,
)

/** Synthetic, non-production orders used to exercise MotNgum's notification and reader pipeline. */
object OrderScenarios {
    fun single(code: String): SimulatedOrder = SimulatedOrder(
        code = code,
        notificationTitle = notificationTitle(code),
        notificationText = NOTIFICATION_TEXT,
        lines = listOf(
            "Chi tiết đơn hàng",
            code,
            "Nguyễn V. A",
            "Giao hàng",
            "3 món",
            "1x",
            "Trà sữa trân châu đường đen",
            "45.000₫",
            "Size L",
            "50% đường",
            "Ít đá",
            "Ghi chú: không lấy ống hút",
            "2x",
            "Trà đào cam sả",
            "70.000₫",
            "Size M",
            "Tạm tính",
            "115.000₫",
            "Chấp nhận",
        ),
    )

    fun burst(firstCode: Int): List<SimulatedOrder> =
        (0..2).map { single("GF-${firstCode + it}") }

    fun long(code: String): SimulatedOrder {
        val lines = mutableListOf(
            "Chi tiết đơn hàng",
            code,
            "Khách thử nghiệm",
            "Giao hàng",
            "4 món",
        )
        val items = listOf(
            "Trà sữa trân châu đường đen",
            "Cà phê kem muối",
            "Trà đào cam sả",
            "Sữa tươi trân châu đường đen",
        )
        items.forEachIndexed { index, name ->
            lines += listOf(
                "1x",
                name,
                "${35 + index * 5}.000₫",
                "Size Cf",
                if (index % 2 == 0) "Size L 700ml" else "Size M 500ml",
                "6.000",
                "Độ Ngọt",
                if (index % 2 == 0) "Ngọt Xíu Xiu (50%)" else "Ít ngọt",
                "0",
                "Đá Hong",
                if (index % 2 == 0) "Đá Chung" else "Ít đá",
                "0",
                "Ghi chú: đơn mô phỏng ${index + 1}",
            )
        }
        lines += listOf("Tạm tính", "170.000₫", "Chấp nhận")
        return SimulatedOrder(code, notificationTitle(code), NOTIFICATION_TEXT, lines)
    }

    /**
     * Bố cục giống màn hình GrabMerchant Việt Nam thật (đơn GF-303): tuỳ chọn gồm tên nhóm → giá trị → giá,
     * ghi chú dạng `Tên - 'nội dung'`, có emoji.
     */
    fun grabVietnam(code: String): SimulatedOrder = SimulatedOrder(
        code = code,
        notificationTitle = notificationTitle(code),
        notificationText = NOTIFICATION_TEXT,
        lines = listOf(
            "Chi tiết đơn hàng", code,
            "1x", "Cà phê kem dẻo Buôn Mê", "33.000",
            "Như - 'ÍT ĐÁ'",
            "Size Cf", "Size M 500ml", "6.000",
            "Đá Hong", "Đá Chung", "0",
            "Độ Ngọt", "Ngọt Xíu Xiu (50%)", "0",
            "Trộn kem muối nha", "Trộn đều kem muối", "0",
            "1x", "Bạc-Xỉu", "28.000",
            "vợ hồ đông quan - 'sốp ghi hộ em lời nhắn “cày một ngày hà an huy gần thêm một hàng” cho em có động lực với'",
            "Khách thêm trà đá chọn giúp sốp nha 🥰", "Trà đá", "0",
            "Size Cf", "Size L 700ml", "9.000",
            "Loại Sữa", "Sữa tươi", "0",
            "Độ Ngọt", "Ngọt Xíu Xiu (50%)", "0",
            "Tạm tính", "76.000", "Chấp nhận",
        ),
    )

    /**
     * Theo video đơn thật GF-229: ô ghi chú "ít đá" ngay dưới tên món (không có tên khách),
     * dòng "2 sản phẩm cho …", nhóm "Lời nhắn nhủ cho khách iu", topping có giá.
     */
    fun grabVietnamGf229(code: String): SimulatedOrder = SimulatedOrder(
        code = code,
        notificationTitle = notificationTitle(code),
        notificationText = NOTIFICATION_TEXT,
        lines = listOf(
            "Chi tiết đơn hàng", code,
            "2 sản phẩm cho bảo hân", "Khách hàng mới", "Tải lên bằng chứng chuẩn bị", "Không cần dụng cụ ăn uống",
            "1x", "Cacao Mint", "35.000",
            "Kích cỡ", "size M 500ml", "0", "Loại Sữa", "Sữa tươi", "0", "Độ Ngọt", "Ngọt Đúng Nè (100%)", "0",
            "Đá Hong", "Đá Riêng", "0", "Topping", "Choco tảng (khúc bạch choco)", "10.000",
            "Lời nhắn nhủ cho khách iu 🫶", "Have a good day bae", "0",
            "1x", "Hojicha Latte", "33.000", "ít đá",
            "Lời nhắn nhủ cho khách iu 🫶", "Have a good day bae", "0", "Loại Sữa", "Sữa tươi", "0",
            "Độ Ngọt", "Ngọt Nhiều (150%)", "0", "Đá Hong", "Đá Chung", "0", "Kích cỡ", "size L 700ml", "8.000",
            "Chỉnh sửa đơn hàng", "Tổng (tạm tính)", "86.000₫", "Bao gồm thuế (0₫)",
        ),
    )

    /** Mẫu thông báo thật của GrabMerchant VN. */
    fun notificationTitle(code: String) = "Có đơn hàng mới: $code"
    const val NOTIFICATION_TEXT = "Vui lòng bắt tay chuẩn bị đơn ngay."

    fun nextTestCode(): String = "GF-${System.currentTimeMillis().rem(900_000) + 100_000}"

    fun nextBurstStart(): Int = (System.currentTimeMillis().rem(90_000) + 10_000).toInt()
}
