package vn.motngum.grabsimulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderScenariosTest {
    @Test
    fun singleScenarioCarriesCodeFromNotificationIntoDetailScreen() {
        val order = OrderScenarios.single("GF-303")

        assertEquals("GF-303", order.code)
        assertTrue(order.notificationTitle.contains("Đơn"))
        assertTrue(order.notificationText.contains(order.code))
        assertEquals(order.code, order.lines.first { it == order.code })
        assertTrue(order.lines.any { it.startsWith("1x") })
        assertTrue(order.lines.any { it.startsWith("Size ") })
    }

    @Test
    fun burstScenarioCreatesThreeDistinctOrdersWithMatchingNotificationCodes() {
        val orders = OrderScenarios.burst(901)

        assertEquals(3, orders.size)
        assertEquals(3, orders.map { it.code }.distinct().size)
        assertEquals(listOf("GF-901", "GF-902", "GF-903"), orders.map { it.code })
        assertTrue(orders.all { it.notificationText.contains(it.code) })
    }

    @Test
    fun longScenarioContainsEnoughRowsToExerciseAccessibilityScrolling() {
        val order = OrderScenarios.long("GF-990")

        assertEquals("GF-990", order.code)
        assertTrue(order.lines.size >= 30)
        assertEquals("Tạm tính", order.lines.last { it == "Tạm tính" })
        assertEquals("Chấp nhận", order.lines.last())
    }

    @Test
    fun grabVietnamScenarioMatchesRealLayout() {
        val order = OrderScenarios.grabVietnam("GF-303")
        assertEquals("GF-303", order.lines[1])
        assertTrue(order.lines.contains("Như - 'ÍT ĐÁ'"))
        // giá trị tuỳ chọn luôn có giá ngay sau (kể cả 0) — dấu hiệu parser dùng để bỏ dòng tên nhóm
        val i = order.lines.indexOf("Size M 500ml")
        assertEquals("6.000", order.lines[i + 1])
        assertEquals("Chấp nhận", order.lines.last())
    }
}
