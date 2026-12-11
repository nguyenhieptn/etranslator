package app.etranslator.text

/** Mã ngôn ngữ giao diện ("vi", "en", "zh") từ một thẻ ngôn ngữ như "vi-VN", "zh-Hans-CN". Ngôn ngữ lạ: tiếng Anh. */
fun uiLang(tag: String): String = when {
    tag.startsWith("vi") -> "vi"
    tag.startsWith("zh") -> "zh"
    else -> "en"
}

/** Chuỗi theo ngôn ngữ [lang], thay các chỗ %1$s, %s, %1$d, %1$.2f (cùng bảng với strings.xml của Android). */
fun S.text(lang: String, vararg args: Any?): String {
    val t = when (lang) { "vi" -> vi; "zh" -> zh; else -> en }
    return if (args.isEmpty()) t else formatText(t, lang, args)
}

private val PLACEHOLDER = Regex("%(?:(\\d+)\\$)?(?:\\.(\\d+))?([sdf%])")

private fun formatText(t: String, lang: String, args: Array<out Any?>): String {
    var next = 0
    return PLACEHOLDER.replace(t) { m ->
        val (index, digits, type) = m.destructured
        if (type == "%") return@replace "%"
        val arg = args.getOrNull(if (index.isEmpty()) next++ else index.toInt() - 1)
        if (type == "f") decimal((arg as Number).toDouble(), digits.ifEmpty { "6" }.toInt(), lang) else arg.toString()
    }
}

/** Số thập phân với đúng [digits] chữ số; tiếng Việt dùng dấu phẩy thập phân và dấu chấm hàng nghìn. */
fun decimal(v: Double, digits: Int, lang: String, grouping: Boolean = false): String {
    var scale = 1L
    repeat(digits) { scale *= 10 }
    val n = kotlin.math.round(kotlin.math.abs(v) * scale).toLong()
    val whole = (n / scale).toString().let { if (grouping) group(it, if (lang == "vi") '.' else ',') else it }
    val sign = if (v < 0 && n != 0L) "-" else ""
    if (digits == 0) return sign + whole
    return sign + whole + (if (lang == "vi") ',' else '.') + (n % scale).toString().padStart(digits, '0')
}

private fun group(digits: String, sep: Char): String =
    digits.reversed().chunked(3).joinToString(sep.toString()).reversed()

/**
 * Chuỗi giao diện cho mã ngoài màn hình (engine, tài khoản). Mỗi nền tảng gắn [lang] lúc khởi động;
 * trong Compose dùng str() của module ui để vẽ lại khi đổi ngôn ngữ.
 */
object UiText {
    var lang: () -> String = { "vi" }
    fun get(s: S, vararg args: Any?): String = s.text(lang(), *args)
}
