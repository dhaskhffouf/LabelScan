package com.shan.labelscan

import com.google.mlkit.vision.text.Text
import kotlin.math.abs

data class ParsedLabel(
    val item: String = "",
    val lot: String = "",
    val thickness: Int? = null,
    val width: Int? = null,
    val length: Int? = null,
    val area: Int? = null,          // diện tích (m²) in trên tem, dùng để đối chiếu Rộng × Dài
    val lotFromQr: Boolean = false,
    val areaOk: Boolean = false,    // Rộng × Dài / 1000 ≈ diện tích
    val specOk: Boolean = false,    // lấy từ một dòng Spec dạng 50µm*1095mm*6100m
    val raw: String = ""            // chữ OCR đọc được (để chẩn đoán khi sai)
)

/** Khoảng cách chỉnh sửa; trả về limit+1 nếu chắc chắn lớn hơn limit. */
internal fun editDistance(a: String, b: String, limit: Int = 2): Int {
    if (abs(a.length - b.length) > limit) return limit + 1
    val dp = Array(a.length + 1) { IntArray(b.length + 1) }
    for (i in 0..a.length) dp[i][0] = i
    for (j in 0..b.length) dp[0][j] = j
    for (i in 1..a.length) for (j in 1..b.length) {
        val c = if (a[i - 1] == b[j - 1]) 0 else 1
        dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + c)
    }
    return dp[a.length][b.length]
}

/**
 * Đọc tem theo vị trí ô: nhãn -> giá trị nằm ngay BÊN DƯỚI hoặc BÊN PHẢI nhãn.
 * Dùng được cho nhiều mẫu tem:
 *  - Shan Light: Item number / Thickness / Width / Length / ROLL NO. (giá trị bên dưới, có đơn vị: 23µm, 1090mm)
 *  - Hefei Lucky: TYPE / THICKNESS(µm) / WIDTH(mm) / LENGTH(m) / AREA(m2) / ROLL NO (bên dưới, số trần)
 *  - SHFILMS: Type / Lot.No. (giá trị bên phải) và dòng Spec 50µm*1095mm*6100m
 * Rộng × Dài được đối chiếu với diện tích in trên tem (nếu tem có).
 */
object LabelParser {
    /** Lot No hợp lệ (dùng kiểm tra ô nhập): chữ/số/gạch ngang, 8-24 ký tự. */
    val LOT = Regex("[A-Z0-9][A-Z0-9-]{7,23}")

    private val LOT_SCAN = Regex("[A-Z]\\d{6}[A-Z0-9]{6,20}")
    private val ITEM = Regex("^[A-Z]{3,}[A-Z0-9-]*\\d$")
    private val IC = RegexOption.IGNORE_CASE

    private val ROLL_LABEL = Regex("roll\\s*n\\w*\\.?", IC)
    private val LOT_LABEL = Regex("lot\\s*\\.?\\s*n\\w*\\.?", IC)
    private val ITEM_LABEL = Regex("item\\s*n\\w*|\\btype\\b", IC)

    // Từ của nhãn in trên tem: không bao giờ là mã sản phẩm
    private val LABEL_WORDS = listOf(
        "AREA", "WIDTH", "LENGTH", "THICK", "WEIGHT", "NET", "CORE", "REMARK", "WORK", "ORDER",
        "DATE", "PACKING", "PRODUCT", "POLYESTER", "ORIGIN", "ROLL", "LOT", "TYPE", "ITEM",
        "NUMBER", "DESCRIPTION", "MADE", "CHINA", "CORONA", "INSIDE", "FILM", "PET",
        "GRADE", "NAME", "SPEC", "CHECK", "SURFACE", "PRODUCTION", "CERTIFICATE"
    )

    private fun squash(s: String) = s.uppercase().filter { !it.isWhitespace() }

    private fun looksLikeLabel(s: String) = LABEL_WORDS.any { s.startsWith(it) }

    private fun lotShape(s: String) =
        LOT.matches(s) && s.any(Char::isLetter) && s.any(Char::isDigit)

