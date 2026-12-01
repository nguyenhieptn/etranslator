package app.etranslator.ui

import android.icu.text.Transliterator

/**
 * Pinyin có dấu thanh cho chữ Hán, chạy offline, không thêm thư viện:
 * 1. Bảng [WORDS] sửa cách đọc các từ đa âm thông dụng (khớp từ dài nhất trước).
 * 2. Phần còn lại dùng ICU có sẵn trong Android ("Han-Latin"), vốn chỉ chọn cách đọc phổ biến nhất của từng chữ
 *    nên hay sai từ đa âm (银行 → yín xíng, 便宜 → biàn yí, 觉得 → jué dé).
 * Không áp dụng biến điệu (一, 不 đổi thanh theo chữ sau) trừ các từ có trong bảng.
 */
object Pinyin {
    private val icu: Transliterator? by lazy { runCatching { Transliterator.getInstance("Han-Latin") }.getOrNull() }

    fun hasHan(text: String) = text.any(::isHan)

    private fun isHan(c: Char) = c in '\u4e00'..'\u9fff' || c in '\u3400'..'\u4dbf'

    /** null nếu không có chữ Hán hoặc máy không có ICU Han-Latin. */
    fun of(text: String): String? {
        if (!hasHan(text)) return null
        val t = icu ?: return null
        return convert(text) { run -> synchronized(t) { t.transliterate(run) } }
    }

