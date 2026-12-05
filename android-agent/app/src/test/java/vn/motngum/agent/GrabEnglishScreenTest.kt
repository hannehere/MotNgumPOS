package vn.motngum.agent

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * GrabMerchant giao diện tiếng Anh (Flutter), đọc trên máy quầy ngày 2026-12-05.
 * Fixture: chữ trên màn hình chi tiết đơn GF-517 (đã thay mã booking / mã giảm giá).
 */
class GrabEnglishScreenTest {
    private val grab = listOf(Regex(Prefs.DEFAULT_CODE_REGEX))
    private val gf517 = javaClass.classLoader!!.getResource("grab_en_gf517.txt")!!
        .readText(Charsets.UTF_8).lines()

    @Test
    fun englishItemsForLineGivesCountAndHidesMaskedCustomer() {
        val o = OrderParser.parse(gf517, grab)
        assertEquals("GF-517", o.code)
        assertEquals(2, o.expectedCount)
        assertEquals("", o.customer)
        assertEquals(1, OrderParser.parse(listOf("GF-1", "1 item for Lan", "1x", "Trà sữa"), grab).expectedCount)
        assertEquals("Lan", OrderParser.parse(listOf("GF-1", "1 item for Lan", "1x", "Trà sữa"), grab).customer)
    }

    @Test
    fun englishGf517Items() {
        val o = OrderParser.parse(gf517, grab)
        assertEquals(listOf(1 to "Trà Đẹp “Đạp gió rẽ sóng”", 1 to "Lục trà sữa Kem Bắp"), o.items.map { it.qty to it.name })
        assertEquals(listOf("Have a good day bae", "Thạch dừa", "Đá Riêng"), o.items[0].options)
        assertEquals("Toping riêng", o.items[0].note)
        assertEquals(
            listOf("Đá Riêng", "Ngọt Xíu Xiu (50%)", "size M 500ml", "Mệt thì nghỉ còn Matcha,CF để sốp lo nha"),
            o.items[1].options,
        )
        assertEquals("Toping riêng", o.items[1].note)
    }

    // ---- Đọc cây Trợ năng: Flutter đặt cả khối chữ vào content-desc của nút có nút con (biểu tượng) ----
    private data class N(val text: String = "", val desc: String = "", val kids: List<N> = emptyList())

    private fun read(root: N) = ScreenText.collect(root, { it.text }, { it.desc }, { it.kids })

    @Test
    fun flutterDescriptionOnNodeWithIconChildrenIsRead() {
        val icon = N()
        val root = N(kids = listOf(
            N(desc = "GF-517"),
            N(desc = "2 items for ***\nNo cutlery\n1x\nTrà Đẹp\n34.000", kids = listOf(icon, icon)),
        ))
        assertEquals(listOf("GF-517", "2 items for ***", "No cutlery", "1x", "Trà Đẹp", "34.000"), read(root))
    }

    @Test
    fun containerDescriptionIsSkippedWhenChildrenHaveText() {
        val root = N(desc = "Nút đơn hàng", kids = listOf(N(text = "GF-1"), N(text = "1x Trà sữa")))
        assertEquals(listOf("GF-1", "1x Trà sữa"), read(root))
    }

    @Test
    fun textWinsOverDescriptionOnSameNode() {
        assertEquals(listOf("Size L"), read(N(text = "Size L", desc = "mô tả")))
    }
}
