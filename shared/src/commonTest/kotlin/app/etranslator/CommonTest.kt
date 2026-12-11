package app.etranslator

import app.etranslator.text.S
import app.etranslator.text.decimal
import app.etranslator.text.text
import kotlin.test.Test
import kotlin.test.assertEquals

class CommonTest {
    private fun src(l: List<Entry>, id: String, t: String, key: Long) = Transcript.upsert(l, Direction.THEM, id, true, t, false, key)
    private fun tr(l: List<Entry>, id: String, t: String, key: Long) = Transcript.upsert(l, Direction.THEM, id, false, t, false, key)

    @Test fun translationJoinsLatestSourceWithoutPair() {
        var l = src(emptyList(), "s1", "你", 1)
        l = src(l, "s1", "好", 2)
        l = tr(l, "t1", "Xin chào", 3)
        assertEquals(listOf(Entry(1, Direction.THEM, "s1", "t1", "你好", "Xin chào")), l)
    }

    @Test fun pairKeepsTranslationsApart() {
        var l = src(src(emptyList(), "s1", "一", 1), "s2", "二", 2)
        l = Transcript.pair(l, Direction.THEM, "t1", "s1")
        l = tr(tr(l, "t1", "Một", 3), "t2", "Hai", 4)
        assertEquals(listOf("Một", "Hai"), l.map { it.translation })
    }

    @Test fun skipMarksOnlyThatDirection() {
        val l = src(emptyList(), "s1", "Anh ơi", 1)
        assertEquals(false, Transcript.skip(l, Direction.ME, "s1", null).single().skipped)
        assertEquals(true, Transcript.skip(l, Direction.THEM, "s1", null).single().skipped)
    }

    @Test fun stringsFormatPerLanguage() {
        assertEquals("$0,42", S.status_cost.text("vi", 0.42))
        assertEquals("$0.42", S.status_cost.text("en", 0.42))
        assertEquals("+22%", S.bill_bonus.text("zh", 22))
        assertEquals("1.234,5", decimal(1234.5, 1, "vi", grouping = true))
        assertEquals("-0.07", decimal(-0.066, 2, "en"))
    }

    /** Mỗi chuỗi có cùng bộ chỗ thay thế ở cả 3 ngôn ngữ. */
    @Test fun placeholdersMatch() {
        val re = Regex("%(?:\\d+\\$)?(?:\\.\\d+)?[sdf]")
        for (s in S.entries) {
            val want = re.findAll(s.vi).map { it.value }.sorted().toList()
            assertEquals(want, re.findAll(s.en).map { it.value }.sorted().toList(), s.name)
            assertEquals(want, re.findAll(s.zh).map { it.value }.sorted().toList(), s.name)
        }
    }
}
