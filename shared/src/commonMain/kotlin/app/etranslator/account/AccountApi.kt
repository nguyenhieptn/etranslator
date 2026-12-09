package app.etranslator.account

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Máy chủ tài khoản + cấp key tạm (server/ trong repo, docs/architecture/token-server.md). */
const val SERVER_URL = "https://expanda.expsolution.io"

/** Đã đăng nhập: token của thiết bị này do máy chủ expanda cấp. */
data class Session(val token: String, val email: String, val username: String?)

/** Key tạm Qwen (st-...) và nơi dùng nó. [expiresAt]: giây UNIX. */
data class QwenKey(val token: String, val expiresAt: Long, val url: String, val model: String)

/** Gói nạp đang bán (USD): khách trả [priceUsd], ví nhận [creditUsd] (có thưởng); [minutes] ≈ số phút dịch được. */
data class Pack(val id: String, val minutes: Int, val priceUsd: Double, val creditUsd: Double, val playProductId: String = id)

/** Đơn nạp (chuyển khoản). [status]: pending | paid | cancelled. Thời gian: giây UNIX. */
data class Order(val code: String, val amountUsd: Double, val creditUsd: Double, val status: String, val createdAt: Long)

/**
 * Một dòng lịch sử ví: [kind] trial | purchase | grant | adjust | refund | usage; [creditUsd] âm = bị trừ.
 * Dòng usage gộp MỘT ngày: [ref] = ngày (yyyy-MM-dd), [count] = số lần dịch, [seconds] = tổng giây (âm).
 */
data class LedgerItem(val kind: String, val at: Long, val seconds: Double, val creditUsd: Double, val ref: String?, val count: Int)

/** Ví: [balanceUsd] số dư, [pricePerMin] USD mỗi phút âm thanh, [balanceSeconds] = số dư quy ra giây. */
data class Billing(
    val balanceUsd: Double,
    val balanceSeconds: Double,
    val pricePerMin: Double,
    val trialUsd: Double,
    val packs: List<Pack>,
    val orders: List<Order>,
    val ledger: List<LedgerItem>,
    val transferEnabled: Boolean,
    /** Chuyển khoản được máy chủ tự xác nhận (SePay): app chờ và báo ngay khi tiền về. */
    val transferAuto: Boolean = false,
    /** Máy chủ kiểm được giao dịch Google Play; [accountTag] gửi kèm lần mua (obfuscatedAccountId). */
    val playEnabled: Boolean = false,
    val accountTag: String? = null,
)

/** Thông tin chuyển khoản của một đơn vừa tạo; [qrUrl] là ảnh VietQR. */
data class Transfer(
    /** [amountVnd]: số VND phải chuyển khoản, quy từ [amountUsd] theo tỷ giá [usdVnd] của máy chủ. */
    val code: String, val creditUsd: Double, val amountUsd: Double, val amountVnd: Long, val usdVnd: Double,
    val bankName: String, val bankAccount: String, val bankHolder: String, val qrUrl: String,
)

/**
 * Lỗi máy chủ trả về: [code] là mã lỗi ổn định (vd. "invalid_credentials"), [status] mã HTTP (0 = không tới được máy chủ).
 * [retryAfter]: số giây phải chờ (gửi lại mã, tài khoản tạm khóa). [email]: email cần xác minh (khi "email_not_verified").
 */
class ApiError(val code: String, val status: Int, val retryAfter: Int? = null, val email: String? = null) :
    Exception("$code (HTTP $status)")

/**
 * Một lời gọi HTTP của nền tảng (OkHttp trên Android, Ktor Darwin trên iOS). [body] null = GET, khác null = POST JSON.
 * Trả (mã HTTP, nội dung); lỗi mạng thì ném [HttpUnreachable].
 */
fun interface HttpCall {
    suspend fun call(url: String, headers: Map<String, String>, body: String?): Pair<Int, ByteArray>
}

class HttpUnreachable(message: String) : Exception(message)

