package app.etranslator.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ICU không có trên JVM: hàm giả đổi mỗi chữ Hán đi qua ICU thành "x " (giống ICU tách âm tiết bằng dấu cách). */
class PinyinTest {
    private fun py(text: String) = Pinyin.convert(text) { run ->
        run.map { c -> if (Pinyin.hasHan(c.toString())) "x " else c.toString() }.joinToString("")
    }

    @Test fun commonPolyphonesUseWordTable() {
        assertEquals("yín háng x nǎ ge?", py("银行在哪个？"))
        assertEquals("zhè ge x x x x x pián yi yì diǎn ma", py("这个多少钱可以便宜一点吗"))
    }

    @Test fun longestMatchWins() {
        assertEquals("wèi shén me", py("为什么"))
        assertEquals("bú kè qi", py("不客气"))
    }

    @Test fun keepsLatinAndConvertsPunctuation() {
        assertEquals("OK x x x x x x", py("OK 报价单发给我"))
        assertEquals("x x,x jué de x x.", py("你好，我觉得很好。"))
    }

    @Test fun detectsHan() {
        assertTrue(Pinyin.hasHan("OK 你好"))
        assertFalse(Pinyin.hasHan("Xin chào"))
    }
}
