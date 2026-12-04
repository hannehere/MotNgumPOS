package vn.motngum.agent

import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Trạng thái máy in tem TSPL, đọc bằng lệnh thời gian thực `<ESC>!?` (máy trả về 1 byte).
 * Ý nghĩa các bit theo tài liệu TSPL của TSC — Xprinter dùng lại ngôn ngữ này nhưng
 * CHƯA xác nhận trên XP-365B: dùng nút "Kiểm tra máy in" để đối chiếu, và có thể tắt
 * "Theo dõi trạng thái máy in" trong Cài đặt nếu máy báo sai.
 */
object PrinterStatus {
    const val HEAD_OPEN = 0x01
    const val PAPER_JAM = 0x02
    const val OUT_OF_PAPER = 0x04
    const val OUT_OF_RIBBON = 0x08
    const val PAUSED = 0x10
    const val PRINTING = 0x20
    const val COVER_OPEN = 0x40
    const val OTHER_ERROR = 0x80

    val QUERY = byteArrayOf(0x1B, 0x21, 0x3F) // <ESC>!?

    /** Các lỗi khiến tem không ra được. Không tính "hết ribbon" vì XP-365B in nhiệt trực tiếp. */
    private const val BLOCKING = HEAD_OPEN or PAPER_JAM or OUT_OF_PAPER or PAUSED or COVER_OPEN or OTHER_ERROR

    fun isBlocking(status: Int) = status and BLOCKING != 0
    fun isPrinting(status: Int) = status and PRINTING != 0

    fun describe(status: Int): String {
        if (status == 0) return "Sẵn sàng"
        val parts = mutableListOf<String>()
        if (status and OUT_OF_PAPER != 0) parts += "Hết giấy"
        if (status and PAPER_JAM != 0) parts += "Kẹt giấy"
        if (status and HEAD_OPEN != 0) parts += "Mở đầu in"
        if (status and COVER_OPEN != 0) parts += "Mở nắp"
        if (status and PAUSED != 0) parts += "Đang tạm dừng"
        if (status and OUT_OF_RIBBON != 0) parts += "Hết ribbon"
        if (status and OTHER_ERROR != 0) parts += "Lỗi khác"
        if (status and PRINTING != 0) parts += "Đang in"
        return parts.joinToString(", ")
    }

    fun hex(status: Int) = "0x%02X (%s)".format(status, Integer.toBinaryString(status).padStart(8, '0'))
}

/**
 * Lỗi máy in. [partial] = có thể đã in được một phần tem (lỗi xảy ra sau khi đã gửi lệnh in),
 * nên không tự in lại cả đơn (tránh in trùng); lỗi trước khi in thì an toàn để tự in lại.
 */
class PrinterException(message: String, val partial: Boolean) : Exception(message)

/** Kết nối máy in qua LAN (cổng 9100, raw), gửi lệnh in và theo dõi trạng thái. */
object Printer {
    private const val CONNECT_TIMEOUT_MS = 4000
    private const val STATUS_TIMEOUT_MS = 1500

    // Máy không trả lời lệnh trạng thái: nhớ lại một lúc để lần in sau không phải chờ timeout.
    @Volatile private var unsupportedHost: String? = null
    @Volatile private var unsupportedUntil = 0L

    /** Trạng thái lần đọc gần nhất, để hiện trên màn hình chính. */
    @Volatile var lastStatusText: String = ""
        private set

    /** Đọc 1 byte trạng thái; null nếu máy không trả lời (không hỗ trợ lệnh). */
    fun queryStatus(input: InputStream, output: OutputStream, socket: Socket, timeoutMs: Int = STATUS_TIMEOUT_MS): Int? {
        while (input.available() > 0) input.read() // bỏ dữ liệu cũ còn sót
        output.write(PrinterStatus.QUERY)
        output.flush()
        socket.soTimeout = timeoutMs
        return try {
            input.read().takeIf { it >= 0 }
        } catch (_: SocketTimeoutException) {
            null
        }
    }

    /** Chỉ hỏi trạng thái (dùng để theo dõi máy in khi đang có đơn in lỗi). */
    fun status(host: String, port: Int): Int? = Socket().use { s ->
        s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        queryStatus(s.getInputStream(), s.getOutputStream(), s).also { remember(it) }
    }

    /**
     * Gửi [data] tới máy in. Nếu [checkStatus]: kiểm tra trước khi in (hết giấy/mở nắp thì không gửi),
     * rồi theo dõi tới khi máy in xong; lỗi giữa chừng -> [PrinterException] với partial = true.
     * Máy không hỗ trợ lệnh trạng thái thì in như bình thường (không theo dõi được).
     */
    fun print(host: String, port: Int, data: ByteArray, labelCount: Int, checkStatus: Boolean, sleep: (Long) -> Unit = Thread::sleep) {
        if (host.isBlank()) throw PrinterException("Chưa nhập IP máy in trong Cài đặt", partial = false)
        val socket = Socket()
        try {
            try {
                socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            } catch (e: Exception) {
                lastStatusText = "Mất kết nối"
                throw PrinterException("Không kết nối được máy in ($host:$port): ${e.message}", partial = false)
            }
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val now = System.currentTimeMillis()
            val key = "$host:$port"
            val canCheck = checkStatus && !(key == unsupportedHost && now < unsupportedUntil)

            var supported = false
            if (canCheck) {
                val st = queryStatus(input, output, socket)
                remember(st)
                if (st == null) {
                    unsupportedHost = key
                    unsupportedUntil = now + 10 * 60_000L
                } else {
                    supported = true
                    if (PrinterStatus.isBlocking(st)) {
                        throw PrinterException(PrinterStatus.describe(st), partial = false)
                    }
                }
            }

            try {
                output.write(data)
                output.flush()
            } catch (e: Exception) {
                throw PrinterException("Mất kết nối khi gửi lệnh in: ${e.message}", partial = true)
            }
            if (supported) waitUntilDone(socket, labelCount, sleep)
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun waitUntilDone(socket: Socket, labelCount: Int, sleep: (Long) -> Unit) {
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        val deadline = System.currentTimeMillis() + maxOf(15_000L, labelCount * 3_000L)
        val started = System.currentTimeMillis()
        var sawPrinting = false
        var idleCount = 0
        sleep(300)
        while (true) {
            val st = try {
                queryStatus(input, output, socket)
            } catch (e: Exception) {
                throw PrinterException("Mất kết nối khi đang in: ${e.message}", partial = true)
            } ?: return // máy ngừng trả lời giữa chừng: không theo dõi tiếp được, coi như xong
            remember(st)
            if (PrinterStatus.isBlocking(st)) {
                throw PrinterException("${PrinterStatus.describe(st)} khi đang in", partial = true)
            }
            if (PrinterStatus.isPrinting(st)) {
                sawPrinting = true
                idleCount = 0
            } else {
                idleCount++
            }
            // Xong khi máy đã rảnh 2 lần liên tiếp (và đã thấy in, hoặc đã chờ đủ lâu để máy kịp bắt đầu)
            if (idleCount >= 2 && (sawPrinting || System.currentTimeMillis() - started > 1500)) return
            if (System.currentTimeMillis() > deadline) {
                AgentLog.add("Máy in chưa báo in xong sau thời gian chờ – kiểm tra tem")
                return
            }
            sleep(500)
        }
    }

    private fun remember(st: Int?) {
        lastStatusText = if (st == null) "Không đọc được trạng thái" else PrinterStatus.describe(st)
    }
}
