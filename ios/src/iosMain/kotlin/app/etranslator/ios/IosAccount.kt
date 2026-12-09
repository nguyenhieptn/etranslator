package app.etranslator.ios

import app.etranslator.account.AccountApi
import app.etranslator.account.ApiError
import app.etranslator.account.Billing
import app.etranslator.account.KtorCall
import app.etranslator.account.QwenKey
import app.etranslator.account.Session
import app.etranslator.platform.Log
import app.etranslator.qwen.AuthFailure
import app.etranslator.qwen.QwenAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIDevice

/**
 * Tài khoản expanda trên iPhone (cùng máy chủ với Android): token thiết bị trong Keychain, email/tên trong
 * NSUserDefaults, key tạm Qwen chỉ trong bộ nhớ. Không lưu mật khẩu.
 * TODO(bước 1): gộp với account/Account.kt của Android vào shared (cần lớp lưu trữ chung).
 */
class IosAccount(private val api: AccountApi = AccountApi(KtorCall())) {
    private val prefs = NSUserDefaults.standardUserDefaults
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _session = MutableStateFlow(load())
    val session: StateFlow<Session?> = _session.asStateFlow()
    private val _balance = MutableStateFlow<Double?>(null)
    /** Số dư (giây) theo lần trả lời gần nhất của máy chủ; null = chưa biết. */
    val balance: StateFlow<Double?> = _balance.asStateFlow()

    private val device = "Apple ${UIDevice.currentDevice.model} iOS ${UIDevice.currentDevice.systemVersion}".take(80)
    private val keyLock = Mutex()
    private var key: QwenKey? = null
    /** Báo cáo mức dùng chưa gửi được (theo session_id; số cộng dồn nên bản mới thay bản cũ). Chỉ trong bộ nhớ. */
    private val pendingUsage = LinkedHashMap<String, JsonObject>()
    private val usageLock = Mutex()

    private fun load(): Session? {
        val token = Keychain.load() ?: return null
        return Session(token, prefs.stringForKey("email").orEmpty(), prefs.stringForKey("username"))
    }

    private fun save(s: Session) {
        Keychain.save(s.token)
        prefs.setObject(s.email, forKey = "email")
        prefs.setObject(s.username, forKey = "username")
        key = null
        _session.value = s
        Log.log("account", "signed in")
    }

    private fun clear(reason: String) {
        Keychain.delete()
        prefs.removeObjectForKey("email")
        prefs.removeObjectForKey("username")
        key = null
        _session.value = null
        _balance.value = null
        Log.log("account", "signed out: $reason")
    }

    suspend fun register(username: String, email: String, password: String) = api.register(username, email, password)
    suspend fun sendCode(email: String) = api.sendCode(email)
    suspend fun verify(email: String, code: String) = save(api.verify(email, code, device))
    suspend fun login(login: String, password: String) = save(api.login(login, password, device))
    suspend fun google(idToken: String) = save(api.google(idToken, device))

    suspend fun logout() {
        val s = _session.value ?: return
        runCatching { api.logout(s.token) }
        clear("logout")
    }

    suspend fun billing(): Billing {
        val s = _session.value ?: throw ApiError("unauthorized", 401)
        return try {
            api.billing(s.token).also { _balance.value = it.balanceSeconds }
        } catch (e: ApiError) {
            if (e.status == 401) clear("token rejected")
            throw e
        }
    }

    /** Key tạm cho MỘT lần nối Qwen; dùng lại key còn hạn trên 20 s (Alibaba chỉ kiểm tra hạn lúc mở kết nối). */
    suspend fun qwenAuth(): QwenAuth = keyLock.withLock {
        val s = _session.value ?: throw AuthFailure(Texts.NOT_SIGNED_IN, fatal = true)
        val now = nowMs() / 1000
        val k = key?.takeIf { it.expiresAt - now > 20 } ?: try {
            api.qwenKey(s.token).let { (k, bal) -> key = k; if (bal != null) _balance.value = bal; k }
        } catch (e: ApiError) {
            Log.log("account", "qwen key failed: ${e.message}")
            when (e.status) {
                401 -> { clear("token rejected"); throw AuthFailure(Texts.NOT_SIGNED_IN, fatal = true) }
                402 -> { _balance.value = 0.0; throw AuthFailure(Texts.error(e), fatal = true) }
                403 -> throw AuthFailure(Texts.error(e), fatal = true)
                0 -> throw IllegalStateException("expanda server unreachable")
                else -> throw AuthFailure(Texts.error(e), fatal = false)
            }
        }
        val sep = if ('?' in k.url) "&" else "?"
        QwenAuth("${k.url}${sep}model=${k.model}", k.token)
    }

    /** Báo mức dùng (số cộng dồn của một phiên); gửi không được thì giữ lại cho lần sau. */
    fun reportUsage(report: JsonObject) {
        val s = _session.value ?: return
        scope.launch {
            usageLock.withLock {
                val sid = report["session_id"].toString()
                pendingUsage.remove(sid)
                pendingUsage[sid] = report
                val it = pendingUsage.entries.iterator()
                while (it.hasNext()) {
                    val e = it.next()
                    try {
                        api.usage(s.token, e.value)?.let { b -> _balance.value = b }
                    } catch (err: ApiError) {
                        if (err.status == 0 || err.status >= 500 || err.status == 401) break
                        Log.log("account", "usage report rejected: ${err.message}")
                    }
                    it.remove()
                }
            }
        }
    }
}
