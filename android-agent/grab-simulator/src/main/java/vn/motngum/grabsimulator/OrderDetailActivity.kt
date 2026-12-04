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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val code = intent.getStringExtra(EXTRA_CODE).orEmpty()
        val lines = intent.getStringArrayListExtra(EXTRA_LINES).orEmpty()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.WHITE)
        }
        root.addView(TextView(this).apply {
            text = "Chi tiết đơn hàng"
            textSize = 20f
            setPadding(dp(16), dp(12), dp(16), dp(8))
        })
        root.addView(TextView(this).apply {
            text = code
            textSize = 19f
            setPadding(dp(16), 0, dp(16), dp(10))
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
        root.addView(TextView(this).apply {
            text = "Chấp nhận (chỉ mô phỏng)"
            textSize = 16f
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setContentView(root)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_CODE = "simulated_order_code"
        const val EXTRA_LINES = "simulated_order_lines"
    }
}
