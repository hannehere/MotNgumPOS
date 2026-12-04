package vn.motngum.grabsimulator

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/** Accessibility-readable order detail screen opened by a simulator notification. */
class OrderDetailActivity : Activity() {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var secondsLeft = 9 * 60 + 1
    private lateinit var timer: TextView
    private val tick = object : Runnable {
        override fun run() {
            secondsLeft = (secondsLeft - 1).coerceAtLeast(0)
            timer.text = "%d:%02d".format(secondsLeft / 60, secondsLeft % 60)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val code = intent.getStringExtra(EXTRA_CODE).orEmpty()
        val lines = intent.getStringArrayListExtra(EXTRA_LINES).orEmpty()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.WHITE)
        }
        // Banner xanh trên cùng như app thật
        root.addView(TextView(this).apply {
            text = "1 đơn hàng mới"
            textSize = 14f
            setBackgroundColor(android.graphics.Color.rgb(214, 245, 214))
            setPadding(dp(16), dp(8), dp(16), dp(8))
        })
        root.addView(TextView(this).apply {
            text = code
            textSize = 19f
            setPadding(dp(16), dp(10), dp(16), dp(10))
        })
        val list = ListView(this).apply {
            adapter = ArrayAdapter(
                this@OrderDetailActivity,
                android.R.layout.simple_list_item_1,
                lines.drop(2),
            )
            dividerHeight = dp(1)
            isVerticalScrollBarEnabled = true
        }
        root.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        // Bảng "Thời gian làm đơn dự kiến" có đồng hồ đếm ngược (chữ đổi liên tục – để test ghép lần đọc)
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        sheet.addView(TextView(this).apply { text = "Thời gian làm đơn dự kiến"; textSize = 17f })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        timer = TextView(this).apply { text = "9:01"; textSize = 24f }
        row.addView(timer)
        row.addView(TextView(this).apply { text = "phút"; textSize = 16f; setPadding(dp(6), dp(6), 0, 0) })
        sheet.addView(row)
        sheet.addView(TextView(this).apply { text = "Vui lòng chuẩn bị xong đơn hàng trong thời gian này"; textSize = 12f })
        sheet.addView(TextView(this).apply {
            text = "Xác nhận"
            textSize = 16f
            setPadding(0, dp(10), 0, 0)
        })
        root.addView(sheet, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setContentView(root)
        handler.postDelayed(tick, 1000)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_CODE = "simulated_order_code"
        const val EXTRA_LINES = "simulated_order_lines"
    }
}
