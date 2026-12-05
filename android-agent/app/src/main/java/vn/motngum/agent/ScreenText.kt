package vn.motngum.agent

/**
 * Lấy chữ từ cây Trợ năng (tách khỏi AccessibilityNodeInfo để test được).
 *
 * - Nút có text: lấy text (mỗi dòng một mục), rồi đọc tiếp các nút con.
 * - Nút không có text nhưng có content-desc: lấy content-desc nếu các nút con không cho chữ nào.
 *   GrabMerchant (Flutter) đặt cả khối "2 items for …\n1x\nTên món\n…" vào content-desc của một nút
 *   có nút con là biểu tượng; chỉ đọc content-desc ở nút lá sẽ mất toàn bộ món.
 * - Nút chứa (vd. nút bấm) có content-desc mà con đã có chữ: bỏ content-desc để không lặp.
 */
object ScreenText {
    private const val MAX_DEPTH = 60

    fun <T> collect(root: T?, text: (T) -> String?, desc: (T) -> String?, children: (T) -> List<T?>): List<String> {
        fun visit(node: T?, depth: Int): List<String> {
            if (node == null || depth > MAX_DEPTH) return emptyList()
            val own = lines(text(node))
            val kids = children(node).flatMap { visit(it, depth + 1) }
            if (own.isNotEmpty()) return own + kids
            if (kids.isEmpty()) return lines(desc(node))
            return kids
        }
        return visit(root, 0)
    }

    private fun lines(s: String?): List<String> =
        s?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
}
