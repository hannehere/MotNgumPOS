package vn.motngum.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Đơn màn hình báo "3 món" mà mới đọc được 1 ly thì không tự in (C6 trong docs/TEST_PLAN.md). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IncompleteOrderTest {
    private val grab = listOf(Regex(Prefs.DEFAULT_CODE_REGEX))
    private val full = listOf(
        "GF-720354", "Nguyễn V. A", "Giao hàng", "3 món", "1x", "Trà sữa trân châu đường đen", "45.000₫",
        "Size L", "50% đường", "Ít đá", "Ghi chú: không lấy ống hút", "2x", "Trà đào cam sả", "70.000₫", "Size M",
        "Tạm tính", "115.000₫",
    )

    @Test
    fun incompleteOrderWaitsUntilAllItemsAreRead() {
        val store = OrderStore.get(RuntimeEnvironment.getApplication())
        val firstScreen = OrderParser.parse(full.take(11), grab)

        val (partial, action) = store.upsertParsed("grabsimulator", firstScreen, "")
        assertEquals("created", action)
        assertEquals(3, partial.expectedCount)
        assertEquals(1, partial.cupCount)
        assertTrue(partial.isIncomplete)
        assertTrue(store.dueForPrint(0).isEmpty())

        val (done, _) = store.upsertParsed("grabsimulator", OrderParser.parse(full, grab), "")
        assertEquals(false, done.isIncomplete)
        assertEquals(listOf(done.id), store.dueForPrint(0).map { it.id })
    }

    @Test
    fun orderWithoutCountPrintsAsBefore() {
        val store = OrderStore.get(RuntimeEnvironment.getApplication())
        val noCount = OrderParser.parse(full.filterNot { it == "3 món" }.take(10), grab)
        val (o, _) = store.upsertParsed("grabsimulator", noCount, "")
        assertEquals(0, o.expectedCount)
        assertEquals(listOf(o.id), store.dueForPrint(0).map { it.id })
    }
}
