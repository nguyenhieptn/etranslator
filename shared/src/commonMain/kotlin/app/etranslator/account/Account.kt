@file:OptIn(ExperimentalTime::class)

package app.etranslator.account

import app.etranslator.data.KeyValue
import app.etranslator.platform.Lock
import app.etranslator.platform.Log
import app.etranslator.platform.locked
import app.etranslator.qwen.AuthFailure
import app.etranslator.qwen.QwenAuth
import app.etranslator.text.S
import app.etranslator.text.UiText
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** Nơi cất token thiết bị: mã hóa bằng Android Keystore, hoặc Keychain trên iOS. */
interface SecretStore {
    fun load(): String?
    fun save(secret: String)
    fun delete()
}

/**
 * Tài khoản expanda trên máy này: token thiết bị ([SecretStore]: Android Keystore / Keychain), key tạm Qwen (chỉ trong bộ nhớ),
 * và hàng đợi báo mức dùng (gửi lại được khi mất mạng). Không lưu mật khẩu.
 */
class Account(
    private val api: AccountApi,
    private val kv: KeyValue,
    private val token: SecretStore,
    /** Tên máy hiện trong trang quản trị, vd. "samsung SM-S938B". */
    private val device: String,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _session = MutableStateFlow(load())
    /** null = chưa đăng nhập. */
    val session = _session.asStateFlow()

    private val _balance = MutableStateFlow<Double?>(null)
    /** Số dư phút (giây) theo lần trả lời gần nhất của máy chủ; null = chưa biết. */
    val balance = _balance.asStateFlow()
    private val flushLock = Mutex()
    private val queueLock = Lock()

    private val keyLock = Mutex()
    @Volatile private var key: QwenKey? = null

    private fun load(): Session? {
        val t = token.load() ?: return null
        return Session(t, kv.string("email").orEmpty(), kv.string("username"))
    }

    private fun save(s: Session) {
        token.save(s.token)
        kv.put("email", s.email)
        kv.put("username", s.username)
        key = null
        _session.value = s
        Log.log("account", "signed in")
        flushUsage()
    }

    /** Xóa phiên trên máy (không gọi máy chủ). */
    private fun clear(reason: String) {
        token.delete()
        listOf("email", "username", "usage_queue").forEach { kv.put(it, null) }
        key = null
        _session.value = null
        _balance.value = null
        Log.log("account", "signed out: $reason")
    }

    // --- đăng ký / đăng nhập: lỗi ném ApiError để màn hình hiện thông báo ---
    suspend fun register(username: String, email: String, password: String) = api.register(username, email, password)
    suspend fun sendCode(email: String) = api.sendCode(email)
    suspend fun verify(email: String, code: String) = save(api.verify(email, code, device))
    suspend fun login(login: String, password: String) = save(api.login(login, password, device))
    suspend fun google(idToken: String) = save(api.google(idToken, device))
    suspend fun reset(email: String, code: String, password: String) = save(api.reset(email, code, password, device))

    suspend fun logout() {
        val s = _session.value ?: return
        runCatching { api.logout(s.token) } // không tới được máy chủ thì vẫn đăng xuất trên máy
        clear("logout")
    }

    suspend fun deleteAccount(password: String) {
        val s = _session.value ?: return
        api.deleteAccount(s.token, password)
        clear("account deleted")
    }

    /**
     * Key tạm cho MỘT lần nối Qwen. Dùng lại key còn hạn trên [REUSE_MARGIN_S] giây (Alibaba chỉ kiểm tra hạn lúc mở
     * kết nối), để nối lại khi rớt mạng không phải gọi máy chủ mỗi lần.
     */
    suspend fun qwenAuth(): QwenAuth = keyLock.withLock {
        val s = _session.value ?: throw AuthFailure(UiText.get(S.err_not_signed_in), fatal = true)
        val now = Clock.System.now().epochSeconds
        val k = key?.takeIf { it.expiresAt - now > REUSE_MARGIN_S } ?: try {
            api.qwenKey(s.token).let { (k, bal) -> key = k; if (bal != null) _balance.value = bal; k }
        } catch (e: ApiError) {
            Log.log("account", "qwen key failed: ${e.message}")
            when (e.status) {
                401 -> { clear("token rejected"); throw AuthFailure(UiText.get(S.err_not_signed_in), fatal = true) }
                402 -> { _balance.value = 0.0; throw AuthFailure(e.text(), fatal = true) } // hết phút
                403 -> throw AuthFailure(e.text(), fatal = true) // tài khoản bị khóa
                0 -> throw IllegalStateException("expanda server unreachable") // mất mạng: thử lại theo Backoff, không báo lỗi
                else -> throw AuthFailure(e.text(), fatal = false)
            }
        }
        val sep = if ('?' in k.url) "&" else "?"
        QwenAuth("${k.url}${sep}model=${k.model}", k.token)
    }

    // --- gói phút ------------------------------------------------------------
    suspend fun billing(): Billing {
        val s = _session.value ?: throw ApiError("unauthorized", 401)
        return guard { api.billing(s.token) }.also { _balance.value = it.balanceSeconds }
    }

    suspend fun createOrder(packId: String): Transfer {
        val s = _session.value ?: throw ApiError("unauthorized", 401)
        return guard { api.createOrder(s.token, packId) }
    }

    suspend fun qrImage(url: String): ByteArray? = api.bytes(url)

    /** Giao dịch Google Play vừa trả: máy chủ kiểm với Google, nạp ví, consume. */
    suspend fun playPurchase(productId: String, purchaseToken: String): Double? {
        val s = _session.value ?: throw ApiError("unauthorized", 401)
        return guard { api.playPurchase(s.token, productId, purchaseToken) }
    }

    /** Máy chủ không nhận token nữa (bị thu hồi): đăng xuất trên máy. */
    private suspend fun <T> guard(block: suspend () -> T): T = try {
        block()
    } catch (e: ApiError) {
        if (e.status == 401) clear("token rejected")
        throw e
    }

    // --- báo mức dùng -------------------------------------------------------
    /** Thêm một bản ghi mức dùng vào hàng đợi rồi gửi; gửi không được thì để lần sau. */
    fun reportUsage(report: JsonObject) {
        queueLock.locked {
            // Báo cáo là số CỘNG DỒN của phiên: bản mới thay bản cũ cùng session_id còn chờ gửi.
            val sid = report["session_id"]
            val q = queue().filterNot { it["session_id"] == sid }.toMutableList().apply { add(report) }.takeLast(MAX_QUEUE)
            kv.put("usage_queue", JsonArray(q).toString())
        }
        flushUsage()
    }

    private fun queue(): List<JsonObject> = kv.string("usage_queue")?.let {
        runCatching { Json.parseToJsonElement(it).jsonArray.map { e -> e.jsonObject } }.getOrNull()
    } ?: emptyList()

    private fun flushUsage() {
        val s = _session.value ?: return
        scope.launch {
            flushLock.withLock {
                val items = queueLock.locked { queue() }
                var done = 0
                for (r in items) {
                    try {
                        api.usage(s.token, r)?.let { _balance.value = it }
                    } catch (e: ApiError) {
                        // Mất mạng / máy chủ lỗi: để lần sau. Bản ghi bị từ chối (4xx): bỏ, không gửi mãi.
                        if (e.status == 0 || e.status >= 500 || e.status == 401) break
                        Log.log("account", "usage report rejected: ${e.message}")
                    }
                    done++
                }
                if (done > 0) queueLock.locked {
                    // Chỉ bỏ những bản đã gửi; bản mới thêm trong lúc gửi vẫn còn.
                    val sentIds = items.take(done).toSet()
                    val rest = queue().filterNot { it in sentIds }
                    kv.put("usage_queue", JsonArray(rest).toString())
                }
            }
        }
    }

    companion object {
        private const val REUSE_MARGIN_S = 20
        private const val MAX_QUEUE = 200
    }
}
