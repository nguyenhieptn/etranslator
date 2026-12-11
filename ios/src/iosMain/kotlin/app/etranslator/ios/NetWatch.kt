@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.etranslator.ios

import app.etranslator.platform.Log
import platform.Network.nw_interface_type_cellular
import platform.Network.nw_interface_type_wifi
import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_cancel
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_monitor_t
import platform.Network.nw_path_status_satisfied
import platform.Network.nw_path_uses_interface_type
import platform.darwin.dispatch_get_main_queue

/**
 * Theo dõi mạng trong lúc dịch (như ConnectivityManager callback của Android): ghi nhật ký để đối chiếu với các lần rớt
 * kết nối, và khi có mạng lại (hoặc đổi mạng, vd. Wi-Fi -> di động) thì gọi [onBack] để các phiên nối lại ngay
 * (`QwenSession.kick`) thay vì chờ hết thời gian lùi (tới 30 s).
 */
class NetWatch(private val onBack: () -> Unit) {
    private var monitor: nw_path_monitor_t = null

    fun start() {
        if (monitor != null) return
        val m = nw_path_monitor_create()
        var last: String? = null
        nw_path_monitor_set_update_handler(m) { path ->
            val ok = nw_path_get_status(path) == nw_path_status_satisfied
            val now = when {
                !ok -> "none"
                nw_path_uses_interface_type(path, nw_interface_type_wifi) -> "wifi"
                nw_path_uses_interface_type(path, nw_interface_type_cellular) -> "cellular"
                else -> "other"
            }
            if (now == last) return@nw_path_monitor_set_update_handler
            val first = last == null
            last = now
            Log.log("net", now)
            // Lần gọi đầu chỉ báo mạng hiện có lúc đăng ký, không phải "mạng vừa có lại".
            if (!first && ok) onBack()
        }
        nw_path_monitor_set_queue(m, dispatch_get_main_queue())
        nw_path_monitor_start(m)
        monitor = m
    }

    fun stop() {
        monitor?.let { nw_path_monitor_cancel(it) }
        monitor = null
    }
}
