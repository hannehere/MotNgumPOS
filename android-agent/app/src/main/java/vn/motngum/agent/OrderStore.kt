package vn.motngum.agent

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class StoredOrder(
    val id: Long,
    val source: String,
    val code: String,
    val customer: String,
    val note: String,
    val items: List<Item>,
    val status: String,          // new | printed | done | cancelled
    val changedAfterPrint: Boolean,
    val printCount: Int,         // -1 = in lỗi / chưa in, không tự in lại
    val rawText: String,
    val screenshot: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** Lý do lần in gần nhất bị lỗi (hết giấy, mở nắp, mất kết nối…); rỗng = không lỗi. */
    val printError: String = "",
    /** Số món màn hình báo; 0 = không biết. */
    val expectedCount: Int = 0,
) {
    val cupCount: Int get() = items.sumOf { it.qty }

    /** Mới đọc được ít ly hơn số món màn hình báo (vd. đơn dài chưa cuộn hết) – chưa tự in. */
    val isIncomplete: Boolean get() = expectedCount > cupCount
}

data class DailyArchive(
    val day: String,
    val total: Int,
    val bySource: Map<String, Int>,
)

data class QueuedNotification(
    val id: Long,
    val identity: String,
    val notificationKey: String,
    val packageName: String,
    val title: String,
    val text: String,
    val bigText: String,
    val screenText: String,
    val postedAt: Long,
    val status: String,
    val error: String,
)

