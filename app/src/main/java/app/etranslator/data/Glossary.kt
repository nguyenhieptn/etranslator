package app.etranslator.data

import android.content.Context
import app.etranslator.R
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File

/**
 * Lĩnh vực dịch và bảng thuật ngữ.
 * - LiveTranslate 3.8: chỉ nhận bảng thuật ngữ (`translation.corpus.phrases`, khuyến nghị ≤ 1000 mục).
 * - Audio Realtime: nhận mô tả lĩnh vực + văn phong + thuật ngữ qua `instructions`.
 * Thuật ngữ lưu theo chiều dịch, khóa "nguồn>đích" (vd. "zh>vi"): khóa của bảng là từ ở ngôn ngữ nguồn.
 */
data class Domain(
    val id: String,
    val name: String,
    val description: String,
    /** chiều ("zh>vi") -> (thuật ngữ nguồn -> bản dịch), giữ thứ tự nhập. */
    val terms: Map<String, Map<String, String>>,
)

data class Glossary(val domains: List<Domain>, val personal: Map<String, Map<String, String>>) {

    fun domain(id: String): Domain = domains.firstOrNull { it.id == id } ?: domains.first()

    /** Thuật ngữ dùng cho một chiều dịch: của lĩnh vực + cá nhân (cá nhân thắng khi trùng), tối đa [limit] mục. */
    fun phrases(domainId: String, source: String, target: String, limit: Int = MAX_PHRASES): Map<String, String> {
        val key = dir(source, target)
        val merged = LinkedHashMap<String, String>()
        personal[key]?.let(merged::putAll)
        domain(domainId).terms[key]?.forEach { (k, v) -> if (k !in merged) merged[k] = v }
        return merged.entries.take(limit).associate { it.key to it.value }
    }

    fun withDomain(d: Domain) = copy(domains = domains.map { if (it.id == d.id) d else it })

    fun toJson(): String = buildJsonObject {
        putJsonObject("domains") {
            for (d in domains) putJsonObject(d.id) {
                put("description", d.description)
                put("terms", termsJson(d.terms))
            }
        }
        put("personal", termsJson(personal))
    }.toString()

    companion object {
        const val MAX_PHRASES = 1000
        const val DEFAULT_DOMAIN = "general"

        fun dir(source: String, target: String) = "$source>$target"

        val defaults: Glossary by lazy { Glossary(DefaultDomains.all, emptyMap()) }

        /** Đọc JSON đã lưu; lĩnh vực nào chưa có (hoặc JSON hỏng) thì dùng mặc định. Tên lĩnh vực luôn theo mặc định. */
        fun fromJson(text: String?): Glossary {
            val root = text?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
                ?: return defaults
            val saved = root["domains"] as? JsonObject
            val domains = defaults.domains.map { d ->
                val o = saved?.get(d.id) as? JsonObject ?: return@map d
                d.copy(
                    description = (o["description"] as? JsonPrimitive)?.contentOrNull ?: d.description,
                    terms = parseTerms(o["terms"] as? JsonObject) ?: d.terms,
                )
            }
            return Glossary(domains, parseTerms(root["personal"] as? JsonObject).orEmpty())
        }

        private fun termsJson(terms: Map<String, Map<String, String>>) = buildJsonObject {
            for ((key, map) in terms) putJsonObject(key) { map.forEach { (k, v) -> put(k, v) } }
        }

        private fun parseTerms(o: JsonObject?): Map<String, Map<String, String>>? = o?.mapValues { (_, v) ->
            (v as? JsonObject)?.entries
                ?.mapNotNull { (k, t) -> (t as? JsonPrimitive)?.contentOrNull?.let { k to it } }
                ?.toMap(LinkedHashMap())
                .orEmpty()
        }

        /** Đọc nhiều dòng "nguồn = đích" (cũng nhận "=>", tab). Dòng không hợp lệ bị bỏ qua. */
        fun parseLines(text: String): List<Pair<String, String>> = text.lines().mapNotNull { line ->
            val sep = listOf("=>", "=", "\t").firstOrNull { it in line } ?: return@mapNotNull null
            val src = line.substringBefore(sep).trim()
            val tgt = line.substringAfter(sep).trim()
            if (src.isEmpty() || tgt.isEmpty()) null else src to tgt
        }
    }
}

