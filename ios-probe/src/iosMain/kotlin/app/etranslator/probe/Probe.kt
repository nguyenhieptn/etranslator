@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.etranslator.probe

import kotlin.concurrent.AtomicInt
import kotlin.concurrent.AtomicLong
import kotlin.concurrent.Volatile
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import platform.AVFAudio.AVAudioApplication
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataUsingEncoding
import platform.Foundation.closeFile
import platform.Foundation.fileHandleForWritingAtPath
import platform.Foundation.seekToEndOfFile
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeData
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIDevice
import platform.UIKit.UIPasteboard

fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

const val DEFAULT_URL = "wss://dashscope-intl.aliyuncs.com/api-ws/v1/realtime?model=qwen3.8-livetranslate-flash-realtime"

data class Item(val id: String, val text: String)

data class UiState(
    val hasKey: Boolean,
    val url: String,
    val active: Route? = null,
    val link: String = "chưa chạy",
    val route: String = "",
    val bluetooth: String? = null,
    val mic: Float = 0f,
    val out: Float = 0f,
    val sources: List<Item> = emptyList(),
    val translations: List<Item> = emptyList(),
    val cost: String = "",
    val error: String? = null,
    val log: List<String> = emptyList(),
)

/**
 * Điều khiển app thử: mở âm thanh theo chiều, nối Qwen, đếm số liệu mỗi 10 s (có chạy được khi khóa màn hình không),
 * ghi nhật ký vào Documents/probe.log. Nhật ký KHÔNG chứa câu nói, bản dịch hay key; chữ chỉ hiện trên màn hình.
 */
class Probe {
    private val scope = MainScope()
    private val prefs = NSUserDefaults.standardUserDefaults
    private val _state = MutableStateFlow(
        UiState(hasKey = KeyStore.load() != null, url = prefs.stringForKey(URL_KEY) ?: DEFAULT_URL),
    )
    val state: StateFlow<UiState> = _state

    private val lines = Channel<String>(Channel.UNLIMITED)
    private val audio = AudioIO(::log)
    private val lock = Mutex()
    @Volatile private var link: QwenLink? = null
    @Volatile private var micLevel = 0f
    @Volatile private var outLevel = 0f
    private val captured = AtomicInt(0)
    private val echoDropped = AtomicInt(0)
    private val audioChunks = AtomicInt(0)
    private val audioMs = AtomicLong(0L)

    private val listener = object : QwenLink.Listener {
        override fun onLink(text: String) = _state.update { it.copy(link = text) }

        override fun onText(itemId: String, source: Boolean, text: String, final: Boolean) = _state.update { st ->
            val list = if (source) st.sources else st.translations
            val i = list.indexOfLast { it.id == itemId }
            val next = if (i < 0) {
                (list + Item(itemId, text)).takeLast(4)
            } else {
                list.toMutableList().also { it[i] = Item(itemId, if (final) text else it[i].text + text) }
            }
            if (source) st.copy(sources = next) else st.copy(translations = next)
        }

        override fun onAudio(pcm: ByteArray) {
            audioChunks.incrementAndGet()
            audioMs.addAndGet(pcm.size / 48L) // 24 kHz PCM16: 48 byte = 1 ms
            audio.play(pcm)
        }

        override fun onUsage(inAudio: Long, outAudio: Long, outText: Long) {
            val usd = inAudio * 7.5e-6 + outAudio * 30e-6 + outText * 20e-6
            val cents = (usd * 10000).toLong()
            val text = "token: vào $inAudio, ra $outAudio, chữ $outText ≈ ${cents / 10000}.${(cents % 10000).toString().padStart(4, '0')} USD"
            _state.update { it.copy(cost = text) }
        }

        override fun onError(text: String) = fail(text)
    }

