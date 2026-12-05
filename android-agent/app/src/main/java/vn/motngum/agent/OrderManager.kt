package vn.motngum.agent

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Bộ não của chế độ tự chạy trên tablet:
 * chữ màn hình -> tách món -> lưu đơn -> chờ đủ món -> vẽ tem -> gửi lệnh TSPL tới máy in qua LAN.
 */
object OrderManager {
    private val main = Handler(Looper.getMainLooper())
    private val printer = Executors.newSingleThreadExecutor()
    private val listeners = mutableSetOf<() -> Unit>()

    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners.add(l) }
    fun removeListener(l: () -> Unit) = synchronized(listeners) { listeners.remove(l) }
    private fun notifyChanged() = main.post { synchronized(listeners) { listeners.toList() }.forEach { it() } }

    fun sourceFor(pkg: String) = when (pkg) {
        "com.grab.merchant" -> "grab"
        else -> pkg.substringAfterLast('.').lowercase()
    }

    /** Nhận chữ đọc được từ màn hình app bán hàng. Trả về id đơn (nếu có). */
    fun ingestScreen(context: Context, pkg: String, lines: List<String>): Long? {
        val prefs = Prefs(context)
        val code = runCatching { Regex(prefs.codeRegex) }.getOrElse { Regex(Prefs.DEFAULT_CODE_REGEX) }
        val parsed = OrderParser.parse(lines, listOf(code))
        if (parsed.code.isEmpty() || parsed.items.isEmpty()) return null
        val store = OrderStore.get(context)
        val (order, action) = store.upsertParsed(sourceFor(pkg), parsed, lines.joinToString("\n"))
        // Đơn cũ mở lại từ lịch sử (đã giao/huỷ) không tính là đơn nhận mới
        if (!parsed.isClosed) store.archiveReceivedOrder(order.source, "local:${order.id}", order.createdAt)
        AgentLog.add(
            if (parsed.isClosed) "Đơn ${order.code} đã giao/huỷ – chỉ lưu, không tự in (${order.cupCount} ly)"
            else "Đơn ${order.code}: $action – ${order.cupCount} ly"
        )
        if (action != "unchanged") {
            notifyChanged()
            scheduleAutoPrint(context)
        }
        return order.id
    }

    // ------------------------------------------------------------------ in ---
    private var appContext: Context? = null

    /** Chờ đơn ổn định (không đổi trong N giây, để kịp cuộn đọc hết món) rồi in. */
    fun scheduleAutoPrint(context: Context) {
        appContext = context.applicationContext
        val prefs = Prefs(context)
        if (!prefs.autoPrint) return
        main.removeCallbacksAndMessages(TOKEN)
        main.postAtTime({ runDuePrints() }, TOKEN, android.os.SystemClock.uptimeMillis() + prefs.printDelayMs + 200)
    }

    fun runDuePrints() {
        val ctx = appContext ?: return
        val prefs = Prefs(ctx)
        if (!prefs.autoPrint) return
        for (o in OrderStore.get(ctx).dueForPrint(prefs.printDelayMs)) print(ctx, o.id, null, auto = true)
    }

    fun print(context: Context, orderId: Long, only: List<Int>? = null, auto: Boolean = false, done: ((String?) -> Unit)? = null) {
        val ctx = context.applicationContext
        appContext = ctx
        printer.execute {
            val store = OrderStore.get(ctx)
            val order = store.get(orderId)
            val err = if (order == null) "Không tìm thấy đơn" else try {
                val prefs = Prefs(ctx)
                val images = Labels.renderOrder(order, prefs.labelSize, prefs.shopName, only).map(Labels::toMono)
                Printer.print(
                    prefs.printerHost, prefs.printerPort, Tspl.job(images, prefs.labelSize, prefs.printDensity),
                    images.size, prefs.printerStatusCheck,
                )
                store.markPrinted(orderId)
                AgentLog.add("Đã in ${images.size} tem đơn ${order.code}")
                null
            } catch (e: Exception) {
                val pe = e as? PrinterException
                val partial = pe?.partial ?: false
                val reason = e.message ?: e.toString()
                // Lỗi trước khi in (hết giấy, mất kết nối): đơn tự in vẫn để chờ tự in lại khi máy sẵn sàng.
                // Lỗi giữa chừng: có thể đã ra vài tem -> không tự in lại cả đơn, chờ nhân viên.
                store.setPrintError(orderId, reason, blockAutoRetry = partial || !auto)
                AgentLog.add("In lỗi đơn ${order.code}: $reason")
                PrinterAlerts.printFailed(ctx, order, reason, partial)
                startPrinterWatch(ctx)
                if (partial) "In lỗi giữa chừng: $reason – kiểm tra tem đã ra, bấm In lại hoặc in từng tem"
                else "Không in được: $reason"
            }
            notifyChanged()
            done?.let { cb -> main.post { cb(err) } }
        }
    }

    fun sendRaw(context: Context, data: ByteArray, labelCount: Int = 0, done: (String?) -> Unit) {
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        printer.execute {
            val err = try {
                Printer.print(prefs.printerHost, prefs.printerPort, data, labelCount, prefs.printerStatusCheck && labelCount > 0)
                null
            } catch (e: Exception) {
                if (labelCount > 0) {
                    val printerError = e as? PrinterException
                    PrinterAlerts.rawPrintFailed(
                        ctx,
                        printerError?.message ?: e.message ?: "Lỗi máy in",
                        printerError?.partial ?: false,
                    )
                }
                "Không in được: ${e.message}"
            }
            notifyChanged()
            main.post { done(err) }
        }
    }

    // ------------------------------------------------- theo dõi máy in lỗi ---
    private var watching = false
    private var wasBlocked = false

    /**
     * Khi có đơn in lỗi: cứ [WATCH_INTERVAL_MS] hỏi trạng thái máy in một lần. Máy sẵn sàng trở lại thì
     * tự in các đơn chưa in được tem nào, và báo nhân viên in lại các đơn lỗi giữa chừng.
     */
    fun startPrinterWatch(context: Context) {
        appContext = context.applicationContext
        main.post {
            if (watching) return@post
            watching = true
            main.postDelayed(watchRunnable, WATCH_INTERVAL_MS)
        }
    }

    private val watchRunnable: Runnable = Runnable {
        val ctx = appContext
        if (ctx == null) { watching = false; return@Runnable }
        printer.execute {
            val store = OrderStore.get(ctx)
            val failed = store.ordersWithPrintError()
            if (failed.isEmpty()) {
                main.post { watching = false }
                return@execute
            }
            val prefs = Prefs(ctx)
            val st = runCatching { Printer.status(prefs.printerHost, prefs.printerPort) }
            val ready = st.isSuccess && st.getOrNull().let { it == null || !PrinterStatus.isBlocking(it) }
            notifyChanged()
            if (ready) {
                // Báo 1 lần khi máy vừa hết lỗi (vd. đã thay giấy), kèm số đơn cần bấm In lại
                if (wasBlocked) PrinterAlerts.printerReady(ctx, failed.count { it.printCount != 0 })
                wasBlocked = false
                main.post { runDuePrints() } // in lại các đơn chưa ra tem nào
            } else {
                wasBlocked = true
            }
            main.post { if (watching) main.postDelayed(watchRunnable, WATCH_INTERVAL_MS) }
        }
    }

    private const val WATCH_INTERVAL_MS = 10_000L
    private val TOKEN = Any()
}
