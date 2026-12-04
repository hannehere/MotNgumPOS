package vn.motngum.agent

import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

/**
 * Máy in giả qua TCP: nhận lệnh in, trả lời lệnh trạng thái <ESC>!? theo [script]
 * (lần hỏi thứ n -> script(n); null = không trả lời, giống máy không hỗ trợ).
 */
class FakePrinter(@Volatile var script: (Int) -> Int?) : AutoCloseable {
    private val server = ServerSocket(0)
    val port: Int get() = server.localPort
    val queries = AtomicInteger(0)
    private val received = ByteArrayOutputStream()

    val receivedText: String get() = synchronized(received) { String(received.toByteArray(), Charsets.ISO_8859_1) }

    init {
        Thread {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                Thread {
                    sock.use { s ->
                        val input = s.getInputStream()
                        val out = s.getOutputStream()
                        var match = 0
                        while (true) {
                            val b = runCatching { input.read() }.getOrDefault(-1)
                            if (b < 0) break
                            synchronized(received) { received.write(b) }
                            match = when {
                                match == 0 && b == 0x1B -> 1
                                match == 1 && b == 0x21 -> 2
                                match == 2 && b == 0x3F -> 3
                                b == 0x1B -> 1
                                else -> 0
                            }
                            if (match == 3) {
                                match = 0
                                script(queries.getAndIncrement())?.let { runCatching { out.write(it); out.flush() } }
                            }
                        }
                    }
                }.start()
            }
        }.start()
    }

    override fun close() = server.close()
}
