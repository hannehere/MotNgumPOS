package vn.motngum.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrderArchiveTest {
    @Test
    fun archivesEachReceivedOrderOnceAndKeepsDailySourceCounts() {
        val context = RuntimeEnvironment.getApplication()
        val store = OrderStore.get(context)
        val day = LocalDate.of(2001, 1, 2)
            .atTime(12, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

        assertTrue(store.archiveReceivedOrder("grab", "server-a:42", day))
        assertFalse(store.archiveReceivedOrder("grab", "server-a:42", day))
        assertTrue(store.archiveReceivedOrder("shopeefood", "server-a:43", day))
        assertFalse(store.archiveReceivedOrder("manual", "local:manual-1", day))

        val totals = store.dailyArchive(3650).first { it.day == "2001-01-02" }
        assertEquals(2, totals.total)
        assertEquals(mapOf("grab" to 1, "shopeefood" to 1), totals.bySource)
    }

    @Test
    fun notificationQueueIsFifoPersistentAndDeduplicated() {
        val context = RuntimeEnvironment.getApplication()
        val store = OrderStore.get(context)

        val first = store.enqueueNotification("notif-1", "key-1", "com.grab.merchant", "Đơn mới", "GF-1", "", 1000)
        val duplicate = store.enqueueNotification("notif-1", "key-1", "com.grab.merchant", "Đơn mới", "GF-1", "", 1000)
        val second = store.enqueueNotification("notif-2", "key-2", "com.grab.merchant", "Đơn mới", "GF-2", "", 2000)

        assertEquals(first, duplicate)
        assertTrue(first < second)
        assertEquals(listOf(first, second), store.pendingNotifications().map { it.id })
        store.saveQueuedScreen(first, listOf("GF-1", "1x Trà sữa"))
        assertEquals("GF-1\n1x Trà sữa", store.notification(first)!!.screenText)

        store.markNotificationStatus(first, "processing")
        store.recoverInterruptedNotifications()
        assertEquals("queued", store.notification(first)!!.status)

        store.markUnavailableNotificationsForReview(emptySet())
        // A captured screen is recoverable even when Android has removed its notification.
        assertEquals("queued", store.notification(first)!!.status)
        store.saveQueuedScreen(second, listOf("GF-2", "1x Trà sữa"))
        store.markUnavailableNotificationsForReview(emptySet())
        assertEquals("queued", store.notification(first)!!.status)
        assertEquals("needs_review", store.notification(second)!!.status)
        store.retryNotification(second)
        assertEquals("queued", store.notification(second)!!.status)
        store.markNotificationStatus(first, "done")
        assertEquals("", store.notification(first)!!.screenText)
    }
}