/** Lưu đơn trong SQLite trên máy (không cần máy tính / internet). */
class OrderStore private constructor(private val appContext: Context) :
    SQLiteOpenHelper(appContext, "motngum.db", null, 5) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE orders (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                source TEXT NOT NULL, code TEXT NOT NULL DEFAULT '', customer TEXT NOT NULL DEFAULT '',
                note TEXT NOT NULL DEFAULT '', items_json TEXT NOT NULL DEFAULT '[]',
                status TEXT NOT NULL DEFAULT 'new', changed_after_print INTEGER NOT NULL DEFAULT 0,
                print_count INTEGER NOT NULL DEFAULT 0, raw_text TEXT NOT NULL DEFAULT '',
                screenshot TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL,
                print_error TEXT NOT NULL DEFAULT '', expected_count INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL("CREATE INDEX idx_code ON orders(source, code, created_at)")
        db.execSQL("CREATE INDEX idx_status ON orders(status)")
        createArchiveAndQueue(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createArchiveAndQueue(db)
            // Giữ lại thống kê cho các đơn còn nằm trong DB khi nâng cấp.
            db.execSQL(
                """INSERT OR IGNORE INTO received_orders(day, source, reference)
                   SELECT strftime('%Y-%m-%d', created_at / 1000, 'unixepoch', 'localtime'),
                          source, 'local:' || id
                   FROM orders WHERE source!='manual'"""
            )
        }
        if (oldVersion >= 2 && oldVersion < 3) {
            db.execSQL("ALTER TABLE notification_queue ADD COLUMN screen_text TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE orders ADD COLUMN print_error TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE orders ADD COLUMN expected_count INTEGER NOT NULL DEFAULT 0")
        }
    }

    private fun createArchiveAndQueue(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS received_orders (
                day TEXT NOT NULL, source TEXT NOT NULL, reference TEXT NOT NULL,
                PRIMARY KEY(source, reference))"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_received_day ON received_orders(day)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS notification_queue (
                id INTEGER PRIMARY KEY AUTOINCREMENT, identity TEXT NOT NULL UNIQUE,
                notification_key TEXT NOT NULL, package_name TEXT NOT NULL,
                title TEXT NOT NULL DEFAULT '', text TEXT NOT NULL DEFAULT '',
                big_text TEXT NOT NULL DEFAULT '', screen_text TEXT NOT NULL DEFAULT '', posted_at INTEGER NOT NULL,
                status TEXT NOT NULL DEFAULT 'queued', error TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_notification_queue_status ON notification_queue(status, id)")
    }

    @Synchronized
    fun get(id: Long): StoredOrder? = readableDatabase
        .rawQuery("SELECT * FROM orders WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) row(it) else null }

    @Synchronized
    fun list(limit: Int = 150): List<StoredOrder> = readableDatabase
        .rawQuery("SELECT * FROM orders ORDER BY id DESC LIMIT $limit", null).use { c ->
            buildList { while (c.moveToNext()) add(row(c)) }
        }

    @Synchronized
    fun findRecent(source: String, code: String, withinHours: Int = 12): StoredOrder? {
        if (code.isEmpty()) return null
        val since = System.currentTimeMillis() - withinHours * 3_600_000L
        return readableDatabase.rawQuery(
            "SELECT * FROM orders WHERE source=? AND code=? AND created_at>=? ORDER BY id DESC LIMIT 1",
            arrayOf(source, code, since.toString()),
        ).use { if (it.moveToFirst()) row(it) else null }
    }

    @Synchronized
    fun insert(source: String, order: ParsedOrder, raw: String, printCount: Int = 0): StoredOrder {
        val now = System.currentTimeMillis()
        val id = writableDatabase.insertOrThrow("orders", null, ContentValues().apply {
            put("source", source); put("code", order.code); put("customer", order.customer)
            put("note", order.note); put("items_json", itemsToJson(order.items)); put("raw_text", raw)
            put("print_count", printCount); put("created_at", now); put("updated_at", now)
            put("expected_count", order.expectedCount)
            if (order.isClosed) put("status", "done") // mở lại đơn cũ đã giao/huỷ: chỉ lưu, không tự in
        })
        if (order.code.isEmpty()) update(id, ContentValues().apply { put("code", "T$id") })
        return get(id)!!
    }

    /**
     * Thêm đơn mới hoặc cập nhật đơn cùng mã trong 12 giờ (Grab dùng lại mã GF-xxx mỗi ngày).
     * Trả về (đơn, hành động): created | updated | unchanged | changed_after_print.
     */
    @Synchronized
    fun upsertParsed(source: String, order: ParsedOrder, raw: String): Pair<StoredOrder, String> {
        val existing = findRecent(source, order.code) ?: return insert(source, order, raw) to "created"
        if (order.isClosed && existing.status == "new" && existing.printCount <= 0) {
            // Đơn chưa in mà giờ đã giao/huỷ: không in tem cho đơn đã xong nữa
            update(existing.id, ContentValues().apply { put("status", "done") })
        }
        val newJson = itemsToJson(order.items)
        if (newJson == itemsToJson(existing.items) || order.cupCount < existing.cupCount) return existing to "unchanged"
        if (existing.status == "new") {
            update(existing.id, ContentValues().apply {
                put("items_json", newJson); put("raw_text", raw)
                if (order.expectedCount > existing.expectedCount) put("expected_count", order.expectedCount)
                if (order.customer.isNotEmpty()) put("customer", order.customer)
                if (order.note.isNotEmpty()) put("note", order.note)
            })
            return get(existing.id)!! to "updated"
        }
        if (order.cupCount > existing.cupCount) {
            update(existing.id, ContentValues().apply {
                put("items_json", newJson); put("raw_text", raw); put("changed_after_print", 1)
            })
            return get(existing.id)!! to "changed_after_print"
        }
        return existing to "unchanged"
    }

    @Synchronized
    fun setStatus(id: Long, status: String) = update(id, ContentValues().apply { put("status", status) })

    @Synchronized
    fun markPrinted(id: Long) {
        writableDatabase.execSQL(
            "UPDATE orders SET status=CASE WHEN status='new' THEN 'printed' ELSE status END," +
                " print_count=MAX(print_count,0)+1, changed_after_print=0, print_error='' WHERE id=?",
            arrayOf(id),
        )
    }

    @Synchronized
    fun markPrintFailed(id: Long) =
        writableDatabase.execSQL("UPDATE orders SET print_count=-1 WHERE id=? AND print_count=0", arrayOf(id))

    /**
     * Ghi lỗi in. [blockAutoRetry] = true khi có thể đã in một phần (lỗi giữa chừng): không để vòng tự in
     * in lại cả đơn (tránh trùng tem) – nhân viên tự bấm In lại. Lỗi trước khi in thì để print_count như cũ
     * để tự in khi máy in sẵn sàng trở lại.
     */
    @Synchronized
    fun setPrintError(id: Long, error: String, blockAutoRetry: Boolean) {
        writableDatabase.execSQL(
            "UPDATE orders SET print_error=?, print_count=CASE WHEN ? AND print_count=0 THEN -1 ELSE print_count END WHERE id=?",
            arrayOf(error.take(300), if (blockAutoRetry) 1 else 0, id),
        )
    }

    /** Đơn đang có lỗi in chưa xử lý (chưa xong/huỷ). */
    @Synchronized
    fun ordersWithPrintError(): List<StoredOrder> = readableDatabase.rawQuery(
        "SELECT * FROM orders WHERE print_error!='' AND status IN ('new','printed') ORDER BY id",
        null,
    ).use { c -> buildList { while (c.moveToNext()) add(row(c)) } }

    @Synchronized
    fun setScreenshot(id: Long, path: String) = update(id, ContentValues().apply { put("screenshot", path) }, touch = false)

    /** Đơn mới, chưa in, đã đọc đủ số món màn hình báo, không thay đổi trong delayMs => tới lúc in. */
    @Synchronized
    fun dueForPrint(delayMs: Long): List<StoredOrder> = readableDatabase.rawQuery(
        "SELECT * FROM orders WHERE status='new' AND print_count=0 AND items_json!='[]' AND updated_at<=? ORDER BY id",
        arrayOf((System.currentTimeMillis() - delayMs).toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(row(c)) } }.filterNot { it.isIncomplete }

    @Synchronized
    fun deleteOlderThan(days: Int) {
        writableDatabase.delete("orders", "created_at<?", arrayOf((System.currentTimeMillis() - days * 86_400_000L).toString()))
    }

    /** A stable source/order reference makes repeated screen reads idempotent. */
    @Synchronized
    fun archiveReceivedOrder(source: String, reference: String, receivedAt: Long = System.currentTimeMillis()): Boolean {
        if (source == "manual" || reference.isBlank()) return false
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(receivedAt))
        val id = writableDatabase.insertWithOnConflict(
            "received_orders",
            null,
            ContentValues().apply { put("day", day); put("source", source); put("reference", reference) },
            SQLiteDatabase.CONFLICT_IGNORE,
        )
        return id != -1L
    }

    @Synchronized
    fun dailyArchive(limit: Int = 90): List<DailyArchive> {
        val grouped = linkedMapOf<String, MutableMap<String, Int>>()
        readableDatabase.rawQuery(
            """SELECT day, source, COUNT(*) AS order_count FROM received_orders
               WHERE day IN (
                   SELECT day FROM received_orders GROUP BY day ORDER BY day DESC LIMIT ?
               )
               GROUP BY day, source ORDER BY day DESC, source""",
            arrayOf(limit.coerceIn(1, 3650).toString()),
        ).use { c ->
            while (c.moveToNext()) {
                val day = c.getString(0)
                grouped.getOrPut(day) { linkedMapOf() }[c.getString(1)] = c.getInt(2)
            }
        }
        return grouped.map { (day, sources) -> DailyArchive(day, sources.values.sum(), sources) }
    }

    @Synchronized
    fun enqueueNotification(
        identity: String,
        notificationKey: String,
        packageName: String,
        title: String,
        text: String,
        bigText: String,
        postedAt: Long,
        screenText: String = "",
    ): Long {
        val now = System.currentTimeMillis()
        writableDatabase.insertWithOnConflict(
            "notification_queue",
            null,
            ContentValues().apply {
                put("identity", identity); put("notification_key", notificationKey)
                put("package_name", packageName); put("title", title.take(1000))
                put("text", text.take(4000)); put("big_text", bigText.take(4000))
                put("screen_text", screenText.take(100_000))
                put("posted_at", postedAt); put("status", "queued")
                put("created_at", now); put("updated_at", now)
            },
            SQLiteDatabase.CONFLICT_IGNORE,
        )
        return readableDatabase.rawQuery(
            "SELECT id FROM notification_queue WHERE identity=?",
            arrayOf(identity),
        ).use { if (it.moveToFirst()) it.getLong(0) else error("Không lưu được thông báo vào hàng đợi") }
    }

    @Synchronized
    fun pendingNotifications(): List<QueuedNotification> = readableDatabase.rawQuery(
        "SELECT * FROM notification_queue WHERE status IN ('queued','processing') ORDER BY id",
        null,
    ).use { c -> buildList { while (c.moveToNext()) add(notificationRow(c)) } }

    @Synchronized
    fun reviewNotifications(): List<QueuedNotification> = readableDatabase.rawQuery(
        "SELECT * FROM notification_queue WHERE status='needs_review' ORDER BY id DESC LIMIT 50",
        null,
    ).use { c -> buildList { while (c.moveToNext()) add(notificationRow(c)) } }

    @Synchronized
    fun notification(id: Long): QueuedNotification? = readableDatabase.rawQuery(
        "SELECT * FROM notification_queue WHERE id=?",
        arrayOf(id.toString()),
    ).use { if (it.moveToFirst()) notificationRow(it) else null }

    @Synchronized
    fun markNotificationStatus(id: Long, status: String, error: String = "") {
        require(status in setOf("queued", "processing", "done", "needs_review"))
        writableDatabase.update(
            "notification_queue",
            ContentValues().apply {
                put("status", status); put("error", error.take(1000)); put("updated_at", System.currentTimeMillis())
                if (status == "done") {
                    put("title", ""); put("text", ""); put("big_text", ""); put("screen_text", ""); put("error", "")
                }
            },
            "id=?",
            arrayOf(id.toString()),
        )
    }

    @Synchronized
    fun saveQueuedScreen(id: Long, lines: List<String>) {
        writableDatabase.update(
            "notification_queue",
            ContentValues().apply {
                put("screen_text", lines.joinToString("\n").take(100_000))
                put("updated_at", System.currentTimeMillis())
            },
            "id=?",
            arrayOf(id.toString()),
        )
    }

    @Synchronized
    fun recoverInterruptedNotifications() {
        writableDatabase.execSQL(
            "UPDATE notification_queue SET status='queued', updated_at=? WHERE status='processing'",
            arrayOf(System.currentTimeMillis()),
        )
    }

    @Synchronized
    fun markUnavailableNotificationsForReview(activeNotifications: Set<String>, protectedIds: Set<Long> = emptySet()) {
        val pending = readableDatabase.rawQuery(
            "SELECT * FROM notification_queue WHERE status='queued' AND screen_text='' ORDER BY id",
            null,
        ).use { c -> buildList { while (c.moveToNext()) add(notificationRow(c)) } }
        for (item in pending) {
            val activeRef = "${item.notificationKey}|${item.postedAt}"
            if (item.id !in protectedIds && activeRef !in activeNotifications) {
                markNotificationStatus(item.id, "needs_review", "Thông báo không còn hoạt động; cần kiểm tra thủ công")
            }
        }
    }

    @Synchronized
    fun notificationCounts(): Map<String, Int> = readableDatabase.rawQuery(
        "SELECT status, COUNT(*) FROM notification_queue WHERE status IN ('queued','processing','needs_review') GROUP BY status",
        null,
    ).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1)) }
    }

    @Synchronized
    fun retryNotification(id: Long) {
        writableDatabase.update(
            "notification_queue",
            ContentValues().apply {
                put("status", "queued"); put("error", ""); put("updated_at", System.currentTimeMillis())
            },
            "id=? AND status='needs_review'",
            arrayOf(id.toString()),
        )
    }

    /**
     * Grab đổ chuông lặp bằng cách đăng lại cùng một thông báo (cùng key, khác thời điểm).
     * Coi là trùng nếu cùng key đang chờ/đang đọc, hoặc cùng key + cùng nội dung vừa đọc xong
     * trong [recentMs]. Thông báo cùng key nhưng nội dung khác (đơn khác) vẫn được xếp hàng.
     */
    @Synchronized
    fun isRepeatNotification(packageName: String, notificationKey: String, contentDigest: String, recentMs: Long = 120_000): Boolean {
        val since = System.currentTimeMillis() - recentMs
        return readableDatabase.rawQuery(
            "SELECT identity, status, updated_at FROM notification_queue WHERE package_name=? AND notification_key=?" +
                " AND (status IN ('queued','processing') OR (status='done' AND updated_at>=?))",
            arrayOf(packageName, notificationKey, since.toString()),
        ).use { c ->
            var repeat = false
            while (c.moveToNext()) {
                val sameContent = c.getString(0).endsWith("|$contentDigest")
                if (c.getString(1) != "done" || sameContent) { repeat = true; break }
            }
            repeat
        }
    }

    /** Dọn mục đã xong và mục "cần kiểm tra" cũ (chứa tên khách, nội dung đơn) sau [days] ngày. */
    @Synchronized
    fun pruneCompletedNotifications(days: Int = 7) {
        writableDatabase.delete(
            "notification_queue",
            "status IN ('done','needs_review') AND updated_at<?",
            arrayOf((System.currentTimeMillis() - days.coerceAtLeast(1) * 86_400_000L).toString()),
        )
    }

    private fun update(id: Long, cv: ContentValues, touch: Boolean = true) {
        if (touch) cv.put("updated_at", System.currentTimeMillis())
        writableDatabase.update("orders", cv, "id=?", arrayOf(id.toString()))
    }

    private fun notificationRow(c: Cursor) = QueuedNotification(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        identity = c.getString(c.getColumnIndexOrThrow("identity")),
        notificationKey = c.getString(c.getColumnIndexOrThrow("notification_key")),
        packageName = c.getString(c.getColumnIndexOrThrow("package_name")),
        title = c.getString(c.getColumnIndexOrThrow("title")),
        text = c.getString(c.getColumnIndexOrThrow("text")),
        bigText = c.getString(c.getColumnIndexOrThrow("big_text")),
        screenText = c.getString(c.getColumnIndexOrThrow("screen_text")),
        postedAt = c.getLong(c.getColumnIndexOrThrow("posted_at")),
        status = c.getString(c.getColumnIndexOrThrow("status")),
        error = c.getString(c.getColumnIndexOrThrow("error")),
    )

    private fun row(c: Cursor): StoredOrder {
        fun s(n: String) = c.getString(c.getColumnIndexOrThrow(n)) ?: ""
        fun i(n: String) = c.getLong(c.getColumnIndexOrThrow(n))
        return StoredOrder(
            id = i("id"), source = s("source"), code = s("code"), customer = s("customer"), note = s("note"),
            items = itemsFromJson(s("items_json")), status = s("status"),
            changedAfterPrint = i("changed_after_print") != 0L, printCount = i("print_count").toInt(),
            rawText = s("raw_text"), screenshot = s("screenshot"), createdAt = i("created_at"), updatedAt = i("updated_at"),
            printError = s("print_error"), expectedCount = i("expected_count").toInt(),
        )
    }

    companion object {
        @Volatile
        private var inst: OrderStore? = null
        @Volatile
        private var owner: Context? = null

        fun get(context: Context): OrderStore {
            val app = context.applicationContext
            inst?.let { if (owner === app) return it }
            return synchronized(this) {
                val current = inst
                if (current != null && owner === app) {
                    current
                } else {
                    runCatching { current?.close() }
                    OrderStore(app).also {
                        inst = it
                        owner = app
                    }
                }
            }
        }

        fun itemsToJson(items: List<Item>): String = JSONArray().apply {
            items.forEach {
                put(JSONObject().put("name", it.name).put("qty", it.qty).put("options", JSONArray(it.options))
                    .put("note", it.note).put("price", it.price))
            }
        }.toString()

        fun itemsFromJson(s: String): List<Item> {
            val arr = runCatching { JSONArray(s) }.getOrElse { return emptyList() }
            return List(arr.length()) { idx ->
                val o = arr.getJSONObject(idx)
                val opts = o.optJSONArray("options")
                Item(
                    name = o.optString("name"), qty = o.optInt("qty", 1),
                    options = MutableList(opts?.length() ?: 0) { opts!!.getString(it) },
                    note = o.optString("note"), price = o.optString("price"),
                )
            }
        }
    }
}
