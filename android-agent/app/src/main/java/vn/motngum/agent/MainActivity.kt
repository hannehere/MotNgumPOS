package vn.motngum.agent

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var status: TextView
    private lateinit var log: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        status = findViewById(R.id.status)
        log = findViewById(R.id.log)

        val serverUrl = findViewById<EditText>(R.id.serverUrl).apply { setText(prefs.serverUrl) }
        val apiKey = findViewById<EditText>(R.id.apiKey).apply { setText(prefs.apiKey) }
        val packages = findViewById<EditText>(R.id.packages).apply { setText(prefs.packagesCsv) }
        val notifRegex = findViewById<EditText>(R.id.notifRegex).apply { setText(prefs.notifRegex) }
        val codeRegex = findViewById<EditText>(R.id.codeRegex).apply { setText(prefs.codeRegex) }
        val autoOpen = findViewById<Switch>(R.id.autoOpen).apply { isChecked = prefs.autoOpen }
        val autoScroll = findViewById<Switch>(R.id.autoScroll).apply { isChecked = prefs.autoScroll }
        val uploadShots = findViewById<Switch>(R.id.uploadShots).apply { isChecked = prefs.uploadScreenshots }
        val debugAll = findViewById<Switch>(R.id.debugAll).apply { isChecked = prefs.debugSendAll }
        val standalone = findViewById<Switch>(R.id.standalone).apply { isChecked = prefs.standalone }
        val printerHost = findViewById<EditText>(R.id.printerHost).apply { setText(prefs.printerHost) }
        val printerPort = findViewById<EditText>(R.id.printerPort).apply { setText(prefs.printerPort.toString()) }
        val printDelay = findViewById<EditText>(R.id.printDelay).apply { setText((prefs.printDelayMs / 1000).toString()) }
        val labelW = findViewById<EditText>(R.id.labelW).apply { setText(prefs.labelWidthMm.toString()) }
        val labelH = findViewById<EditText>(R.id.labelH).apply { setText(prefs.labelHeightMm.toString()) }
        val labelGap = findViewById<EditText>(R.id.labelGap).apply { setText(prefs.labelGapMm.toString()) }
        // Chọn nhanh khổ tem có sẵn: điền sẵn rộng/cao/khe; "Khác" để nhập tay.
        val presetIds = mapOf(R.id.preset50x30 to Prefs.LABEL_PRESETS[0], R.id.preset40x30 to Prefs.LABEL_PRESETS[1])
        val presetGroup = findViewById<RadioGroup>(R.id.labelPreset)
        presetGroup.check(presetIds.entries.firstOrNull { it.value == prefs.labelPreset }?.key ?: R.id.presetCustom)
        presetGroup.setOnCheckedChangeListener { _, id ->
            val size = presetIds[id]
            val editable = size == null
            listOf(labelW, labelH, labelGap).forEach { it.isEnabled = editable }
            if (size != null) {
                labelW.setText(size.widthMm.toString())
                labelH.setText(size.heightMm.toString())
                labelGap.setText(size.gapMm.toString())
            }
        }
        listOf(labelW, labelH, labelGap).forEach { it.isEnabled = prefs.labelPreset == null }
        val shopName = findViewById<EditText>(R.id.shopName).apply { setText(prefs.shopName) }
        val autoPrint = findViewById<Switch>(R.id.autoPrint).apply { isChecked = prefs.autoPrint }
        val statusCheck = findViewById<Switch>(R.id.printerStatusCheck).apply { isChecked = prefs.printerStatusCheck }
        findViewById<Button>(R.id.btnPrinterCheck).setOnClickListener {
            prefs.printerHost = printerHost.text.toString()
            prefs.printerPort = printerPort.text.toString().toIntOrNull() ?: 9100
            checkPrinter()
        }

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            val badRegex = listOf(notifRegex, codeRegex).firstOrNull {
                runCatching { Regex(it.text.toString()) }.isFailure
            }
            if (badRegex != null) {
                badRegex.error = "Regex không hợp lệ"
                return@setOnClickListener
            }
            prefs.serverUrl = serverUrl.text.toString()
            prefs.apiKey = apiKey.text.toString()
            prefs.packagesCsv = packages.text.toString()
            prefs.notifRegex = notifRegex.text.toString()
            prefs.codeRegex = codeRegex.text.toString()
            prefs.autoOpen = autoOpen.isChecked
            prefs.autoScroll = autoScroll.isChecked
            prefs.uploadScreenshots = uploadShots.isChecked
            prefs.debugSendAll = debugAll.isChecked
            prefs.standalone = standalone.isChecked
            prefs.printerHost = printerHost.text.toString()
            prefs.printerPort = printerPort.text.toString().toIntOrNull() ?: 9100
            prefs.printDelayMs = (printDelay.text.toString().toLongOrNull() ?: 4).coerceIn(1, 60) * 1000
            prefs.labelWidthMm = labelW.text.toString().toIntOrNull()?.coerceIn(20, 80) ?: 50
            prefs.labelHeightMm = labelH.text.toString().toIntOrNull()?.coerceIn(15, 100) ?: 30
            prefs.labelGapMm = labelGap.text.toString().toIntOrNull()?.coerceIn(0, 10) ?: 2
            prefs.shopName = shopName.text.toString()
            prefs.autoPrint = autoPrint.isChecked
            prefs.printerStatusCheck = statusCheck.isChecked
            OrderReaderService.instance?.applyPackages()
            Toast.makeText(this, "Đã lưu", Toast.LENGTH_SHORT).show()
            refreshStatus()
        }

        findViewById<Button>(R.id.btnTest).setOnClickListener {
            prefs.serverUrl = serverUrl.text.toString()
            prefs.apiKey = apiKey.text.toString()
            ServerClient(this).get("/api/health") { code, body ->
                runOnUiThread {
                    val msg = if (code == 200) "Kết nối OK: $body" else "Không kết nối được ($code): $body"
                    AgentLog.add(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        }

        findViewById<Button>(R.id.btnNotif).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        findViewById<Button>(R.id.btnA11y).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.btnAppInfo).setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.btnBattery).setOnClickListener {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (pm.isIgnoringBatteryOptimizations(packageName)) {
                Toast.makeText(this, "Đã tắt tối ưu pin rồi", Toast.LENGTH_SHORT).show()
            } else {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        AgentLog.listener = { runOnUiThread { log.text = AgentLog.text() } }
        log.text = AgentLog.text()
    }

    override fun onPause() {
        AgentLog.listener = null
        super.onPause()
    }

    /**
     * Chẩn đoán máy in: kết nối + đọc byte trạng thái (<ESC>!?). Dùng để xác nhận XP-365B có trả lời
     * và bit nào là "hết giấy": bấm lúc bình thường, lúc mở nắp, lúc tháo cuộn giấy rồi so sánh.
     */
    private fun checkPrinter() {
        val host = prefs.printerHost
        val port = prefs.printerPort
        Toast.makeText(this, "Đang kiểm tra máy in…", Toast.LENGTH_SHORT).show()
        Thread {
            val report = buildString {
                append("Máy in: $host:$port\n")
                if (host.isBlank()) { append("❌ Chưa nhập IP máy in"); return@buildString }
                try {
                    java.net.Socket().use { s ->
                        val t0 = System.currentTimeMillis()
                        s.connect(java.net.InetSocketAddress(host, port), 4000)
                        append("✅ Kết nối được (${System.currentTimeMillis() - t0} ms)\n\n")
                        val st = Printer.queryStatus(s.getInputStream(), s.getOutputStream(), s, 2000)
                        if (st == null) {
                            append("⚠ Máy in KHÔNG trả lời lệnh trạng thái <ESC>!?\n")
                            append("→ Không phát hiện được hết giấy. App vẫn in bình thường.\n")
                        } else {
                            append("Byte trạng thái: ${PrinterStatus.hex(st)}\n")
                            append("Hiểu là: ${PrinterStatus.describe(st)}\n")
                        }
                    }
                } catch (e: Exception) {
                    append("❌ Không kết nối được: ${e.message}\n")
                    append("→ Kiểm tra IP, dây LAN, máy in đã bật, tablet cùng mạng WiFi với router của máy in.\n")
                }
                append("\nĐể xác nhận: bấm kiểm tra 3 lần – lúc bình thường, lúc MỞ NẮP, lúc THÁO CUỘN GIẤY – ")
                append("rồi copy cả 3 kết quả gửi cho người cài đặt.")
            }
            AgentLog.add(report.lineSequence().filter { it.startsWith("Byte") || it.startsWith("⚠") || it.startsWith("❌") }.joinToString(" | "))
            runOnUiThread {
                android.app.AlertDialog.Builder(this).setTitle("Kiểm tra máy in").setMessage(report)
                    .setPositiveButton("Copy") { _, _ ->
                        (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                            .setPrimaryClip(android.content.ClipData.newPlainText("printer", report))
                        Toast.makeText(this, "Đã copy", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Đóng", null).show()
            }
        }.start()
    }

    private fun refreshStatus() {
        val notifOk = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(ComponentName(this, OrderNotificationListener::class.java).flattenToString()) == true
        val a11yOk = OrderReaderService.instance != null
        status.text = buildString {
            append(if (notifOk) "✅" else "❌").append(" Quyền đọc thông báo\n")
            append(if (a11yOk) "✅" else "❌").append(" Trợ năng đọc đơn hàng\n")
            append("Máy chủ: ").append(prefs.serverUrl)
        }
    }
}
