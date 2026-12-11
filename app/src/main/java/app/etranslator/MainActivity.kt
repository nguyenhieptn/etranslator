package app.etranslator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.etranslator.account.googleIdToken
import app.etranslator.data.SettingsStore
import app.etranslator.ui.AuthScreen
import app.etranslator.ui.ExpandaTheme
import app.etranslator.ui.MainScreen
import app.etranslator.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val engine = (application as App).engine
        val account = (application as App).account
        setContent {
            val context = LocalContext.current
            // Màu thương hiệu expanda; sáng/tối theo hệ thống (enableEdgeToEdge cũng đổi màu icon thanh trạng thái theo đó).
            ExpandaTheme {
                val store = remember { SettingsStore(context) }
                var showSettings by rememberSaveable { mutableStateOf(false) }
                val session by account.session.collectAsState()
                // Đăng xuất (hoặc máy chủ thu hồi token) giữa chừng: dừng dịch.
                LaunchedEffect(session == null) { if (session == null) engine.stop() }
                if (session == null) {
                    AuthScreen(account, googleIdToken = { googleIdToken(context) })
                } else if (showSettings) {
                    BackHandler { showSettings = false }
                    SettingsScreen(store, account, onClose = { showSettings = false })
                } else {
                    MainScreen(engine, store, onOpenSettings = { showSettings = true })
                }
            }
        }
    }
}
