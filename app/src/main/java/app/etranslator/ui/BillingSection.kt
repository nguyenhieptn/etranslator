package app.etranslator.ui

import app.etranslator.text.S
import app.etranslator.text.text
import kotlinx.coroutines.delay
import app.etranslator.account.PlayStore
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import android.content.ContextWrapper
import android.app.Activity
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.etranslator.account.Account
import app.etranslator.account.ApiError
import app.etranslator.account.Billing
import app.etranslator.account.Transfer
import app.etranslator.account.text
import kotlinx.coroutines.launch

/**
 * Cài đặt > Ví & nạp tiền: số dư, nạp gói bằng Google Play hoặc chuyển khoản (VietQR), đơn gần đây, lịch sử ví.
 * Google Play: chỉ hiện khi máy chủ kiểm được giao dịch và gói đã có trên Play Console. Chuyển khoản: ẩn khi app cài
 * từ Google Play (chính sách Play không cho bán hàng số bằng cách khác trong app).
 */
@Composable
fun BillingSection(account: Account) {
    val context = LocalContext.current
    val lang = LocalUiLang.current
    val scope = rememberCoroutineScope()
    var billing by remember { mutableStateOf<Billing?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf<Transfer?>(null) }

    fun load() {
        busy = true
        scope.launch {
            try { billing = account.billing(); error = null } catch (e: ApiError) { error = e.text(lang) } finally { busy = false }
        }
    }
    LaunchedEffect(Unit) { load() }

    val play = remember { PlayStore(context.applicationContext, account) }
    DisposableEffect(Unit) { onDispose { play.close() } }
    val prices by play.prices.collectAsState()
    val playEvent by play.event.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(billing?.playEnabled) {
        val b = billing ?: return@LaunchedEffect
        if (b.playEnabled) { play.load(b.packs.map { it.playProductId }); play.recover() }
    }
    LaunchedEffect(playEvent) {
        val e = playEvent ?: return@LaunchedEffect
        message = when (e) {
            is PlayStore.Event.Credited -> S.bill_play_ok.text(lang, fineUsd(e.balanceUsd ?: 0.0)).also { load() }
            PlayStore.Event.Pending -> S.bill_play_pending.text(lang)
            PlayStore.Event.Cancelled -> null
            is PlayStore.Event.Failed -> S.bill_play_failed.text(lang, e.message)
        }
        play.consumeEvent()
    }

    BillingContent(
        billing = billing,
        busy = busy,
        error = error,
        message = message,
        playPrices = if (billing?.playEnabled == true) prices else emptyMap(),
        transferAllowed = !play.installedFromPlay,
        onRefresh = ::load,
        onPlay = { p -> context.findActivity()?.let { play.buy(it, p.playProductId, billing?.accountTag) } },
        onBuy = { p ->
            busy = true
            scope.launch {
                try { transfer = account.createOrder(p.id); error = null } catch (e: ApiError) { error = e.text(lang) } finally { busy = false }
            }
        },
    )
    transfer?.let { t ->
        TransferDialog(
            t, loadQr = { account.qrImage(t.qrUrl) },
            // Chuyển khoản tự xác nhận: hỏi máy chủ mỗi 4 s xem đơn đã trả chưa.
            waitPaid = if (billing?.transferAuto == true) ({
                var paid = false
                while (!paid) {
                    delay(4_000)
                    paid = runCatching { account.billing() }.getOrNull()?.orders?.any { it.code == t.code && it.status == "paid" } == true
                }
            }) else null,
            onDone = { transfer = null; load() },
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