    /** Tách theo bảng từ, phần còn lại qua [fallback] (ICU); tách riêng để kiểm thử trên JVM. */
    internal fun convert(text: String, fallback: (String) -> String): String {
        val out = StringBuilder()
        val pending = StringBuilder()
        fun flush() {
            if (pending.isEmpty()) return
            out.append(' ').append(fallback(pending.toString())).append(' ')
            pending.setLength(0)
        }
        var i = 0
        while (i < text.length) {
            var matched = false
            if (isHan(text[i])) {
                for (len in minOf(MAX_WORD, text.length - i) downTo 1) {
                    val py = WORDS[text.substring(i, i + len)] ?: continue
                    flush()
                    out.append(' ').append(py).append(' ')
                    i += len
                    matched = true
                    break
                }
            }
            if (!matched) pending.append(text[i++])
        }
        flush()
        val sb = StringBuilder()
        for (c in out) sb.append(PUNCT[c] ?: c)
        return sb.toString()
            .replace(Regex("\\s+([,.?!:;)\"])"), "$1") // không để khoảng trắng trước dấu câu
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    private val PUNCT = mapOf(
        '，' to ",", '。' to ".", '？' to "?", '！' to "!", '：' to ":", '；' to ";", '、' to ",",
        '（' to "(", '）' to ")", '“' to "\"", '”' to "\"", '《' to "\"", '》' to "\"",
    )

    private const val MAX_WORD = 3

    /** Từ đa âm / thanh nhẹ thông dụng mà ICU đọc sai. Thêm từ khi gặp lỗi thực tế. */
    private val WORDS = mapOf(
        // Trợ từ, thanh nhẹ
        "的" to "de", "了" to "le", "着" to "zhe", "么" to "me", "呢" to "ne", "吧" to "ba", "啊" to "a", "吗" to "ma",
        "这个" to "zhè ge", "那个" to "nà ge", "哪个" to "nǎ ge", "一个" to "yí ge", "两个" to "liǎng ge", "几个" to "jǐ ge",
        "什么" to "shén me", "怎么" to "zěn me", "为什么" to "wèi shén me", "怎么样" to "zěn me yàng",
        "觉得" to "jué de", "记得" to "jì de", "东西" to "dōng xi", "朋友" to "péng you", "先生" to "xiān sheng",
        "谢谢" to "xiè xie", "喜欢" to "xǐ huan", "知道" to "zhī dao", "时候" to "shí hou", "意思" to "yì si",
        "衣服" to "yī fu", "漂亮" to "piào liang", "舒服" to "shū fu", "休息" to "xiū xi", "麻烦" to "má fan",
        "客气" to "kè qi", "不客气" to "bú kè qi", "明白" to "míng bai", "地方" to "dì fang", "暖和" to "nuǎn huo",
        "没关系" to "méi guān xi", "对不起" to "duì bu qǐ", "差不多" to "chà bu duō", "好处" to "hǎo chu",
        "还是" to "hái shi", "头发" to "tóu fa", "大夫" to "dài fu", "结实" to "jiē shi", "便宜" to "pián yi",
        // Đa âm
        "银行" to "yín háng", "行业" to "háng yè", "一行" to "yì háng", "行长" to "háng zhǎng", "同行" to "tóng háng",
        "长大" to "zhǎng dà", "成长" to "chéng zhǎng", "校长" to "xiào zhǎng", "部长" to "bù zhǎng", "市长" to "shì zhǎng",
        "院长" to "yuàn zhǎng", "家长" to "jiā zhǎng", "组长" to "zǔ zhǎng", "董事长" to "dǒng shì zhǎng", "长得" to "zhǎng de",
        "长城" to "Cháng chéng", "重要" to "zhòng yào", "重量" to "zhòng liàng", "重新" to "chóng xīn", "重复" to "chóng fù",
        "还有" to "hái yǒu", "还没" to "hái méi", "还要" to "hái yào", "还在" to "hái zài", "还钱" to "huán qián",
        "还给" to "huán gěi", "归还" to "guī huán", "退还" to "tuì huán", "了解" to "liǎo jiě", "为了" to "wèi le",
        "因为" to "yīn wèi", "作为" to "zuò wéi", "认为" to "rèn wéi", "成为" to "chéng wéi", "音乐" to "yīn yuè",
        "快乐" to "kuài lè", "得到" to "dé dào", "不得不" to "bù dé bù", "数量" to "shù liàng", "数据" to "shù jù",
        "数字" to "shù zì", "爱好" to "ài hào", "睡觉" to "shuì jiào", "理发" to "lǐ fà", "首都" to "shǒu dū",
        "成都" to "Chéng dū", "都是" to "dōu shì", "出差" to "chū chāi", "差别" to "chā bié", "差距" to "chā jù",
        "调整" to "tiáo zhěng", "调查" to "diào chá", "空调" to "kōng tiáo", "处理" to "chǔ lǐ", "着急" to "zháo jí",
        "睡着" to "shuì zháo", "质量" to "zhì liàng", "教授" to "jiào shòu", "教室" to "jiào shì", "教育" to "jiào yù",
        "请教" to "qǐng jiào", "转账" to "zhuǎn zhàng", "会计" to "kuài jì", "一会儿" to "yí huìr", "种类" to "zhǒng lèi",
        "各种" to "gè zhǒng", "种植" to "zhòng zhí", "参与" to "cān yù", "给予" to "jǐ yǔ", "供给" to "gōng jǐ",
        "应该" to "yīng gāi", "答应" to "dā ying", "似的" to "shì de", "目的" to "mù dì", "的确" to "dí què",
        "合同" to "hé tong", "厦门" to "Xià mén", "大厦" to "dà shà", "重庆" to "Chóng qìng", "那么" to "nà me",
        // Biến điệu thường gặp của 一 / 不
        "一下" to "yí xià", "一样" to "yí yàng", "一定" to "yí dìng", "一共" to "yí gòng", "一起" to "yì qǐ",
        "一点" to "yì diǎn", "一些" to "yì xiē", "一直" to "yì zhí", "一般" to "yì bān", "一天" to "yì tiān",
        "不是" to "bú shì", "不要" to "bú yào", "不会" to "bú huì", "不对" to "bú duì", "不错" to "bú cuò",
        "不用" to "bú yòng", "不过" to "bú guò", "不客" to "bú kè",
    )
}
