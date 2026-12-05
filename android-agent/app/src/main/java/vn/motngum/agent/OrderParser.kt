package vn.motngum.agent

import java.text.Normalizer

/** Một món trong đơn. */
data class Item(
    var name: String,
    var qty: Int = 1,
    val options: MutableList<String> = mutableListOf(),
    var note: String = "",
    var price: String = "",
)

data class ParsedOrder(
    var code: String = "",
    var customer: String = "",
    var note: String = "",
    val items: MutableList<Item> = mutableListOf(),
    /** Số món màn hình báo ("3 món", "2 sản phẩm cho …"); 0 = không thấy. Đọc được ít ly hơn => chưa đọc hết. */
    var expectedCount: Int = 0,
    /** Màn hình đơn đã kết thúc (đã giao / hoàn thành / huỷ) – mở lại từ lịch sử, không tự in. */
    var isClosed: Boolean = false,
) {
    val cupCount: Int get() = items.sumOf { it.qty }
}

/**
 * Bóc tách đơn hàng từ các dòng chữ đọc được trên màn hình app bán hàng.
 * (Bản Kotlin của server/motngum/parser.py — giữ 2 bản giống nhau.)
 *
 * Quy tắc:
 *  - mã đơn: khớp regex (mặc định GF-xxx)
 *  - "1x" + dòng sau, hoặc "2x Tên món", hoặc "Tên món x2" => món mới
 *  - các dòng nằm dưới một món => tuỳ chọn của món đó (Size L, 50% đường, Ít đá…)
 *  - "Ghi chú: …" dưới một món => ghi chú của món; trước món đầu / sau phần tổng => ghi chú đơn
 *  - gặp "Tạm tính", "Tổng", "Phí"… => hết danh sách món
 */
object OrderParser {
    private const val CUR = "(?:₫|đ|d|vnd|vnđ|k)"
    private val I = setOf(RegexOption.IGNORE_CASE)

    private val RE_PRICE_ONLY = Regex("^[-+]?\\s*\\d{1,3}(?:[.,\\s]\\d{3})*(?:[.,]\\d+)?\\s*$CUR?$", I)
    private val RE_TRAILING_PRICE = Regex("\\s+[-+]?\\d{1,3}(?:[.,]\\d{3})+\\s*$CUR?$|\\s+\\d+\\s*$CUR$|\\s+0$", I)
    private val RE_QTY_FIRST = Regex("^(\\d{1,2})\\s*[xX×*]\\s*(\\S.*)$")
    private val RE_QTY_ONLY = Regex("^(?:[xX×]\\s*)?(\\d{1,2})\\s*[xX×]?$")
    private val RE_NAME_QTY = Regex("^(\\S.*?)\\s+[xX×]\\s*(\\d{1,2})$")
    private val RE_NOTE = Regex(
        "^(?:ghi\\s*ch[úu]|lưu\\s*ý|note|notes|special instructions?)\\s*(?:của\\s+\\S+(?:\\s+\\S+)?)?\\s*[:：]?\\s*(.*)$", I
    )
    /** "3 món" / "2 sản phẩm cho bảo hân" / "2 items for ***" (Grab tiếng Anh) -> số món màn hình báo (+ tên khách). */
    private val RE_ITEMS_FOR = Regex("^(\\d{1,3})\\s+(?:sản phẩm|món|items?)(?:\\s+(?:cho|for)\\s+(.+))?$", I)
    private val RE_CUSTOMER = Regex("^(?:khách\\s*hàng|khách|tên khách|customer|người nhận)\\s*[:：]?\\s*(.*)$", I)
    private val RE_BULLET = Regex("^[\\s•·\\-–+*▪◦>]+")
    private val RE_SPACES = Regex("[ \\t]+")

    /** Ghi chú kiểu Grab VN: `Như - 'ÍT ĐÁ'` (tên người đặt - 'nội dung'), có thể xuống nhiều dòng. */
    private val RE_DASH_NOTE = Regex("^(.{1,40}?)\\s+[-–]\\s+['‘’\"“](.*)$")
    private val CLOSE_QUOTES = setOf('\'', '’', '‘', '"', '”')