class AccountApi(private val http: HttpCall, private val base: String = SERVER_URL) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun register(username: String, email: String, password: String) {
        post("/v1/auth/register", body = buildJsonObject {
            put("username", username); put("email", email); put("password", password)
        })
    }

    suspend fun sendCode(email: String) {
        post("/v1/auth/start", body = buildJsonObject { put("email", email) })
    }

    suspend fun verify(email: String, code: String, device: String): Session =
        session(post("/v1/auth/verify", body = buildJsonObject { put("email", email); put("code", code); put("device", device) }))

    suspend fun login(login: String, password: String, device: String): Session =
        session(post("/v1/auth/login", body = buildJsonObject {
            put("login", login); put("password", password); put("device", device)
        }))

    suspend fun reset(email: String, code: String, password: String, device: String): Session =
        session(post("/v1/auth/reset", body = buildJsonObject {
            put("email", email); put("code", code); put("password", password); put("device", device)
        }))

    /** Đăng nhập/đăng ký bằng Google: [idToken] là ID token Google cấp cho client của expanda. */
    suspend fun google(idToken: String, device: String): Session =
        session(post("/v1/auth/google", body = buildJsonObject { put("id_token", idToken); put("device", device) }))

    suspend fun logout(token: String) {
        post("/v1/auth/logout", token)
    }

    suspend fun deleteAccount(token: String, password: String) {
        post("/v1/account/delete", token, buildJsonObject { put("password", password) })
    }

    suspend fun qwenKey(token: String): Pair<QwenKey, Double?> {
        val o = post("/v1/qwen/token", token)
        return QwenKey(o.str("token")!!, o.long("expires_at")!!, o.str("url")!!, o.str("model")!!) to o.double("balance_seconds")
    }

    /** Gửi số liệu CỘNG DỒN của một phiên; trả số dư mới (giây). */
    suspend fun usage(token: String, report: JsonObject): Double? = post("/v1/usage", token, report).double("balance_seconds")

    suspend fun billing(token: String): Billing {
        val o = request("/v1/billing", token, null)
        fun arr(k: String) = (o[k] as? JsonArray).orEmpty().map { it.jsonObject }
        return Billing(
            balanceUsd = o.double("balance_usd") ?: 0.0,
            balanceSeconds = o.double("balance_seconds") ?: 0.0,
            pricePerMin = o.double("price_per_min") ?: 0.0,
            trialUsd = o.double("trial_usd") ?: 0.0,
            packs = arr("packs").map {
                val price = it.double("price_usd") ?: 0.0
                val id = it.str("id")!!
                Pack(id, it.int("minutes") ?: 0, price, it.double("credit_usd") ?: price, it.str("play_product_id") ?: id)
            },
            orders = arr("orders").map {
                Order(it.str("code")!!, it.double("amount_usd") ?: 0.0, it.double("credit_usd") ?: 0.0, it.str("status")!!, it.long("created_at") ?: 0)
            },
            ledger = arr("ledger").map {
                LedgerItem(it.str("kind")!!, it.long("at") ?: 0, it.double("seconds") ?: 0.0, it.double("credit_usd") ?: 0.0,
                    it.str("ref"), it.int("count") ?: 1)
            },
            transferEnabled = o["transfer_enabled"]?.jsonPrimitive?.booleanOrNull == true,
            transferAuto = o["transfer_auto"]?.jsonPrimitive?.booleanOrNull == true,
            playEnabled = o["play_enabled"]?.jsonPrimitive?.booleanOrNull == true,
            accountTag = o.str("account_tag"),
        )
    }

    suspend fun createOrder(token: String, packId: String): Transfer {
        val o = post("/v1/billing/orders", token, buildJsonObject { put("pack_id", packId) })
        return Transfer(
            o.str("code")!!, o.double("credit_usd") ?: 0.0, o.double("amount_usd") ?: 0.0, o.long("amount_vnd")!!, o.double("usd_vnd") ?: 0.0,
            o.str("bank_name").orEmpty(), o.str("bank_account").orEmpty(), o.str("bank_holder").orEmpty(), o.str("qr_url")!!,
        )
    }

    /** Gửi giao dịch Google Play cho máy chủ kiểm và nạp ví (gửi lại cùng token không nạp hai lần); trả số dư USD. */
    suspend fun playPurchase(token: String, productId: String, purchaseToken: String): Double? =
        post("/v1/billing/play", token, buildJsonObject { put("product_id", productId); put("purchase_token", purchaseToken) })
            .double("balance_usd")

    /** Tải ảnh (mã QR); lỗi thì null. */
    suspend fun bytes(url: String): ByteArray? =
        runCatching { http.call(url, emptyMap(), null).takeIf { it.first in 200..299 }?.second }.getOrNull()

    private fun session(o: JsonObject) = Session(o.str("access_token")!!, o.str("email")!!, o.str("username"))

    private suspend fun post(path: String, token: String? = null, body: JsonObject = JsonObject(emptyMap())): JsonObject =
        request(path, token, body)

    /** [body] null = GET. */
    private suspend fun request(path: String, token: String?, body: JsonObject?): JsonObject {
        val headers = if (token != null) mapOf("Authorization" to "Bearer $token") else emptyMap()
        val (code, bytes) = try {
            http.call(base + path, headers, body?.toString())
        } catch (e: HttpUnreachable) {
            throw ApiError("network", 0)
        }
        val o = runCatching { json.parseToJsonElement(bytes.decodeToString()).jsonObject }.getOrNull()
        if (code !in 200..299 || o == null) {
            throw ApiError(o?.str("error") ?: "http_$code", code, o?.int("retry_after"), o?.str("email"))
        }
        return o
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonElement)?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
    private fun JsonObject.long(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.longOrNull }.getOrNull() }
    private fun JsonObject.double(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }
    private fun JsonObject.int(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
}
