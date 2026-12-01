package app.etranslator.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlossaryTest {
    private val g = Glossary.defaults

    @Test fun defaultsHaveBothDirectionsForZhVi() {
        val trade = g.domain("trade")
        assertEquals("báo giá", trade.terms["zh>vi"]!!["报价"])
        assertEquals("报价", trade.terms["vi>zh"]!!["báo giá"])
        assertEquals(9, g.domains.size)
    }

    @Test fun sameWordDiffersByDomain() {
        assertEquals("API", g.phrases("it", "zh", "vi")["接口"])
        assertEquals("khớp nối", g.phrases("machinery", "zh", "vi")["接口"])
    }

    @Test fun personalOverridesDomainAndComesFirst() {
        val withPersonal = g.copy(personal = mapOf("zh>vi" to mapOf("报价" to "bảng giá", "华为" to "Huawei")))
        val p = withPersonal.phrases("trade", "zh", "vi")
        assertEquals("bảng giá", p["报价"])
        assertEquals("报价", p.keys.first())
    }

    @Test fun phrasesAreLimited() {
        assertEquals(5, g.phrases("trade", "zh", "vi", limit = 5).size)
        assertTrue(g.phrases("general", "en", "vi").isEmpty())
    }

    @Test fun unknownDomainFallsBackToGeneral() {
        assertEquals("general", g.domain("nope").id)
    }

    @Test fun jsonRoundTripKeepsEditsAndOrder() {
        val edited = g.withDomain(g.domain("it").copy(description = "Triển khai ERP", terms = mapOf("zh>vi" to linkedMapOf("甲" to "A", "乙" to "B"))))
            .copy(personal = mapOf("vi>zh" to mapOf("công ty ABC" to "ABC公司")))
        val back = Glossary.fromJson(edited.toJson())
        assertEquals("Triển khai ERP", back.domain("it").description)
        assertEquals(listOf("甲", "乙"), back.domain("it").terms["zh>vi"]!!.keys.toList())
        assertEquals("ABC公司", back.personal["vi>zh"]!!["công ty ABC"])
        assertEquals("Thương mại – đàm phán", back.domain("trade").name) // lĩnh vực chưa sửa giữ mặc định
    }

    @Test fun brokenJsonFallsBackToDefaults() {
        assertEquals(g.domains.size, Glossary.fromJson("{not json").domains.size)
        assertEquals(g.domains.size, Glossary.fromJson(null).domains.size)
    }

    @Test fun parsesPastedLines() {
        val lines = Glossary.parseLines("报价 = báo giá\n交期=>thời gian giao hàng\nrác\n = thiếu nguồn\n样品\thàng mẫu")
        assertEquals(listOf("报价" to "báo giá", "交期" to "thời gian giao hàng", "样品" to "hàng mẫu"), lines)
    }
}
