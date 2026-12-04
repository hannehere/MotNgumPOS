package vn.motngum.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.ActivityOptions
import android.app.PendingIntent
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Dịch vụ Trợ năng: đọc chữ trên màn hình của app bán hàng.
 *
 * Đọc qua cây Accessibility chính xác hơn nhiều so với chụp ảnh rồi OCR (không sai dấu tiếng Việt),
 * nên đây là cách chính. Ảnh chụp màn hình vẫn được gửi kèm để lưu bằng chứng, và nếu không đọc
 * được chữ (app vẽ bằng canvas/webview) thì server sẽ OCR ảnh.
 */
class OrderReaderService : AccessibilityService() {

    private data class ReadTask(
        val queueId: Long,
        val packageName: String,
        val notificationKey: String,
        val contentIntent: PendingIntent?,
        val notificationText: String,
        val capturedScreen: List<String>? = null,
    )

    private val handler = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadExecutor()
    private val readQueue = ArrayDeque<ReadTask>()
    private val enqueuedQueueIds = mutableSetOf<Long>()
    private lateinit var prefs: Prefs
    private lateinit var client: ServerClient

    // Chỉ đọc một đơn tại một thời điểm để dữ liệu cuộn không bị trộn giữa các đơn.
    private var currentTask: ReadTask? = null
    private var currentCode: String? = null
    private var expectedCode: String? = null
    private var merged: List<String> = emptyList()
    private var lastSentHash = 0
    private var scrolls = 0
    private var pendingIngests = 0
    private var lastIngestSucceeded = false
    private var finishedScrolling = false
    private val screenshotted = LinkedHashSet<String>()

    // Đọc thụ động: khi hàng đợi trống mà màn hình chi tiết đơn đang mở (nhân viên tự mở đơn,
    // Grab không bắn thông báo vì đang mở sẵn, hoặc tắt "Tự mở đơn") vẫn đọc và lưu đơn.
    private var passiveCode: String? = null
    private var passiveMerged: List<String> = emptyList()
    private var passiveSentHash = 0
    private var expectOrderUntil = 0L
    private var lastScreenshotAt = 0L

    private val captureRunnable = Runnable { capture() }
    private val readTimeoutRunnable = Runnable {
        finishCurrentRead(
            complete = lastIngestSucceeded && finishedScrolling,
            error = "Hết thời gian đọc đơn; cần kiểm tra thủ công",
        )
    }

    override fun onServiceConnected() {
        instance = this
        prefs = Prefs(this)
        client = ServerClient(this)
        applyPackages()
        OrderManager.scheduleAutoPrint(this) // in các đơn còn sót (nếu app vừa khởi động lại)
        AgentLog.add("Đã bật Trợ năng – theo dõi: ${prefs.packages.joinToString()}")
        OrderNotificationListener.instance?.resumePending(markUnavailable = true)
    }