    init {
        scope.launch {
            for (l in lines) {
                LogFile.append(l)
                _state.update { it.copy(log = (it.log + l).takeLast(60)) }
            }
        }
        audio.onMic = { pcm, level ->
            micLevel = level
            captured.incrementAndGet()
            val l = link
            if (l != null) {
                if (audio.active == Route.SPEAK && audio.isPlaying) echoDropped.incrementAndGet() else l.sendAudio(pcm)
            }
        }
        audio.onOutLevel = { outLevel = maxOf(outLevel, it) }
        scope.launch {
            var tick = 0
            while (true) {
                delay(100)
                tick++
                val active = _state.value.active
                _state.update {
                    it.copy(
                        mic = if (active != null) micLevel else 0f,
                        out = outLevel,
                        route = if (active != null && tick % 10 == 0) audio.routeInfo(names = true) else it.route,
                        bluetooth = if (tick % 10 == 0) audio.bluetooth() else it.bluetooth,
                    )
                }
                outLevel *= 0.7f
                if (active != null && tick % 100 == 0) stats()
            }
        }
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ ->
            log("app -> background")
        }
        center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ ->
            log("app -> foreground")
            importKeyFile()
        }
        val dev = UIDevice.currentDevice
        log("probe launched · ${dev.systemName} ${dev.systemVersion} · ${dev.model} · key ${if (_state.value.hasKey) "yes" else "no"}")
        importKeyFile()
        // Để tự thử không cần chạm màn hình: devicectl/simctl mở app với PROBE_AUTOSTART=LISTEN|SPEAK|BOSE_TEST.
        val env = NSProcessInfo.processInfo.environment
        (env["PROBE_URL"] as? String)?.let { u -> _state.update { it.copy(url = u) } } // server giả khi thử (không lưu)
        val auto = env["PROBE_AUTOSTART"] as? String
        Route.entries.firstOrNull { it.name == auto }?.let { toggle(it) }
    }

    /** Lỗi hiện trên màn hình, ghi cả vào nhật ký (chuỗi của app hoặc của server, không chứa câu nói hay key). */
    private fun fail(msg: String) {
        log("error shown: $msg")
        _state.update { it.copy(error = msg) }
    }

    fun log(msg: String) {
        lines.trySend("${LogFile.stamp()} $msg")
    }

    fun saveKey(key: String, url: String) {
        val u = url.trim().ifEmpty { DEFAULT_URL }
        prefs.setObject(u, forKey = URL_KEY)
        val ok = KeyStore.save(key)
        log(if (ok) "key saved to Keychain" else "key save FAILED")
        _state.update { it.copy(hasKey = ok, url = u, error = if (ok) null else "Không lưu được key vào Keychain") }
    }

    /** Lấy key từ bộ nhớ tạm của iPhone (iOS hỏi "Cho phép dán"). Không hiện và không ghi nội dung. */
    fun pasteKey(url: String) {
        val text = UIPasteboard.generalPasteboard.string?.trim().orEmpty()
        if (!looksLikeKey(text)) {
            fail("Bộ nhớ tạm không có key dạng sk-… (copy key trước rồi bấm lại)")
            return
        }
        saveKey(text, url)
    }

    /** Key chép từ Mac bằng `ios-probe/run.sh key` vào Documents/import-key.txt: lưu vào Keychain rồi xóa file. */
    private fun importKeyFile() {
        val fm = NSFileManager.defaultManager
        val path = "${LogFile.dir}/import-key.txt"
        if (!fm.fileExistsAtPath(path)) return
        val text = NSString.stringWithContentsOfFile(path, encoding = NSUTF8StringEncoding, error = null)?.trim().orEmpty()
        fm.removeItemAtPath(path, error = null)
        if (looksLikeKey(text)) saveKey(text, _state.value.url) else log("import-key.txt: not a key, deleted")
    }

    private fun looksLikeKey(t: String) = t.startsWith("sk-") && t.length >= 20 && t.none { it.isWhitespace() }

    fun clearKey() {
        KeyStore.delete()
        log("key deleted")
        _state.update { it.copy(hasKey = false) }
    }

    fun toggle(r: Route) {
        scope.launch {
            lock.withLock {
                val was = _state.value.active
                stopLocked()
                if (was != r) startLocked(r)
            }
        }
    }

    private suspend fun startLocked(r: Route) {
        val target = r.target
        val key = if (target != null) KeyStore.load() else null
        log("toggle ${r.name} · bluetooth ${audio.bluetooth() ?: "none"}")
        if (target != null && key == null) {
            fail("Không đọc được API key (${KeyStore.lastProblem})")
            return
        }
        if (!micPermission()) {
            fail("Chưa cho phép micro: Cài đặt > expanda Probe > Micro")
            return
        }
        if (!audio.start(r)) {
            fail("Không mở được âm thanh (xem nhật ký)")
            return
        }
        _state.update {
            it.copy(active = r, error = null, cost = "", sources = emptyList(), translations = emptyList(),
                link = if (target == null) "không nối Qwen" else "đang nối")
        }
        log("start ${r.name}")
        if (target != null && key != null) {
            link = QwenLink(scope, ::log, listener).also { it.start(_state.value.url, key, target) }
        }
    }

    private suspend fun stopLocked() {
        val r = _state.value.active ?: return
        stats()
        val l = link
        link = null
        l?.stop()
        audio.stop()
        log("stop ${r.name}")
        _state.update { it.copy(active = null, link = "đã dừng", mic = 0f, out = 0f) }
    }

    private fun stats() {
        val app = when (UIApplication.sharedApplication.applicationState) {
            UIApplicationState.UIApplicationStateActive -> "active"
            UIApplicationState.UIApplicationStateBackground -> "background"
            else -> "inactive"
        }
        val l = link
        log(
            "stats: app=$app captured=${captured.getAndSet(0)} sent=${l?.sent?.getAndSet(0) ?: 0} " +
                "notReady=${l?.notReady?.getAndSet(0) ?: 0} echoDropped=${echoDropped.getAndSet(0)} " +
                "audioIn=${audioChunks.getAndSet(0)} played=${audioMs.getAndSet(0)} ms · ${audio.routeInfo(names = false)}",
        )
    }

    private suspend fun micPermission(): Boolean = suspendCoroutine { c ->
        AVAudioApplication.requestRecordPermissionWithCompletionHandler { ok -> c.resume(ok) }
    }

    private companion object {
        const val URL_KEY = "url"
    }
}

/** Nhật ký Documents/probe.log (đầy 1 MB đổi thành probe.1.log). Lấy về Mac: xem ios-probe/README. */
object LogFile {
    private val formatter = NSDateFormatter().apply { dateFormat = "yyyy-MM-dd HH:mm:ss.SSS" }
    val dir: String by lazy {
        val url = NSFileManager.defaultManager.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask).first() as NSURL
        url.path!!
    }

    fun stamp(): String = formatter.stringFromDate(NSDate())

    fun append(line: String) {
        val fm = NSFileManager.defaultManager
        val path = "$dir/probe.log"
        if (!fm.fileExistsAtPath(path)) fm.createFileAtPath(path, contents = null, attributes = null)
        val h = NSFileHandle.fileHandleForWritingAtPath(path) ?: return
        val size = h.seekToEndOfFile()
        val data = ("$line\n" as NSString).dataUsingEncoding(NSUTF8StringEncoding)
        if (data != null) h.writeData(data)
        h.closeFile()
        if (size > 1_000_000u) {
            val old = "$dir/probe.1.log"
            fm.removeItemAtPath(old, error = null)
            fm.moveItemAtPath(path, toPath = old, error = null)
        }
    }
}