    /** Emoji / ký hiệu máy in không in được. */
    private val RE_EMOJI = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}\\x{200D}\\x{20E3}]")

    /** Gặp các dòng này nghĩa là đã hết danh sách món. */
    val STOP_WORDS = listOf(
        "tổng", "tạm tính", "thành tiền", "total", "subtotal", "thanh toán", "payment",
        "phí", "fee", "khuyến mãi", "promo", "chiết khấu", "discount", "giảm giá",
        "tiền mặt", "cash", "thu khách", "doanh thu", "net",
    )

    /** Dòng trạng thái (phía trên danh sách món) của đơn đã kết thúc, tiếng Anh + tiếng Việt. */
    private val CLOSED_STATUS = setOf(
        "delivered", "completed", "cancelled", "canceled", "order delivered", "order completed",
        "order cancelled", "order canceled", "picked up", "collected",
        "đã giao", "đã giao hàng", "giao thành công", "hoàn thành", "đã hoàn thành",
        "đã huỷ", "đã hủy", "đơn đã huỷ", "đơn đã hủy",
    )

    /** Các dòng giao diện (nút bấm, tiêu đề) cần bỏ qua. */
    val IGNORE_EXACT = setOf(
        "chấp nhận", "accept", "từ chối", "reject", "decline", "in", "print", "in hóa đơn",
        "in hoá đơn", "chi tiết đơn hàng", "order details", "chi tiết", "món", "items", "item",
        "xem thêm", "see more", "đóng", "close", "quay lại", "back", "đơn hàng mới", "new order",
        "đơn mới", "sẵn sàng", "ready", "đánh dấu sẵn sàng", "mark as ready", "giao hàng",
        "delivery", "tự đến lấy", "self pick-up", "pickup", "liên hệ", "chat", "gọi", "call",
        "món ăn", "danh sách món", "số lượng", "qty", "grabfood", "grabmart", "đã nhận", "x",
        // GrabMerchant VN (màn hình chi tiết đơn + bảng "Thời gian làm đơn dự kiến")
        "xem", "xác nhận", "đã làm xong", "phút", "chỉnh sửa đơn hàng", "khách hàng mới",
        "tải lên bằng chứng chuẩn bị", "không cần dụng cụ ăn uống", "cần dụng cụ ăn uống",
        "thời gian làm đơn dự kiến",
    )

    fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFC)
            .replace(' ', ' ').replace("​", "")
            .replace(RE_EMOJI, "").replace(RE_SPACES, " ").trim()

    private fun low(s: String) = norm(s).lowercase()

    private fun isStop(line: String): Boolean {
        val l = low(line)
        return STOP_WORDS.any { w -> l == w || l.startsWith("$w ") || l.startsWith("$w:") || l.startsWith("$w (") }
    }

    private fun isIgnored(line: String): Boolean {
        val l = low(line).trimEnd(':')
        return l in IGNORE_EXACT || RE_PRICE_ONLY.matches(l) || isUiNoise(line)
    }

    /** Chữ giao diện thay đổi liên tục (đồng hồ đếm ngược, banner…) – bỏ trước khi ghép các lần đọc. */
    private val RE_UI_NOISE = listOf(
        Regex("^\\d+\\s+đơn hàng mới$"),                          // banner "1 đơn hàng mới"
        Regex("^\\d{1,2}:\\d{2}(\\s*phút)?$"),                    // đồng hồ "9:01 phút"
        Regex("^(thời gian làm đơn dự kiến|làm xong đơn trong|vui lòng chuẩn bị xong|có vẻ đơn hàng cần nhiều thời gian|nhấn nút quay lại hai lần)"),
    )

    fun isUiNoise(line: String): Boolean {
        val l = low(line)
        return RE_UI_NOISE.any { it.containsMatchIn(l) }
    }

    private fun stripPrice(text: String): Pair<String, String> {
        val m = RE_TRAILING_PRICE.find(text) ?: return text.trim() to ""
        return text.substring(0, m.range.first).trim() to m.value.trim()
    }

    private fun joinNote(a: String, b: String) = "$a; $b".trim { it == ';' || it == ' ' }

    fun splitLines(raw: List<String>): List<String> =
        raw.flatMap { it.lines() }.map(::norm).filter { it.isNotEmpty() }

    fun findCode(lines: List<String>, patterns: List<Regex>): String {
        val text = lines.joinToString("\n")
        for (p in patterns) {
            val m = p.find(text) ?: continue
            val v = if (m.groupValues.size > 1) m.groupValues[1] else m.value
            return v.trim().uppercase()
        }
        return ""
    }

    fun parse(raw: List<String>, codePatterns: List<Regex>): ParsedOrder {
        val lines = splitLines(raw)
        val order = ParsedOrder(code = findCode(lines, codePatterns))
        var cur: Item? = null
        var pendingQty: Int? = null
        var expect: String? = null
        var inItems = false
        var done = false
        // Mỗi tuỳ chọn có kèm giá (Grab VN: "Size M 500ml" + "6.000"/"0") hay không.
        val priced = java.util.IdentityHashMap<Item, MutableList<Boolean>>()
        // Ghi chú kiểu `Tên - 'nội dung…` chưa gặp dấu nháy đóng
        var noteBuf: StringBuilder? = null
        var noteWho = ""

        fun addNote(text: String) {
            val c = cur
            if (c != null && !done) c.note = joinNote(c.note, text) else order.note = joinNote(order.note, text)
        }

        fun finishDashNote(body: String) {
            val t = body.trim()
            if (t.isNotEmpty()) addNote(if (noteWho.isNotEmpty()) "$noteWho: $t" else t)
            noteBuf = null
        }

        fun newItem(item: Item) {
            order.items.add(item)
            priced[item] = mutableListOf()
            cur = item
            inItems = true
        }

        for (line in lines) {
            // --- đang đọc dở ghi chú nhiều dòng
            val nb = noteBuf
            if (nb != null) {
                if (nb.length < 400) nb.append(' ').append(line)
                if (line.last() in CLOSE_QUOTES) finishDashNote(nb.toString().dropLast(1))
                continue
            }

            if (order.code.isNotEmpty() && low(line) == order.code.lowercase()) continue

            if (expect != null) {
                val target = expect
                expect = null
                if (!isIgnored(line) && !isStop(line)) {
                    if (target == "note") addNote(line)
                    else if (order.customer.isEmpty()) order.customer = line
                    continue
                }
            }

            val mNote = RE_NOTE.matchEntire(line)
            if (mNote != null) {
                val v = mNote.groupValues[1].trim()
                if (v.isEmpty()) expect = "note" else addNote(v)
                continue
            }

            val mDash = RE_DASH_NOTE.matchEntire(line)
            if (mDash != null && !done) {
                noteWho = mDash.groupValues[1].trim()
                val body = mDash.groupValues[2]
                if (body.isNotEmpty() && body.last() in CLOSE_QUOTES) finishDashNote(body.dropLast(1))
                else noteBuf = StringBuilder(body)
                continue
            }

            val mFor = RE_ITEMS_FOR.matchEntire(line)
            if (mFor != null && !inItems) {
                if (order.expectedCount == 0) order.expectedCount = mFor.groupValues[1].toInt()
                val who = mFor.groupValues[2].trim().takeUnless { it.all { c -> c == '*' } }.orEmpty()
                if (who.isNotEmpty() && order.customer.isEmpty()) order.customer = who
                continue
            }

            val mc = RE_CUSTOMER.matchEntire(line)
            if (mc != null && !inItems) {
                val v = mc.groupValues[1].trim()
                if (v.isNotEmpty()) { if (order.customer.isEmpty()) order.customer = v } else expect = "customer"
                continue
            }

            if (!inItems && low(line) in CLOSED_STATUS) { order.isClosed = true; continue }

            if (done) continue
            if (inItems && isStop(line)) { done = true; cur = null; continue }

            val mq = RE_QTY_ONLY.matchEntire(line)
            if (mq != null && (line.lowercase().contains('x') || line.contains('×'))) {
                val q = mq.groupValues[1].toInt()
                if (q in 1..99) { pendingQty = q; continue }
            }

            // Dòng chỉ có giá: đánh dấu tuỳ chọn ngay trước nó là "có giá"
            if (RE_PRICE_ONLY.matches(low(line))) {
                val flags = cur?.let { priced[it] }
                if (flags != null && flags.isNotEmpty()) flags[flags.size - 1] = true
                continue
            }

            if (isIgnored(line)) continue

            if (pendingQty != null) {
                val (name, price) = stripPrice(line.replace(RE_BULLET, ""))
                newItem(Item(name = name, qty = pendingQty, price = price))
                pendingQty = null
                continue
            }

            val mf = RE_QTY_FIRST.matchEntire(line)
            if (mf != null) {
                val (name, price) = stripPrice(mf.groupValues[2])
                if (name.isNotEmpty() && !RE_PRICE_ONLY.matches(name)) {
                    newItem(Item(name = name, qty = mf.groupValues[1].toInt(), price = price))
                    continue
                }
            }

            val mn = RE_NAME_QTY.matchEntire(line)
            if (mn != null && RE_BULLET.find(line)?.range?.first != 0) {
                newItem(Item(name = mn.groupValues[1].trim(), qty = mn.groupValues[2].toInt()))
                continue
            }

            val c = cur
            if (c != null) {
                val (opt, price) = stripPrice(line.replace(RE_BULLET, ""))
                if (opt.isNotEmpty() && !isIgnored(opt)) {
                    c.options.add(opt)
                    priced[c]?.add(price.isNotEmpty())
                }
            }
        }
        noteBuf?.let { finishDashNote(it.toString()) }

        // Grab VN: mỗi tuỳ chọn gồm "tên nhóm" (Size Cf, Độ Ngọt…) + "giá trị" + giá.
        // Nếu món có tuỳ chọn kèm giá:
        //  - giữ dòng giá trị (dòng ngay trước giá);
        //  - dòng không giá mà dòng sau có giá = tên nhóm -> bỏ;
        //  - dòng không giá nằm TRƯỚC tuỳ chọn đầu tiên và không phải tên nhóm = ô ghi chú của món
        //    (vd. "ít đá" ngay dưới tên món) -> ghi chú;
        //  - dòng không giá còn lại (sau tuỳ chọn cuối) = chữ giao diện -> bỏ.
        for (item in order.items) {
            val flags = priced[item] ?: continue
            if (flags.any { it } && flags.size == item.options.size) {
                val firstPriced = flags.indexOf(true)
                val kept = mutableListOf<String>()
                val notes = mutableListOf<String>()
                item.options.forEachIndexed { i, opt ->
                    when {
                        flags[i] -> kept += opt
                        flags.getOrNull(i + 1) == true -> Unit // tên nhóm
                        i < firstPriced -> notes += opt
                    }
                }
                item.options.clear()
                item.options.addAll(kept)
                if (notes.isNotEmpty()) item.note = joinNote(notes.joinToString("; "), item.note)
            }
        }
        order.items.removeAll { it.name.isEmpty() }
        return order
    }

    /**
     * Nhập tay: mỗi dòng 1 món, ví dụ `2x Trà sữa | Size L, 50% đường | ghi chú: ít ngọt`.
     * Dòng bắt đầu bằng '#' là mã đơn, dòng 'ghi chú: …' là ghi chú cả đơn.
     */
    fun parseManual(text: String): ParsedOrder {
        val order = ParsedOrder()
        for (raw in splitLines(listOf(text))) {
            if (raw.startsWith("#")) { order.code = raw.trimStart('#').trim().uppercase(); continue }
            val mNote = RE_NOTE.matchEntire(raw)
            if (mNote != null && '|' !in raw) { order.note = mNote.groupValues[1].trim(); continue }
            val parts = raw.split('|').map { it.trim() }
            var head = parts[0]
            var qty = 1
            val mq = RE_QTY_FIRST.matchEntire(head)
            if (mq != null) {
                qty = mq.groupValues[1].toInt(); head = mq.groupValues[2].trim()
            } else {
                RE_NAME_QTY.matchEntire(head)?.let { head = it.groupValues[1].trim(); qty = it.groupValues[2].toInt() }
            }
            val item = Item(name = head, qty = qty)
            for (p in parts.drop(1)) {
                val mn = RE_NOTE.matchEntire(p)
                if (mn != null) item.note = mn.groupValues[1].trim()
                else item.options.addAll(p.split(',').map { it.trim() }.filter { it.isNotEmpty() })
            }
            order.items.add(item)
        }
        return order
    }
}

/** So sánh mã đơn: `GF-567` và `GF-567T` (hậu tố loại đơn của Grab) là cùng một đơn. */
object OrderCodes {
    private val SUFFIX = Regex("^(.*?\\d+)[A-Z]*$")

    fun base(code: String): String {
        val c = code.trim().uppercase().replace(" ", "")
        return SUFFIX.matchEntire(c)?.groupValues?.get(1) ?: c
    }

    fun sameOrder(a: String, b: String): Boolean = base(a) == base(b)
}
