package vn.motngum.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build

/** Báo lỗi máy in cho nhân viên: thông báo Android (kể cả khi đang ở màn hình Grab) + chuông. */
object PrinterAlerts {
    private const val CHANNEL = "printer_alerts"
    private const val READY_ID = 1
    private const val RAW_PRINT_FAILURE_ID = 2
    @Volatile private var lastBeepAt = 0L

    fun rawPrintFailed(ctx: Context, reason: String, partial: Boolean) {
        val text = if (partial) {
            "$reason. Có thể đã ra một phần tem – kiểm tra rồi chỉ in lại tem còn thiếu."
        } else {
            "$reason. Chưa in tem nào – kiểm tra máy in rồi thử lại."
        }
        notify(ctx, RAW_PRINT_FAILURE_ID, "⚠ In lỗi", text)
        beep()
    }

    fun printFailed(ctx: Context, order: StoredOrder, reason: String, partial: Boolean) {
        val text = if (partial) "$reason. Có thể đã ra một phần tem – kiểm tra rồi bấm In lại."
        else "$reason. Đơn sẽ tự in khi máy in sẵn sàng."
        notify(ctx, (order.id % 100_000).toInt() + 1000, "⚠ In lỗi đơn ${order.code}", text)
        beep()
    }

    fun printerReady(ctx: Context, needReprint: Int) {
        clearResolvedFailures(ctx)
        val text = if (needReprint > 0) "Còn $needReprint đơn in lỗi giữa chừng – mở app, bấm In lại."
        else "Đã tự in lại các đơn đang chờ."
        notify(ctx, READY_ID, "✅ Máy in đã sẵn sàng", text)
    }

    private fun clearResolvedFailures(ctx: Context) {
        runCatching {
            val manager = ctx.getSystemService(NotificationManager::class.java)
            manager.activeNotifications.forEach { active ->
                val notification = active.notification
                val title = notification.extras.getString(Notification.EXTRA_TITLE).orEmpty()
                val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                val partial = text.contains("có thể đã ra một phần tem", ignoreCase = true)
                if (title.startsWith("⚠ In lỗi") && !partial) manager.cancel(active.tag, active.id)
            }
        }.onFailure { AgentLog.add("Không xoá được cảnh báo máy in cũ: ${it.message}") }
    }

    private fun notify(ctx: Context, id: Int, title: String, text: String) {
        runCatching {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Lỗi máy in", NotificationManager.IMPORTANCE_HIGH)
                        .apply { description = "Hết giấy, mở nắp, mất kết nối máy in" }
                )
            }
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, OrdersActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(ctx))
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            nm.notify(id, n)
        }.onFailure { AgentLog.add("Không hiện được thông báo lỗi máy in: ${it.message}") }
    }

    /** Ba tiếng bíp (không quá 1 lần / 20 giây để không ồn khi nhiều đơn cùng lỗi). */
    private fun beep() {
        val now = System.currentTimeMillis()
        if (now - lastBeepAt < 20_000) return
        lastBeepAt = now
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 1500)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ tg.release() }, 2000)
        }
    }
}
