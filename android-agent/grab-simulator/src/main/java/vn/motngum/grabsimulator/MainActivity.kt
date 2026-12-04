package vn.motngum.grabsimulator

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var nextNotificationId = 1
    private var afterPermission: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createNotificationChannel()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(24))
        }
        content.addView(TextView(this).apply {
            text = "MotNgum Order Simulator"
            textSize = 24f
            setPadding(0, 0, 0, dp(8))
        })
        content.addView(TextView(this).apply {
            text = "Ứng dụng test độc lập — không kết nối hoặc gửi đơn tới Grab."
            textSize = 15f
            setPadding(0, 0, 0, dp(12))
        })
        content.addView(TextView(this).apply {
            text = buildString {
                append("Package cần thêm vào MotNgum → Cài đặt → App bán hàng cần theo dõi:\n")
                append(packageName)
                append("\n\nBật quyền thông báo cho simulator, sau đó bật quyền đọc thông báo và Trợ năng cho MotNgum.")
            }
            textSize = 14f
            setTextIsSelectable(true)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        })

        content.addView(actionButton("Gửi 1 đơn mẫu") {
            withNotificationPermission { postOrder(OrderScenarios.single(OrderScenarios.nextTestCode())) }
        })
        content.addView(actionButton("Gửi 3 đơn liên tiếp (test FIFO)") {
            withNotificationPermission {
                OrderScenarios.burst(OrderScenarios.nextBurstStart()).forEachIndexed { index, order ->
                    handler.postDelayed({ postOrder(order) }, index * BURST_INTERVAL_MS)
                }
                toast("Đã xếp 3 notification mô phỏng")
            }
        })
        content.addView(actionButton("Gửi đơn dài (test cuộn)") {
            withNotificationPermission { postOrder(OrderScenarios.long(OrderScenarios.nextTestCode())) }
        })
        content.addView(actionButton("Gửi đơn kiểu Grab Việt Nam (nhóm tuỳ chọn + ghi chú)") {
            withNotificationPermission { postOrder(OrderScenarios.grabVietnam(OrderScenarios.nextTestCode())) }
        })
        content.addView(actionButton("Gửi đơn GF-229 (ghi chú \"ít đá\", topping, lời nhắn)") {
            withNotificationPermission { postOrder(OrderScenarios.grabVietnamGf229(OrderScenarios.nextTestCode())) }
        })
        content.addView(actionButton("Đổ chuông lặp 3 lần cùng 1 đơn (test chống mở trùng)") {
            withNotificationPermission {
                val order = OrderScenarios.single(OrderScenarios.nextTestCode())
                val id = nextNotificationId++
                repeat(3) { i -> handler.postDelayed({ postOrder(order, id) }, i * REPEAT_INTERVAL_MS) }
                toast("Sẽ đăng lại thông báo ${order.code} 3 lần")
            }
        })
        content.addView(actionButton("Huỷ notification mô phỏng") {
            getSystemService(NotificationManager::class.java).cancelAll()
            toast("Đã huỷ notification của simulator")
        })

        setContentView(ScrollView(this).apply { addView(content) })
    }

    private fun withNotificationPermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) {
            action()
            return
        }
        afterPermission = action
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_NOTIFICATIONS) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) afterPermission?.invoke()
        else toast("Cần cho phép thông báo để chạy mô phỏng")
        afterPermission = null
    }

    /** [notificationId] giống nhau = Android coi là cập nhật cùng một thông báo (như chuông lặp của Grab). */
    private fun postOrder(order: SimulatedOrder, notificationId: Int = nextNotificationId++) {
        val id = notificationId
        val detailIntent = Intent(this, OrderDetailActivity::class.java).apply {
            putExtra(OrderDetailActivity.EXTRA_CODE, order.code)
            putStringArrayListExtra(OrderDetailActivity.EXTRA_LINES, ArrayList(order.lines))
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            id,
            detailIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(order.notificationTitle)
            .setContentText(order.notificationText)
            .setStyle(Notification.BigTextStyle().bigText("${order.notificationText} — chạm để xem chi tiết đơn"))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()

        getSystemService(NotificationManager::class.java).notify(id, notification)
        toast("Đã gửi ${order.code}")
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Đơn mô phỏng",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "Notification giả lập để kiểm tra MotNgum POS" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        minHeight = dp(52)
        gravity = Gravity.CENTER
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(8)
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val CHANNEL_ID = "motngum_simulator_orders"
        private const val REQUEST_NOTIFICATIONS = 301
        private const val BURST_INTERVAL_MS = 250L
        private const val REPEAT_INTERVAL_MS = 4000L
    }
}
