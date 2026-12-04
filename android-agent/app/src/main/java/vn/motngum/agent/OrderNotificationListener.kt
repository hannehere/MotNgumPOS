package vn.motngum.agent

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Nghe thông báo của app bán hàng (GrabMerchant...). Khi thấy thông báo có đơn:
 *  1. gửi nội dung thông báo về server (để ghi nhật ký / bóc đơn nếu thông báo đủ chi tiết)
 *  2. nhờ OrderReaderService mở thông báo -> vào màn hình chi tiết đơn -> đọc chữ + chụp màn hình.
 */
class OrderNotificationListener : NotificationListenerService() {

    private val recent = LinkedHashMap<String, Long>()

    override fun onListenerConnected() {
        instance = this
        AgentLog.add("Đã bật nghe thông báo")
        if (OrderReaderService.instance == null) {
            runCatching { OrderStore.get(this).recoverInterruptedNotifications() }
        }
        resumePending(markUnavailable = true)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val prefs = Prefs(this)
        val pkg = sbn.packageName ?: return
        if (pkg !in prefs.packages) return

        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = buildString {
            ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.let { append(it).append('\n') }
            ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { append(it).append('\n') }
        }.trim()
        val all = "$title\n$text\n$big"

        val isOrder = runCatching { Regex(prefs.notifRegex, RegexOption.IGNORE_CASE).containsMatchIn(all) }
            .getOrDefault(true)
        if (!isOrder) return

        // Chỉ gộp cùng một notification event; không gộp hai đơn mới cùng tiêu đề/mã thông báo.
        val contentDigest = digest(all)
        val identity = "$pkg|${sbn.key}|${sbn.postTime}|$contentDigest"
        val key = identity
        val now = System.currentTimeMillis()
        recent.entries.removeAll { now - it.value > 60_000 }
        if (recent.containsKey(key)) return
        recent[key] = now

        AgentLog.add("Thông báo đơn từ $pkg: $title – $text")
        if (!prefs.standalone) ServerClient(this).post(
            "/api/agent/notification",
            JSONObject()
                .put("package", pkg)
                .put("title", title)
                .put("text", text)
                .put("big_text", big)
                .put("posted_at", sbn.postTime / 1000.0),
        )

        if (prefs.autoOpen) {
            val store = OrderStore.get(this)
            // Chuông lặp lại của cùng một đơn: không mở lại đơn, tránh giành màn hình của nhân viên
            val repeat = runCatching { store.isRepeatNotification(pkg, sbn.key, contentDigest) }.getOrDefault(false)
            if (repeat) {
                AgentLog.add("Bỏ qua thông báo lặp lại của đơn đang/vừa đọc")
                return
            }
            val queueId = runCatching {
                store.apply {
                    pruneCompletedNotifications()
                }.enqueueNotification(identity, sbn.key, pkg, title, text, big, sbn.postTime)
            }.getOrElse {
                AgentLog.add("Không lưu được thông báo vào hàng đợi: ${it.message}")
                return
            }
            val queueStatus = store.notification(queueId)?.status
            if (queueStatus == "done" || queueStatus == "needs_review") return
            val reader = OrderReaderService.instance
            if (reader == null) {
                AgentLog.add("Đơn đã xếp hàng; bật Trợ năng để bắt đầu đọc")
            } else {
                reader.enqueueOrder(queueId, pkg, sbn.key, n.contentIntent, all)
            }
        }
    }

    /**
     * Reconnect queued events to their live PendingIntent. PendingIntents cannot be
     * reconstructed after process death, so entries whose notifications disappeared
     * are retained for manual review rather than silently discarded.
     */
    fun resumePending(markUnavailable: Boolean = false) {
        val reader = OrderReaderService.instance ?: return
        runCatching {
            val store = OrderStore.get(this)
            val active = activeNotifications.orEmpty()
                .filter { it.packageName in Prefs(this).packages }
            val activeRefs = active.map { "${it.key}|${it.postTime}" }.toSet()
            if (markUnavailable) store.markUnavailableNotificationsForReview(activeRefs, reader.queuedReadIds())

            val pending = store.pendingNotifications()
            for (queued in pending) {
                if (queued.screenText.isNotBlank()) {
                    reader.enqueueCapturedScreen(queued.id, queued.packageName, queued.screenText)
                    continue
                }
                val sbn = active.firstOrNull {
                    it.key == queued.notificationKey && it.postTime == queued.postedAt
                } ?: continue
                val contentIntent = sbn.notification?.contentIntent
                reader.enqueueOrder(
                    queued.id,
                    queued.packageName,
                    queued.notificationKey,
                    contentIntent,
                    listOf(queued.title, queued.text, queued.bigText).joinToString("\n"),
                )
            }
        }.onFailure { AgentLog.add("Không khôi phục được hàng đợi: ${it.message}") }
    }

    fun retryReviewNotifications() {
        if (OrderReaderService.instance == null) return
        runCatching {
            val active = activeNotifications.orEmpty().associateBy { "${it.key}|${it.postTime}" }
            val store = OrderStore.get(this)
            for (item in store.reviewNotifications()) {
                if (item.screenText.isNotBlank()) {
                    store.retryNotification(item.id)
                    OrderReaderService.instance?.enqueueCapturedScreen(item.id, item.packageName, item.screenText)
                } else if ("${item.notificationKey}|${item.postedAt}" in active) {
                    store.retryNotification(item.id)
                }
            }
            resumePending(markUnavailable = false)
        }.onFailure { AgentLog.add("Không thử đọc lại được hàng đợi: ${it.message}") }
    }

    private fun digest(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        @Volatile
        var instance: OrderNotificationListener? = null
    }
}