/** Tên hiển thị của lĩnh vực theo ngôn ngữ giao diện (tên trong [Domain] là tiếng Việt, dùng làm dự phòng). */
fun domainLabel(context: Context, d: Domain): String {
    val res = when (d.id) {
        "general" -> R.string.domain_general
        "trade" -> R.string.domain_trade
        "it" -> R.string.domain_it
        "machinery" -> R.string.domain_machinery
        "academic" -> R.string.domain_academic
        "medical" -> R.string.domain_medical
        "legal" -> R.string.domain_legal
        "finance" -> R.string.domain_finance
        "custom" -> R.string.domain_custom
        else -> return d.name
    }
    return context.getString(res)
}

/** Lưu bảng thuật ngữ đã sửa vào files/glossary.json. */
class GlossaryStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "glossary.json")

    fun load(): Glossary = Glossary.fromJson(runCatching { file.readText() }.getOrNull())

    fun save(g: Glossary) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(g.toJson())
        tmp.renameTo(file)
    }
}

/**
 * Bộ thuật ngữ khởi đầu (Trung -> Việt; chiều Việt -> Trung tự đảo ngược). Người dùng nên rà lại cho ngành mình.
 * Không gộp chung các lĩnh vực: cùng một từ có thể dịch khác nhau theo ngành (vd. 接口: API / khớp nối).
 */
private object DefaultDomains {
    private fun domain(id: String, name: String, description: String, vararg zhVi: Pair<String, String>): Domain {
        val forward = LinkedHashMap<String, String>().apply { zhVi.forEach { (k, v) -> putIfAbsent(k, v) } }
        val backward = LinkedHashMap<String, String>().apply { zhVi.forEach { (k, v) -> putIfAbsent(v, k) } }
        return Domain(id, name, description, mapOf("zh>vi" to forward, "vi>zh" to backward))
    }

