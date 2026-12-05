package vn.motngum.agent

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrinterAlertsTest {
    @Test
    fun rawPrintFailurePostsActionablePrinterAlert() {
        val context = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        PrinterAlerts.rawPrintFailed(context, "Mở đầu in", partial = false)

        val manager = context.getSystemService(NotificationManager::class.java)
        val notification = Shadows.shadowOf(manager).allNotifications.single()
        val text = notification.extras.getString(Notification.EXTRA_TEXT).orEmpty()
        assertEquals("⚠ In lỗi", notification.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(text.contains("Mở đầu in"))
        assertTrue(text.contains("chưa in", ignoreCase = true))
    }

    @Test
    fun partialRawPrintFailureWarnsNotToRepeatWholeOrder() {
        val context = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        PrinterAlerts.rawPrintFailed(context, "Hết giấy khi đang in", partial = true)

        val manager = context.getSystemService(NotificationManager::class.java)
        val notification = Shadows.shadowOf(manager).allNotifications.single()
        val text = notification.extras.getString(Notification.EXTRA_TEXT).orEmpty()
        assertTrue(text.contains("một phần tem"))
        assertTrue(text.contains("in lại"))
    }

    @Test
    fun printerReadyClearsRecoverableAlertsButKeepsPartialPrintWarning() {
        val context = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancelAll()
        val recoverable = testOrder(101, "GF-101")
        val partial = testOrder(102, "GF-102")

        PrinterAlerts.printFailed(context, recoverable, "Hết giấy", partial = false)
        PrinterAlerts.printFailed(context, partial, "Hết giấy khi đang in", partial = true)
        PrinterAlerts.printerReady(context, needReprint = 1)

        val active = Shadows.shadowOf(manager).allNotifications
        val titles = active.map { it.extras.getString(Notification.EXTRA_TITLE).orEmpty() }
        val texts = active.map { it.extras.getString(Notification.EXTRA_TEXT).orEmpty() }
        assertTrue(titles.any { it == "✅ Máy in đã sẵn sàng" })
        assertFalse(titles.any { it.contains("GF-101") })
        assertTrue(titles.any { it.contains("GF-102") })
        assertTrue(texts.any { it.contains("một phần tem") })
    }

    private fun testOrder(id: Long, code: String) = StoredOrder(
        id, "grab", code, "", "", emptyList(), "new", false, 0, "", "",
        System.currentTimeMillis(), System.currentTimeMillis(),
    )
}
