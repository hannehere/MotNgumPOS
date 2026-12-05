package vn.motngum.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Nhân viên mở lại đơn đã giao / đã huỷ trong lịch sử GrabMerchant: chỉ lưu (để Xem tem / In lại tay),
 * không tự in, không tính vào số đơn nhận hôm nay. (Lỗi gặp khi test E1 ngày 2026-12-05.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClosedOrderTest {
    private val grab = listOf(Regex(Prefs.DEFAULT_CODE_REGEX))
    private val gf517 = javaClass.classLoader!!.getResource("grab_en_gf517.txt")!!
        .readText(Charsets.UTF_8).lines()
    private val live = listOf("1 đơn hàng mới", "GF-229", "2 sản phẩm cho bảo hân", "1x", "Cacao Mint", "35.000",
        "1x", "Hojicha Latte", "33.000", "Tổng (tạm tính)", "68.000₫", "Xác nhận")

    @Test
    fun parserFlagsDeliveredCompletedAndCancelledScreens() {
        assertTrue(OrderParser.parse(gf517, grab).isClosed)
        assertFalse(OrderParser.parse(live, grab).isClosed)
        listOf("Completed", "Cancelled", "Đã giao", "Đã hoàn thành", "Đã huỷ", "Đơn đã hủy").forEach { status ->
            assertTrue(status, OrderParser.parse(listOf("GF-1", status, "1x", "Trà sữa"), grab).isClosed)
        }
        // Chữ trạng thái nằm trong tên món / tuỳ chọn thì không tính
        assertFalse(OrderParser.parse(listOf("GF-1", "1x", "Trà sữa", "Completed"), grab).isClosed)
    }

    @Test
    fun closedOrderIsStoredAsDoneAndNeverAutoPrinted() {
        val app = RuntimeEnvironment.getApplication()
        val id = OrderManager.ingestScreen(app, "com.grab.merchant", gf517)!!
        val store = OrderStore.get(app)
        assertEquals("done", store.get(id)!!.status)
        assertTrue(store.dueForPrint(0).isEmpty())
        assertTrue(store.dailyArchive(1).none { "grab" in it.bySource })
    }

    @Test
    fun unprintedNewOrderThatIsNowClosedIsNotPrinted() {
        val app = RuntimeEnvironment.getApplication()
        val store = OrderStore.get(app)
        val open = OrderParser.parse(gf517.filterNot { it == "Delivered" }.take(20), grab)
        val (o, _) = store.upsertParsed("grab", open, "")
        assertEquals("new", o.status)
        store.upsertParsed("grab", OrderParser.parse(gf517, grab), "")
        assertEquals("done", store.get(o.id)!!.status)
        assertTrue(store.dueForPrint(0).isEmpty())
    }
}
