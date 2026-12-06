package app.etranslator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import app.etranslator.data.AppSettings
import app.etranslator.data.SettingsStore
import app.etranslator.data.langName
import app.etranslator.diag.EventLog
import app.etranslator.qwen.Link
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Foreground service (loại microphone) để app tiếp tục thu/dịch khi tắt màn hình hoặc chuyển sang app khác.
 * Trong lúc chạy luôn có thanh thông báo (chiều đang dịch, tình trạng kết nối, đồng hồ, nút Dừng).
 * Vuốt app khỏi danh sách đa nhiệm thì dừng dịch.
 */
class TranslatorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var startedAt = 0L
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // Kênh cũ ở mức "im lặng" (LOW) bị One UI gom xuống cuối, khó thấy: dùng kênh mới ở mức mặc định, không âm báo.
        notifications.deleteNotificationChannel(OLD_CHANNEL_ID)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = (application as App).engine
        if (intent?.action == ACTION_STOP) {
            EventLog.log("service", "stop pressed on the notification")
            engine.stop()
            shutdown()
            return START_NOT_STICKY
        }
        if (startedAt == 0L) startedAt = System.currentTimeMillis()
        startForeground(
            NOTIFICATION_ID, buildNotification(getString(R.string.notif_text)), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
        )
        engine.start(intent?.getStringExtra(EXTRA_DIRECTION)?.let(Direction::valueOf))
        if (!engine.state.value.running) {
            shutdown()
            return START_NOT_STICKY
        }
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "etranslator:translate")
                .apply { acquire(6 * 60 * 60 * 1000L) }
        }
        if (watcher == null) {
            EventLog.log("service", "started; notifications enabled=${notifications.areNotificationsEnabled()}")
            val settings = SettingsStore(this).load()
            watcher = scope.launch {
                // Thanh thông báo đi theo chiều đang dịch và tình trạng kết nối; dừng dịch thì tắt service.
                engine.state.map { if (it.running) describe(it, settings) else null }.distinctUntilChanged().collect { text ->
                    if (text == null) shutdown() else notifications.notify(NOTIFICATION_ID, buildNotification(text))
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Vuốt app khỏi danh sách đa nhiệm = tắt hẳn: không để micro chạy ngầm khi người dùng tưởng đã tắt. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        EventLog.log("service", "app swiped away: stopping")
        (application as App).engine.stop()
        shutdown()
        super.onTaskRemoved(rootIntent)
    }

    private fun shutdown() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        (application as App).engine.stop()
        super.onDestroy()
    }

    /** Dòng mô tả trên thanh thông báo, vd. "Nghe: Tiếng Trung → Tiếng Việt · mất kết nối, đang thử lại…". */
    private fun describe(state: UiState, s: AppSettings): String {
        val dir = state.active ?: return getString(R.string.state_paused)
        val label = getString(
            when {
                state.mode == Mode.LISTEN && dir == Direction.THEM -> R.string.btn_listen_title
                state.mode == Mode.LISTEN -> R.string.btn_speak_title
                dir == Direction.THEM -> R.string.turn_them
                else -> R.string.turn_me
            }
        )
        val (from, to) = if (dir == Direction.THEM) s.theirLang to s.myLang else s.myLang to s.theirLang
        val line = getString(R.string.notif_dir, label, langName(this, from), langName(this, to))
        return when (state.links[dir]) {
            Link.READY -> line
            Link.RETRYING -> getString(R.string.notif_with_status, line, getString(R.string.link_retrying))
            Link.CONNECTING, null -> getString(R.string.notif_with_status, line, getString(R.string.link_connecting))
        }
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TranslatorService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_expanda)
            .setColor(getColor(R.color.ink))
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            // Hiện ngay khi bắt đầu (mặc định Android có thể hoãn thông báo của foreground service tới 10 s).
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            // Đồng hồ đếm thời gian đã chạy.
            .setWhen(startedAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.action_stop), stop).build())
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "running"
        private const val OLD_CHANNEL_ID = "translating"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "app.etranslator.STOP"
        private const val EXTRA_DIRECTION = "direction"

        fun start(context: Context, initial: Direction?) {
            val intent = Intent(context, TranslatorService::class.java)
            if (initial != null) intent.putExtra(EXTRA_DIRECTION, initial.name)
            context.startForegroundService(intent)
        }
    }
}