    /** Cập nhật danh sách app theo dõi khi người dùng đổi cài đặt. */
    fun applyPackages() {
        val info = serviceInfo ?: AccessibilityServiceInfo()
        info.packageNames = prefs.packages.toTypedArray()
        serviceInfo = info
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg !in prefs.packages) return
        // gom nhiều sự kiện liên tiếp lại, đọc 1 lần khi màn hình đã ổn định
        handler.removeCallbacks(captureRunnable)
        handler.postDelayed(captureRunnable, 700)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacks(captureRunnable)
        handler.removeCallbacks(readTimeoutRunnable)
        val store = OrderStore.get(this)
        currentTask?.let { store.markNotificationStatus(it.queueId, "queued") }
        readQueue.forEach { store.markNotificationStatus(it.queueId, "queued") }
        currentTask = null
        readQueue.clear()
        enqueuedQueueIds.clear()
        if (instance === this) instance = null
        OrderNotificationListener.instance?.resumePending(markUnavailable = true)
        super.onDestroy()
    }

    // ------------------------------------------------------------ mở đơn ---
    /** Gọi từ NotificationListener. Các đơn được xử lý tuần tự theo thứ tự nhận. */
    fun enqueueOrder(
        queueId: Long,
        pkg: String,
        notificationKey: String,
        contentIntent: PendingIntent?,
        notificationText: String,
    ) {
        handler.post {
            if (currentTask?.queueId == queueId || !enqueuedQueueIds.add(queueId)) return@post
            readQueue.addLast(ReadTask(queueId, pkg, notificationKey, contentIntent, notificationText))
            AgentLog.add("Đơn đã xếp hàng #$queueId (còn ${readQueue.size + if (currentTask != null) 1 else 0})")
            startNextRead()
        }
    }

    /** Phát lại chữ đã chụp nhưng chưa được lưu ở server/local DB trước khi app bị tắt. */
    fun enqueueCapturedScreen(queueId: Long, pkg: String, screenText: String) {
        handler.post {
            if (currentTask?.queueId == queueId || !enqueuedQueueIds.add(queueId)) return@post
            readQueue.addLast(
                ReadTask(queueId, pkg, "", null, "", screenText.lineSequence().toList()),
            )
            AgentLog.add("Khôi phục dữ liệu đã đọc của đơn #$queueId")
            startNextRead()
        }
    }

    fun queuedReadIds(): Set<Long> {
        val ids = readQueue.map { it.queueId }.toMutableSet()
        currentTask?.let { ids.add(it.queueId) }
        return ids
    }

    private fun startNextRead() {
        if (currentTask != null || readQueue.isEmpty()) return
        val task = readQueue.removeFirst()
        currentTask = task
        resetPassive()
        OrderStore.get(this).markNotificationStatus(task.queueId, "processing")
        currentCode = null
        expectedCode = runCatching { Regex(prefs.codeRegex).find(task.notificationText)?.value?.uppercase() }.getOrNull()
        merged = emptyList()
        lastSentHash = 0
        scrolls = 0
        pendingIngests = 0
        lastIngestSucceeded = false
        finishedScrolling = false
        screenshotted.clear()
        expectOrderUntil = System.currentTimeMillis() + READ_TIMEOUT_MS
        handler.removeCallbacks(readTimeoutRunnable)
        handler.postDelayed(readTimeoutRunnable, READ_TIMEOUT_MS)

        val savedScreen = task.capturedScreen
        if (savedScreen != null) {
            pendingIngests = 1
            finishedScrolling = true
            sendScreen(task.packageName, savedScreen) { accepted ->
                handler.post {
                    if (currentTask?.queueId == task.queueId) {
                        pendingIngests = 0
                        lastIngestSucceeded = accepted
                        finishCurrentRead(
                            complete = accepted,
                            error = if (accepted) "" else "Chưa lưu được dữ liệu đã đọc; dữ liệu vẫn còn trong hàng đợi",
                        )
                    }
                }
            }
            return
        }

        wakeScreen()
        var opened = false
        var openedFromNotification = false
        if (task.contentIntent != null) {
            opened = runCatching {
                if (Build.VERSION.SDK_INT >= 34) {
                    val opts = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        ).toBundle()
                    task.contentIntent.send(this, 0, null, null, null, null, opts)
                } else {
                    task.contentIntent.send()
                }
                true
            }.getOrElse {
                AgentLog.add("Không mở được thông báo: ${it.message}")
                false
            }
            openedFromNotification = opened
        }
        if (!opened) {
            packageManager.getLaunchIntentForPackage(task.packageName)?.let {
                it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                opened = runCatching { startActivity(it); true }.getOrDefault(false)
            }
        }
        AgentLog.add(if (opened) "Đang đọc đơn từ ${task.packageName}" else "Không mở được app ${task.packageName}")
        if (!opened || (!openedFromNotification && expectedCode == null)) {
            finishCurrentRead(
                complete = false,
                error = "Không có liên kết thông báo hoặc mã đơn để xác nhận màn hình",
            )
            return
        }
        handler.postDelayed(captureRunnable, 2500)
    }

    private fun finishCurrentRead(complete: Boolean, error: String = "") {
        val task = currentTask ?: return
        handler.removeCallbacks(captureRunnable)
        handler.removeCallbacks(readTimeoutRunnable)
        val status = if (complete) "done" else "needs_review"
        OrderStore.get(this).markNotificationStatus(
            task.queueId,
            status,
            if (complete) "" else error.ifBlank { "Không đọc được đủ mã đơn và món" },
        )
        AgentLog.add(
            if (complete) "Đã đọc xong thông báo #${task.queueId}"
            else "Thông báo #${task.queueId} cần kiểm tra: ${error.ifBlank { "không đọc đủ đơn" }}"
        )
        currentTask = null
        enqueuedQueueIds.remove(task.queueId)
        currentCode = null
        expectedCode = null
        merged = emptyList()
        handler.postDelayed({ startNextRead() }, NEXT_READ_DELAY_MS)
    }

    private fun finishIfReady() {
        if (finishedScrolling && pendingIngests == 0) {
            finishCurrentRead(
                // Đơn dài vượt giới hạn cuộn vẫn tính là đã đọc nếu đã lưu được (chỉ ghi nhật ký),
                // tránh báo "cần kiểm tra" giả cho các đơn đã in.
                complete = lastIngestSucceeded,
                error = if (lastIngestSucceeded) "" else "Không nhận diện được mã đơn hoặc món",
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeScreen() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isInteractive) return
        val wl = pm.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "motngum:wake",
        )
        wl.acquire(10_000)
    }

    // ----------------------------------------------------------- đọc chữ ---
    private fun capture() {
        val task = currentTask ?: return passiveCapture()
        val root = findRoot()
        if (root == null) {
            if (System.currentTimeMillis() < expectOrderUntil) handler.postDelayed(captureRunnable, 1000)
            return
        }
        val pkg = root.packageName?.toString() ?: return
        if (pkg != task.packageName) {
            if (System.currentTimeMillis() < expectOrderUntil) handler.postDelayed(captureRunnable, 1000)
            return
        }
        val lines = ArrayList<String>()
        collect(root, lines, 0)
        // Bỏ chữ giao diện đổi liên tục (đồng hồ đếm ngược…) để các lần đọc khi cuộn ghép khớp nhau
        val clean = dedupeAdjacent(lines.filterNot(OrderParser::isUiNoise))

        val codeRegex = runCatching { Regex(prefs.codeRegex) }.getOrNull()
        val code = codeRegex?.find(clean.joinToString("\n"))?.value
        if (code != null && expectedCode != null && !OrderCodes.sameOrder(code, expectedCode!!)) {
            if (System.currentTimeMillis() < expectOrderUntil) handler.postDelayed(captureRunnable, 1000)
            return
        }

        if (code == null) {
            if (prefs.debugSendAll && clean.isNotEmpty()) sendScreen(pkg, clean)
            // Không đọc được chữ nhưng đang chờ đơn -> chụp màn hình cho server OCR
            if (clean.size < 3 && System.currentTimeMillis() < expectOrderUntil) {
                takeScreenshotAndUpload(pkg, clean, "nocode-${System.currentTimeMillis() / 10_000}")
            }
            if (System.currentTimeMillis() < expectOrderUntil) handler.postDelayed(captureRunnable, 1000)
            return
        }

        if (code != currentCode) {
            currentCode = code
            merged = emptyList()
            lastSentHash = 0
            scrolls = 0
        }
        merged = ScreenMerger.merge(merged, clean)

        val h = merged.hashCode()
        if (h != lastSentHash) {
            lastSentHash = h
            OrderStore.get(this).saveQueuedScreen(task.queueId, merged)
            pendingIngests++
            sendScreen(pkg, merged) { accepted ->
                handler.post {
                    if (currentTask?.queueId == task.queueId) {
                        pendingIngests = (pendingIngests - 1).coerceAtLeast(0)
                        lastIngestSucceeded = accepted
                        finishIfReady()
                    }
                }
            }
        }
        if (prefs.uploadScreenshots && code !in screenshotted) {
            screenshotted.add(code)
            while (screenshotted.size > 50) screenshotted.remove(screenshotted.first())
            takeScreenshotAndUpload(pkg, merged, code)
        }

        // Cuộn xuống để đọc hết món (danh sách dài)
        if (prefs.autoScroll) {
            if (scrolls >= MAX_SCROLLS) {
                finishedScrolling = true
                AgentLog.add("Đơn $code dài hơn $MAX_SCROLLS lần cuộn – kiểm tra tem có đủ món không")
                finishIfReady()
            } else {
                val scrollable = findScrollable(root)
                if (scrollable != null && scrollable.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    scrolls++
                    // Không phụ thuộc việc app bán hàng có phát sự kiện scroll hay không.
                    handler.postDelayed(captureRunnable, 1000)
                } else {
                    finishedScrolling = true
                    finishIfReady()
                }
            }
        } else {
            finishedScrolling = true
            finishIfReady()
        }
    }

    /**
     * Đọc khi không có đơn nào trong hàng đợi: không tự cuộn (nhân viên đang xem màn hình),
     * chỉ đọc phần đang hiển thị; nhân viên tự cuộn thì sự kiện cuộn sẽ gọi lại hàm này.
     * Việc lưu đơn đã chống trùng nên đọc lại cùng một đơn không in thêm tem.
     */
    private fun passiveCapture() {
        val root = findRoot() ?: return
        val pkg = root.packageName?.toString() ?: return
        val lines = ArrayList<String>()
        collect(root, lines, 0)
        // Bỏ chữ giao diện đổi liên tục (đồng hồ đếm ngược…) để các lần đọc khi cuộn ghép khớp nhau
        val clean = dedupeAdjacent(lines.filterNot(OrderParser::isUiNoise))
        val code = runCatching { Regex(prefs.codeRegex) }.getOrNull()?.find(clean.joinToString("\n"))?.value
        if (code == null) {
            if (prefs.debugSendAll && clean.isNotEmpty()) sendScreen(pkg, clean)
            return
        }
        if (code != passiveCode) {
            passiveCode = code
            passiveMerged = emptyList()
            passiveSentHash = 0
        }
        passiveMerged = ScreenMerger.merge(passiveMerged, clean)
        val h = passiveMerged.hashCode()
        if (h == passiveSentHash) return
        passiveSentHash = h
        AgentLog.add("Đọc đơn $code đang mở trên màn hình")
        sendScreen(pkg, passiveMerged)
        if (prefs.uploadScreenshots && code !in screenshotted) {
            screenshotted.add(code)
            while (screenshotted.size > 50) screenshotted.remove(screenshotted.first())
            takeScreenshotAndUpload(pkg, passiveMerged, code)
        }
    }

    private fun resetPassive() {
        passiveCode = null
        passiveMerged = emptyList()
        passiveSentHash = 0
    }

    private fun findRoot(): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { if (it.packageName?.toString() in prefs.packages) return it }
        return windows.asSequence()
            .mapNotNull { it.root }
            .firstOrNull { it.packageName?.toString() in prefs.packages }
    }

    private fun collect(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > 60) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        if (text.isNotEmpty()) text.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach(out::add)
        else if (desc.isNotEmpty() && node.childCount == 0) out.add(desc)
        for (i in 0 until node.childCount) collect(node.getChild(i), out, depth + 1)
    }

    private fun dedupeAdjacent(lines: List<String>): List<String> {
        val out = ArrayList<String>(lines.size)
        for (l in lines) if (out.lastOrNull() != l) out.add(l)
        return out
    }

    private fun findScrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        // Ưu tiên vùng cuộn lớn nhất (danh sách món), bỏ qua các thanh cuộn ngang nhỏ
        var best: AccessibilityNodeInfo? = null
        var bestArea = 0
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(node)
        val r = android.graphics.Rect()
        while (stack.isNotEmpty()) {
            val n = stack.removeLast()
            if (n.isScrollable) {
                n.getBoundsInScreen(r)
                val area = r.width() * r.height()
                if (area > bestArea && r.height() >= r.width() / 3) {
                    best = n; bestArea = area
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let(stack::add)
        }
        return best
    }

    private fun sendScreen(pkg: String, lines: List<String>, onStored: ((Boolean) -> Unit)? = null) {
        if (prefs.standalone) {
            val snapshot = lines.toList()
            bg.execute {
                val id = OrderManager.ingestScreen(this, pkg, snapshot)
                if (id == null && prefs.debugSendAll) AgentLog.add("Màn hình (${snapshot.size} dòng): ${snapshot.take(12).joinToString(" | ")}")
                onStored?.invoke(id != null)
            }
            return
        }
        client.post(
            "/api/agent/screen",
            JSONObject()
                .put("package", pkg)
                .put("lines", JSONArray(lines))
                .put("captured_at", System.currentTimeMillis() / 1000.0),
        ) { status, body ->
            val response = runCatching { JSONObject(body) }.getOrNull()
            val orderId = response?.optLong("order_id", -1L) ?: -1L
            val action = response?.optString("action").orEmpty()
            val accepted = status in 200..299 && orderId > 0 &&
                action in setOf("created", "updated", "unchanged", "changed_after_print")
            if (accepted) {
                val createdAt = ((response?.optDouble("created_at", System.currentTimeMillis() / 1000.0)
                    ?: System.currentTimeMillis() / 1000.0) * 1000).toLong()
                val reference = "${prefs.serverUrl}|$orderId"
                OrderStore.get(this).archiveReceivedOrder(OrderManager.sourceFor(pkg), reference, createdAt)
            }
            onStored?.invoke(accepted)
        }
    }

    // ----------------------------------------------------- chụp màn hình ---
    private fun takeScreenshotAndUpload(pkg: String, lines: List<String>, tag: String) {
        if (Build.VERSION.SDK_INT < 30) return // takeScreenshot cần Android 11+
        val now = System.currentTimeMillis()
        if (now - lastScreenshotAt < 1500) return // giới hạn tần suất của hệ thống
        lastScreenshotAt = now
        takeScreenshot(Display.DEFAULT_DISPLAY, bg, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                result.hardwareBuffer.close()
                if (hw == null) return
                val bmp = hw.copy(Bitmap.Config.ARGB_8888, false)
                hw.recycle()
                val scale = minOf(1f, 900f / bmp.width)
                val small = if (scale < 1f) Bitmap.createScaledBitmap(
                    bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true
                ) else bmp
                val bos = ByteArrayOutputStream()
                small.compress(Bitmap.CompressFormat.JPEG, 75, bos)
                if (prefs.standalone) {
                    saveScreenshotLocally(pkg, tag, bos.toByteArray())
                    return
                }
                AgentLog.add("Đã chụp màn hình ($tag) – gửi server")
                client.post(
                    "/api/agent/screenshot",
                    JSONObject()
                        .put("package", pkg)
                        .put("image_base64", Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP))
                        .put("lines", JSONArray(lines)),
                )
            }

            override fun onFailure(errorCode: Int) {
                AgentLog.add("Chụp màn hình lỗi: $errorCode (app có thể chặn chụp màn hình)")
            }
        })
    }

    /** Lưu ảnh đơn vào bộ nhớ app, gắn vào đơn có mã [code]; xoá ảnh cũ hơn 3 ngày. */
    private fun saveScreenshotLocally(pkg: String, code: String, jpeg: ByteArray) {
        val dir = java.io.File(filesDir, "screenshots").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 3 * 86_400_000L
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        val f = java.io.File(dir, "${System.currentTimeMillis()}-${code.replace(Regex("[^A-Za-z0-9-]"), "_")}.jpg")
        f.writeBytes(jpeg)
        // đợi đơn được lưu xong (ingest chạy trên cùng hàng đợi bg) rồi gắn ảnh
        bg.execute {
            OrderStore.get(this).findRecent(OrderManager.sourceFor(pkg), code)?.let {
                OrderStore.get(this).setScreenshot(it.id, f.absolutePath)
            }
        }
        AgentLog.add("Đã lưu ảnh chụp đơn $code")
    }

    companion object {
        @Volatile
        var instance: OrderReaderService? = null
        private const val MAX_SCROLLS = 10
        private const val READ_TIMEOUT_MS = 120_000L
        private const val NEXT_READ_DELAY_MS = 500L
    }
}
