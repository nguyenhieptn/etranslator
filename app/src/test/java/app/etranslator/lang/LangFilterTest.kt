package app.etranslator.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LangFilterTest {
    @Test fun detectsScripts() {
        assertEquals("zh", ScriptLang.detect("我们今天去哪里吃饭"))
        assertEquals("vi", ScriptLang.detect("Hôm nay mình đi đâu"))
        assertEquals("vi", ScriptLang.detect("anh oi cai nay bao nhiêu"))
        assertEquals("en", ScriptLang.detect("Where should we go tonight"))
        assertEquals("zh", ScriptLang.detect("OK 这个多少钱"))
        assertNull(ScriptLang.detect("ok"))
        assertNull(ScriptLang.detect("我"))
    }

    @Test fun blocksTranslationOfSameLanguageSource() {
        val f = SameLangFilter("vi")
        f.source("s1", "Anh ơi", final = false)
        f.pair("t1", "s1")
        assertEquals(true, f.blocked("t1"))

        f.source("s2", "这个", final = false)
        f.pair("t2", "s2")
        assertEquals(false, f.blocked("t2"))
    }

    @Test fun unknownUntilEnoughText() {
        val f = SameLangFilter("vi")
        f.source("s1", "ok", final = false)
        f.pair("t1", "s1")
        assertNull(f.blocked("t1"))
        f.source("s1", " được rồi", final = false)
        assertEquals(true, f.blocked("t1"))
    }

    @Test fun newInterjectionDoesNotCutTranslationInProgress() {
        val f = SameLangFilter("vi")
        f.source("s1", "我们今天去哪里", final = false)
        assertEquals(false, f.blocked("t1")) // chưa ghép cặp: dùng câu gốc mới nhất, rồi chốt
        f.source("s2", "Ừ được rồi đấy", final = false) // người Việt nói chen
        assertEquals(false, f.blocked("t1"))
        assertEquals(true, f.blocked("t2"))
    }
}