    /** Sửa nhầm hay gặp trong số: 1O90 -> 1090, 12l00 -> 12100. */
    private fun fixDigits(s: String) = s
        .replace(Regex("(?<=\\d)[Oo]+(?=\\d|[ \\t]*[mMµμ])")) { "0".repeat(it.value.length) }
        .replace(Regex("(?<=\\d)[lI|]+(?=\\d|[ \\t]*[mMµμ])")) { "1".repeat(it.value.length) }

    fun parse(text: Text, qrValues: List<String>): ParsedLabel {
        val lines = text.textBlocks.flatMap { it.lines }
        val raw = lines.joinToString("\n") { it.text }
        val flat = fixDigits(raw)

        fun ints(re: Regex) = re.findAll(flat).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
        fun belowInt(label: String): Int? =
            valueBelow(lines, Regex(label, IC))
                ?.let { Regex("\\d+").find(fixDigits(it))?.value?.toIntOrNull() }

        // ---- Lot No: ô bên dưới/bên phải nhãn ROLL NO, hoặc bên phải nhãn "Lot.No."
        // Một dòng OCR có thể dính cả chữ của ô bên cạnh ("B2607…0000 Treat ment"):
        // tách theo từng từ và chọn từ giống mã lot, bỏ chữ cái dính ở cuối (vd. TREATMENT).
        fun keep(t: String) = t.uppercase()
            .filter { it.isLetterOrDigit() || it == '-' }
            .replace(Regex("[A-Z]{4,}$"), "")
        fun lotClean(s: String?): String? {
            if (s == null) return null
            val tokens = s.trim().split(Regex("\\s+")).map { keep(it) }
            return tokens.firstOrNull { lotShape(it) && !looksLikeLabel(it) }
                ?: keep(s.filter { !it.isWhitespace() }).takeIf { lotShape(it) }
        }
        val lotOcr = lotClean(valueBelow(lines, ROLL_LABEL))
            ?: lotClean(valueRight(lines, ROLL_LABEL))
            ?: lotClean(valueRight(lines, LOT_LABEL))
            ?: lines.firstNotNullOfOrNull { l ->
                l.text.split(Regex("\\s+")).firstNotNullOfOrNull { LOT_SCAN.matchEntire(keep(it))?.value }
            }
        val qrCands = qrValues.map { squash(it) }.filter { lotShape(it) }
        // QR giống chữ OCR (lệch ≤2 ký tự) -> dùng QR để sửa lỗi OCR. OCR không đọc được lot thì dùng QR đầu tiên.
        val qrLot = if (lotOcr != null) qrCands.firstOrNull { editDistance(it, lotOcr, 3) <= 2 }
        else qrCands.firstOrNull()
        val lot = qrLot ?: lotOcr ?: ""

        // ---- Tên sản phẩm: Item number (Shan Light) / TYPE (Hefei Lucky, SHFILMS)
        fun clean(s: String) = squash(s).filter { it.isLetterOrDigit() || it == '-' }.trim('-')
        fun okItem(s: String?) = s?.let { clean(it) }
            ?.takeIf { it.length in 3..16 && it.any(Char::isDigit) && it.any(Char::isLetter) && !looksLikeLabel(it) }
        val item = okItem(valueBelow(lines, ITEM_LABEL))
            ?: okItem(valueRight(lines, ITEM_LABEL))
            ?: lines.map { clean(it.text) }
                .firstOrNull { it != lot && it.length in 6..14 && ITEM.matches(it) && !looksLikeLabel(it) }
            ?: ""

        // ---- Dòng Spec: 50µm*1095mm*6100m (độ dày * rộng * dài)
        val spec = Regex(
            "(?<![\\d.,])(\\d{1,3})[ \\t]*[µμuUpPjJ][mM][ \\t]*[*xX×][ \\t]*(\\d{3,4})[ \\t]*[mM][mM]" +
                "[ \\t]*[*xX×][ \\t]*(\\d{3,6})[ \\t]*[mM](?![a-zA-Z²³\\d])"
        ).find(flat)?.let { m ->
            Triple(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        }?.takeIf { (t, w, l) -> t in 3..300 && w in 100..3000 && l in 100..100000 }

        // ---- Các số: dòng Spec, ô dưới nhãn (số trần), rồi theo đơn vị (23µm, 1090mm, 12100m)
        val thickness = (listOfNotNull(spec?.first, belowInt("thick")) +
            ints(Regex("(?<![\\d.,])(\\d{1,3})[ \\t]*[µμuUpPjJ][mM]\\b")))
            .firstOrNull { it in 3..300 }

        val widths = (listOfNotNull(spec?.second, belowInt("\\bwidth\\b")) +
            ints(Regex("(?<![\\d.,])(\\d{3,4})[ \\t]*[mM][mM]")))
            .filter { it in 100..3000 }.distinct()

        // "12100m" nhưng không lấy "1090mm" hay "13189m²" / "13189m2"
        val lengths = (listOfNotNull(spec?.third, belowInt("\\blength\\b")) +
            ints(Regex("(?<![\\d.,])(\\d{3,6})[ \\t]*[mM](?![a-zA-Z²³\\d])")))
            .filter { it in 100..100000 }.distinct()

        val area = (listOfNotNull(belowInt("\\barea\\b")) +
            ints(Regex("(?<![\\d.,])(\\d{4,7})[ \\t]*[mM][ \\t]*[²³2]")))
            .firstOrNull()

        // Diện tích = Rộng(mm)/1000 × Dài(m). Chọn cặp khớp diện tích -> gần như chắc chắn đúng.
        fun findPair(ws: Collection<Int>, ls: Collection<Int>, a: Int): Pair<Int, Int>? {
            for (w in ws) for (l in ls) if (abs(w * l / 1000.0 - a) <= 0.6) return w to l
            return null
        }

        var width = widths.firstOrNull()
        var length = lengths.firstOrNull()
        var ok = false
        if (area != null) {
            // 1) từ các số đã nhận diện theo nhãn/đơn vị
            var pair = findPair(widths, lengths, area)
            // 2) dự phòng: mọi số trên tem (khi OCR làm mất nhãn hoặc đơn vị)
            if (pair == null) {
                val all = ints(Regex("(?<![\\d.,-])(\\d{3,6})(?!\\d)")).distinct()
                pair = findPair(all.filter { it in 100..3000 }, all.filter { it in 100..100000 }, area)
            }
            if (pair != null) {
                width = pair.first; length = pair.second; ok = true
            }
        }

        return ParsedLabel(
            item = item, lot = lot, thickness = thickness,
            width = width, length = length, area = area,
            lotFromQr = qrLot != null, areaOk = ok, specOk = spec != null, raw = raw
        )
    }

    /** Dòng chữ nằm ngay bên dưới dòng nhãn (cùng cột). */
    private fun valueBelow(lines: List<Text.Line>, label: Regex): String? {
        val lab = lines.firstOrNull { label.containsMatchIn(it.text) } ?: return null
        val lb = lab.boundingBox ?: return null
        return lines
            .filter { it !== lab && it.boundingBox != null }
            .filter {
                val b = it.boundingBox!!
                b.top >= lb.bottom - 5 &&
                    b.top - lb.bottom < lb.height() * 4 &&
                    minOf(b.right, lb.right) - maxOf(b.left, lb.left) > 0
            }
            .minByOrNull { it.boundingBox!!.top }
            ?.text
    }

    /** Chữ đứng sau nhãn trên cùng dòng ("Lot.No. B2607…"), hoặc dòng nằm bên phải nhãn (cùng hàng). */
    private fun valueRight(lines: List<Text.Line>, label: Regex): String? {
        val lab = lines.firstOrNull { label.containsMatchIn(it.text) } ?: return null
        label.find(lab.text)?.let { m ->
            val rest = lab.text.substring(m.range.last + 1).trim()
            if (rest.length >= 3) return rest
        }
        val lb = lab.boundingBox ?: return null
        return lines
            .filter { it !== lab && it.boundingBox != null }
            .filter {
                val b = it.boundingBox!!
                b.left >= lb.right - 10 &&
                    minOf(b.bottom, lb.bottom) - maxOf(b.top, lb.top) > lb.height() * 0.3
            }
            .minByOrNull { it.boundingBox!!.left }
            ?.text
    }
}