    val all = listOf(
        domain(
            "general", "Chung – đời sống", "Giao tiếp đời thường: du lịch, ăn uống, mua sắm, đi lại, khách sạn.",
            "高铁" to "tàu cao tốc", "地铁" to "tàu điện ngầm", "打车" to "gọi xe", "扫码" to "quét mã",
            "二维码" to "mã QR", "微信支付" to "thanh toán WeChat", "支付宝" to "Alipay", "酒店" to "khách sạn",
            "前台" to "lễ tân", "入住" to "nhận phòng", "退房" to "trả phòng", "押金" to "tiền đặt cọc",
            "发票" to "hóa đơn", "菜单" to "thực đơn", "买单" to "tính tiền", "打包" to "gói mang về",
            "不要辣" to "không cay", "微辣" to "cay nhẹ", "外卖" to "đồ ăn giao tận nơi", "便利店" to "cửa hàng tiện lợi",
            "充电宝" to "sạc dự phòng", "身份证" to "căn cước", "护照" to "hộ chiếu", "火车站" to "ga tàu",
            "机场" to "sân bay", "登机牌" to "thẻ lên máy bay", "行李" to "hành lý", "洗手间" to "nhà vệ sinh",
        ),
        domain(
            "trade", "Thương mại – đàm phán",
            "Thương mại và đàm phán kinh doanh: báo giá, đặt hàng, thanh toán, xuất nhập khẩu, logistics.",
            "报价" to "báo giá", "询价" to "hỏi giá", "起订量" to "số lượng đặt hàng tối thiểu", "交期" to "thời gian giao hàng",
            "样品" to "hàng mẫu", "打样" to "làm mẫu", "订单" to "đơn hàng", "定金" to "tiền đặt cọc",
            "尾款" to "khoản thanh toán còn lại", "付款方式" to "phương thức thanh toán", "信用证" to "thư tín dụng L/C",
            "电汇" to "chuyển tiền T/T", "离岸价" to "giá FOB", "到岸价" to "giá CIF", "出厂价" to "giá xuất xưởng",
            "批发价" to "giá bán buôn", "零售价" to "giá bán lẻ", "运费" to "cước vận chuyển", "海运" to "vận tải đường biển",
            "空运" to "vận tải hàng không", "报关" to "khai báo hải quan", "清关" to "thông quan", "关税" to "thuế nhập khẩu",
            "增值税" to "thuế giá trị gia tăng", "合同" to "hợp đồng", "代理商" to "đại lý", "经销商" to "nhà phân phối",
            "供应商" to "nhà cung cấp", "质检" to "kiểm tra chất lượng", "包装" to "đóng gói", "集装箱" to "container",
            "折扣" to "chiết khấu", "毛利" to "lợi nhuận gộp", "售后" to "dịch vụ hậu mãi", "库存" to "hàng tồn kho",
        ),
        domain(
            "it", "CNTT – phần mềm",
            "Công nghệ thông tin: phần mềm, hạ tầng mạng, máy chủ, triển khai hệ thống, trí tuệ nhân tạo.",
            "服务器" to "máy chủ", "数据库" to "cơ sở dữ liệu", "部署" to "triển khai", "上线" to "đưa vào vận hành",
            "接口" to "API", "前端" to "front-end", "后端" to "back-end", "源代码" to "mã nguồn", "框架" to "framework",
            "云计算" to "điện toán đám mây", "带宽" to "băng thông", "延迟" to "độ trễ", "并发" to "truy cập đồng thời",
            "负载均衡" to "cân bằng tải", "缓存" to "bộ nhớ đệm", "漏洞" to "lỗ hổng", "补丁" to "bản vá",
            "测试" to "kiểm thử", "需求" to "yêu cầu", "版本" to "phiên bản", "迭代" to "vòng phát triển",
            "运维" to "vận hành hệ thống", "人工智能" to "trí tuệ nhân tạo", "大模型" to "mô hình ngôn ngữ lớn",
            "算法" to "thuật toán", "权限" to "quyền truy cập", "加密" to "mã hóa", "小程序" to "mini app",
            "宕机" to "sập hệ thống", "备份" to "sao lưu", "数据中心" to "trung tâm dữ liệu", "防火墙" to "tường lửa",
        ),
        domain(
            "machinery", "Kỹ thuật – máy móc – sản xuất",
            "Kỹ thuật cơ khí, điện, máy móc, nhà máy sản xuất, lắp đặt, vận hành và bảo trì thiết bị.",
            "数控机床" to "máy CNC", "机床" to "máy công cụ", "车床" to "máy tiện", "铣床" to "máy phay",
            "磨床" to "máy mài", "模具" to "khuôn", "注塑机" to "máy ép nhựa", "冲压" to "dập",
            "焊接" to "hàn", "公差" to "dung sai", "精度" to "độ chính xác", "图纸" to "bản vẽ",
            "零件" to "chi tiết", "配件" to "phụ tùng", "轴承" to "vòng bi", "齿轮" to "bánh răng",
            "电机" to "động cơ điện", "减速机" to "hộp giảm tốc", "液压" to "thủy lực", "气动" to "khí nén",
            "传感器" to "cảm biến", "变频器" to "biến tần", "可编程控制器" to "PLC", "生产线" to "dây chuyền sản xuất",
            "产能" to "năng lực sản xuất", "良品率" to "tỷ lệ hàng đạt", "不良品" to "hàng lỗi", "保养" to "bảo dưỡng",
            "调试" to "chạy thử và hiệu chỉnh", "安装" to "lắp đặt", "故障" to "sự cố", "不锈钢" to "thép không gỉ",
            "热处理" to "nhiệt luyện", "电压" to "điện áp", "功率" to "công suất", "接口" to "khớp nối",
        ),
        domain(
            "academic", "Học thuật – nghiên cứu", "Học thuật: nghiên cứu khoa học, giảng dạy, hội thảo, công bố khoa học.",
            "论文" to "bài báo khoa học", "毕业论文" to "luận văn tốt nghiệp", "博士" to "tiến sĩ", "硕士" to "thạc sĩ",
            "导师" to "người hướng dẫn", "课题" to "đề tài", "研究方法" to "phương pháp nghiên cứu",
            "文献综述" to "tổng quan tài liệu", "实验" to "thí nghiệm", "样本" to "mẫu nghiên cứu", "假设" to "giả thuyết",
            "结论" to "kết luận", "摘要" to "tóm tắt", "期刊" to "tạp chí", "研讨会" to "hội thảo", "答辩" to "bảo vệ",
            "学分" to "tín chỉ", "学期" to "học kỳ", "奖学金" to "học bổng", "引用" to "trích dẫn",
            "同行评审" to "bình duyệt", "发表" to "công bố", "教授" to "giáo sư", "副教授" to "phó giáo sư",
            "讲师" to "giảng viên", "研究生" to "học viên sau đại học", "本科" to "đại học", "实验室" to "phòng thí nghiệm",
        ),
        domain(
            "medical", "Y tế", "Y tế: khám chữa bệnh, triệu chứng, xét nghiệm, thuốc, bệnh viện.",
            "挂号" to "đăng ký khám", "门诊" to "khám ngoại trú", "急诊" to "cấp cứu", "住院" to "nhập viện",
            "处方" to "đơn thuốc", "药店" to "nhà thuốc", "发烧" to "sốt", "咳嗽" to "ho", "头疼" to "đau đầu",
            "拉肚子" to "tiêu chảy", "过敏" to "dị ứng", "血压" to "huyết áp", "血糖" to "đường huyết",
            "验血" to "xét nghiệm máu", "化验单" to "phiếu xét nghiệm", "拍片" to "chụp X-quang",
            "核磁共振" to "chụp cộng hưởng từ MRI", "抗生素" to "kháng sinh", "退烧药" to "thuốc hạ sốt",
            "止痛药" to "thuốc giảm đau", "输液" to "truyền dịch", "打针" to "tiêm", "医保" to "bảo hiểm y tế",
            "内科" to "khoa nội", "外科" to "khoa ngoại", "牙科" to "nha khoa", "儿科" to "khoa nhi",
            "手术" to "phẫu thuật", "副作用" to "tác dụng phụ", "饭后" to "sau khi ăn",
        ),
        domain(
            "legal", "Pháp lý – hành chính",
            "Pháp lý và hành chính: hợp đồng, thị thực, cư trú, hải quan, công an, giấy phép, sở hữu trí tuệ.",
            "合同" to "hợp đồng", "条款" to "điều khoản", "违约" to "vi phạm hợp đồng", "违约金" to "tiền phạt vi phạm",
            "签字" to "ký tên", "盖章" to "đóng dấu", "公章" to "con dấu công ty", "营业执照" to "giấy phép kinh doanh",
            "法人" to "người đại diện theo pháp luật", "签证" to "thị thực", "居留许可" to "giấy phép cư trú",
            "工作许可" to "giấy phép lao động", "公安局" to "cục công an", "派出所" to "đồn công an",
            "出入境" to "xuất nhập cảnh", "海关" to "hải quan", "公证" to "công chứng", "认证" to "chứng nhận",
            "律师" to "luật sư", "诉讼" to "kiện tụng", "仲裁" to "trọng tài", "知识产权" to "sở hữu trí tuệ",
            "商标" to "nhãn hiệu", "专利" to "bằng sáng chế", "税务局" to "cục thuế", "罚款" to "tiền phạt",
            "授权书" to "giấy ủy quyền", "住宿登记" to "đăng ký tạm trú",
        ),
        domain(
            "finance", "Tài chính – ngân hàng", "Tài chính và ngân hàng: tài khoản, chuyển tiền, thanh toán, kế toán, đầu tư.",
            "汇款" to "chuyển tiền", "转账" to "chuyển khoản", "开户" to "mở tài khoản", "账户" to "tài khoản",
            "银行卡" to "thẻ ngân hàng", "汇率" to "tỷ giá", "人民币" to "nhân dân tệ", "越南盾" to "đồng Việt Nam",
            "美元" to "đô la Mỹ", "手续费" to "phí giao dịch", "利息" to "tiền lãi", "利率" to "lãi suất",
            "贷款" to "khoản vay", "存款" to "tiền gửi", "取款" to "rút tiền", "余额" to "số dư",
            "对账单" to "sao kê", "投资" to "đầu tư", "股票" to "cổ phiếu", "股东" to "cổ đông",
            "融资" to "huy động vốn", "现金流" to "dòng tiền", "资产负债表" to "bảng cân đối kế toán",
            "利润表" to "báo cáo kết quả kinh doanh", "审计" to "kiểm toán", "外汇" to "ngoại hối",
            "信用卡" to "thẻ tín dụng", "结算" to "quyết toán",
        ),
        Domain("custom", "Tùy chỉnh", "", emptyMap()),
    )
}
