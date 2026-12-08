package com.shan.labelscan

import kotlin.math.abs

/**
 * Gom kết quả của nhiều khung hình và chọn giá trị xuất hiện nhiều nhất cho từng trường.
 * Một khung bị mờ/lóa sẽ bị các khung tốt "bỏ phiếu" lấn át.
 */
class ScanSession(private val known: List<String>) {
    private val votes = HashMap<String, HashMap<String, Int>>()
    private val qrLots = HashSet<String>()

    var frames = 0
        private set
    var raw = ""
        private set

    private fun vote(field: String, value: Any?, weight: Int = 1) {
        val s = value?.toString()?.takeIf { it.isNotBlank() } ?: return
        val m = votes.getOrPut(field) { HashMap() }
        m[s] = (m[s] ?: 0) + weight
    }

    private fun top(field: String): Pair<String, Int>? =
        votes[field]?.maxByOrNull { it.value }?.let { it.key to it.value }

    private fun count(field: String) = top(field)?.second ?: 0

    fun add(p: ParsedLabel) {
        frames++
        raw = p.raw
        vote("item", snapItem(p.item))
        vote("lot", p.lot, if (p.lotFromQr) 2 else 1)
        if (p.lotFromQr) qrLots.add(p.lot)
        vote("thick", p.thickness)
        val w = if (p.areaOk || p.specOk) 3 else 1 // khớp diện tích / lấy từ dòng Spec thì đáng tin hơn
        if (p.specOk) vote("spec", "${p.thickness}-${p.width}-${p.length}")
        vote("width", p.width, w)
        vote("length", p.length, w)
        vote("area", p.area)
    }

    /** Đủ chắc chắn để tự chốt. */
    fun stable(): Boolean =
        count("item") >= 2 && count("lot") >= 2 && count("thick") >= 2 &&
            count("width") >= 3 && count("length") >= 3

    fun best(): ParsedLabel {
        val w = top("width")?.first?.toIntOrNull()
        val l = top("length")?.first?.toIntOrNull()
        val a = top("area")?.first?.toIntOrNull()
        val ok = w != null && l != null && a != null && abs(w * l / 1000.0 - a) <= 0.6
        val specOk = top("spec")?.first == "${top("thick")?.first}-$w-$l"
        val lot = top("lot")?.first ?: ""
        return ParsedLabel(
            item = top("item")?.first ?: "",
            lot = lot,
            thickness = top("thick")?.first?.toIntOrNull(),
            width = w, length = l, area = a,
            lotFromQr = lot in qrLots,
            areaOk = ok,
            specOk = specOk,
            raw = raw
        )
    }

    /** Item không có trong lịch sử nhưng chỉ lệch 1 ký tự so với item đã biết (vd. MBYNVD0O) -> sửa lại. */
    private fun snapItem(item: String): String {
        if (item.isEmpty() || item in known) return item
        // Chỉ sửa khi item đủ dài (item ngắn như FP21 lệch 1 ký tự có thể là sản phẩm khác)
        if (item.length < 6) return item
        return known.firstOrNull { it.length >= 6 && editDistance(it, item, 1) <= 1 } ?: item
    }
}
