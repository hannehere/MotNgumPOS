package vn.motngum.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PrinterTest {
    private val job = Tspl.job(listOf(MonoImage.from(16, 2) { _, _ -> false }), LabelSize(50, 30, 2))
    private val noSleep: (Long) -> Unit = { Thread.sleep(20) }

    /** Máy in giả nhận dữ liệu trên luồng riêng: chờ tới khi điều kiện đúng (tối đa 5 giây), không chờ cố định. */
    private fun waitUntil(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 5000
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(20)
    }

    private fun expectError(block: () -> Unit): PrinterException {
        try { block() } catch (e: PrinterException) { return e }
        fail("Phải báo lỗi máy in"); throw AssertionError()
    }

    @Test
    fun describesStatusBits() {
        assertEquals("Sẵn sàng", PrinterStatus.describe(0))
        assertEquals("Hết giấy", PrinterStatus.describe(0x04))
        assertEquals("Hết giấy, Mở đầu in", PrinterStatus.describe(0x05))
        assertTrue(PrinterStatus.isBlocking(0x04))
        assertTrue(PrinterStatus.isBlocking(0x01))
        assertFalse(PrinterStatus.isBlocking(0x20)) // đang in
        assertFalse(PrinterStatus.isBlocking(0x08)) // hết ribbon: bỏ qua với máy in nhiệt trực tiếp
        assertEquals("0x04 (00000100)", PrinterStatus.hex(4))
    }

    @Test
    fun printsAndWaitsUntilPrinterIsIdle() = FakePrinter { n -> listOf(0x00, 0x20, 0x20, 0x00, 0x00).getOrElse(n) { 0 } }.use { p ->
        Printer.print("127.0.0.1", p.port, job, 1, checkStatus = true, sleep = noSleep)
        assertTrue(p.receivedText.contains("PRINT 1,1"))
        assertTrue("phải theo dõi tới khi in xong", p.queries.get() >= 5)
    }

    @Test
    fun outOfPaperBeforePrintingDoesNotSendJob() = FakePrinter { 0x04 }.use { p ->
        val e = expectError { Printer.print("127.0.0.1", p.port, job, 1, checkStatus = true, sleep = noSleep) }
        assertEquals("Hết giấy", e.message)
        assertFalse(e.partial)
        Thread.sleep(100)
        assertFalse(p.receivedText.contains("BITMAP"))
    }

    @Test
    fun outOfPaperWhilePrintingIsPartialFailure() = FakePrinter { n -> listOf(0x00, 0x20, 0x04).getOrElse(n) { 0x04 } }.use { p ->
        val e = expectError { Printer.print("127.0.0.1", p.port, job, 3, checkStatus = true, sleep = noSleep) }
        assertEquals("Hết giấy khi đang in", e.message)
        assertTrue(e.partial)
        waitUntil { p.receivedText.contains("PRINT 1,1") }
        assertTrue(p.receivedText.contains("PRINT 1,1"))
    }

    @Test
    fun coverOpenBlocksPrinting() = FakePrinter { 0x01 }.use { p ->
        val e = expectError { Printer.print("127.0.0.1", p.port, job, 1, checkStatus = true, sleep = noSleep) }
        assertEquals("Mở đầu in", e.message)
    }

    @Test
    fun printerWithoutStatusSupportStillPrints() = FakePrinter { null }.use { p ->
        Printer.print("127.0.0.1", p.port, job, 1, checkStatus = true, sleep = noSleep)
        Printer.print("127.0.0.1", p.port, job, 1, checkStatus = true, sleep = noSleep)
        waitUntil { Regex("PRINT 1,1").findAll(p.receivedText).count() >= 2 }
        assertEquals(2, Regex("PRINT 1,1").findAll(p.receivedText).count())
        assertEquals("chỉ hỏi 1 lần rồi nhớ là máy không hỗ trợ", 1, p.queries.get())
    }

    @Test
    fun statusCheckOffSendsOnlyJob() = FakePrinter { 0x04 }.use { p ->
        Printer.print("127.0.0.1", p.port, job, 1, checkStatus = false, sleep = noSleep)
        waitUntil { p.receivedText.contains("PRINT 1,1") }
        assertTrue(p.receivedText.contains("PRINT 1,1"))
        assertEquals(0, p.queries.get())
    }

    @Test
    fun unreachablePrinterIsNotPartial() {
        val port = java.net.ServerSocket(0).use { it.localPort } // cổng vừa đóng
        val e = expectError { Printer.print("127.0.0.1", port, job, 1, checkStatus = true, sleep = noSleep) }
        assertFalse(e.partial)
        assertTrue(e.message!!.startsWith("Không kết nối được máy in"))
    }
}
