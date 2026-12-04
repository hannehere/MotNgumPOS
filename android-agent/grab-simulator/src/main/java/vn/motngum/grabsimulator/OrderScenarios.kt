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
        notificationTitle = "Đơn mới",
        notificationText = code,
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
        return SimulatedOrder(code, "Đơn mới", code, lines)
    }

    fun nextTestCode(): String = "GF-${System.currentTimeMillis().rem(900_000) + 100_000}"

    fun nextBurstStart(): Int = (System.currentTimeMillis().rem(90_000) + 10_000).toInt()
}
