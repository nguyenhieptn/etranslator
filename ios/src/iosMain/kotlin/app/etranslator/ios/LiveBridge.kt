package app.etranslator.ios

import app.etranslator.Direction
import app.etranslator.data.SettingsStore
import app.etranslator.data.langName
import app.etranslator.qwen.Link
import app.etranslator.text.S
import app.etranslator.text.UiText
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Live Activity (màn hình khóa, Dynamic Island) chỉ viết được bằng Swift: ios/iosApp/LiveActivity.swift cài đặt interface này. */
interface LiveStatus {
    /** Bắt đầu hoặc cập nhật. [link]: "ready", "connecting", "lost". */
    fun show(title: String, status: String, link: String, stopLabel: String)
    fun end()
}

/** Tương đương thanh thông báo của Android: chiều đang dịch + tình trạng kết nối + nút Dừng, đi theo trạng thái engine. */
object LiveBridge {
    /** Swift gắn vào lúc app khởi động. */
    var live: LiveStatus? = null
    private var engine: Engine? = null

    /** Nút Dừng trên màn hình khóa. */
    fun stop() {
        engine?.end()
    }

    internal fun follow(e: Engine, store: SettingsStore) {
        engine = e
        MainScope().launch {
            e.state.map { st -> st.active?.let { it to st.links[it] } }.distinctUntilChanged().collect { now ->
                if (now == null) {
                    live?.end()
                    return@collect
                }
                val (dir, link) = now
                val s = store.load()
                val lang = UiText.lang()
                val (from, to) = if (dir == Direction.ME) s.myLang to s.theirLang else s.theirLang to s.myLang
                val name = UiText.get(if (dir == Direction.ME) S.btn_speak_title else S.btn_listen_title)
                val (key, label) = when (link) {
                    Link.READY -> "ready" to S.link_ready
                    Link.RETRYING -> "lost" to S.link_retrying
                    else -> "connecting" to S.link_connecting
                }
                live?.show(
                    UiText.get(S.notif_dir, name, langName(lang, from), langName(lang, to)), UiText.get(label), key, UiText.get(S.action_stop),
                )
            }
        }
    }
}
