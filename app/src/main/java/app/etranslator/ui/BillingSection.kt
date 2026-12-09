package app.etranslator.ui

import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.delay
import app.etranslator.account.PlayStore
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.Button
import androidx.compose.foundation.border
import android.content.ContextWrapper
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.etranslator.R
import app.etranslator.account.Account
import app.etranslator.account.ApiError
import app.etranslator.account.Billing
import app.etranslator.account.Pack
import app.etranslator.account.Transfer
import app.etranslator.account.text
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Cài đặt > Ví & nạp tiền: số dư, nạp gói bằng Google Play hoặc chuyển khoản (VietQR), đơn gần đây, lịch sử ví.
 * Google Play: chỉ hiện khi máy chủ kiểm được giao dịch và gói đã có trên Play Console. Chuyển khoản: ẩn khi app cài
 * từ Google Play (chính sách Play không cho bán hàng số bằng cách khác trong app).
 */
@Composable
fun BillingSection(account: Account) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var billing by remember { mutableStateOf<Billing?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf<Transfer?>(null) }

    fun load() {
        busy = true
        scope.launch {
            try { billing = account.billing(); error = null } catch (e: ApiError) { error = e.text(context) } finally { busy = false }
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
            is PlayStore.Event.Credited -> context.getString(R.string.bill_play_ok, fineUsd(e.balanceUsd ?: 0.0)).also { load() }
            PlayStore.Event.Pending -> context.getString(R.string.bill_play_pending)
            PlayStore.Event.Cancelled -> null
            is PlayStore.Event.Failed -> context.getString(R.string.bill_play_failed, e.message)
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
                try { transfer = account.createOrder(p.id); error = null } catch (e: ApiError) { error = e.text(context) } finally { busy = false }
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

@Composable
fun BillingContent(
    billing: Billing?,
    busy: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onBuy: (Pack) -> Unit,
    message: String? = null,
    playPrices: Map<String, String> = emptyMap(),
    transferAllowed: Boolean = true,
    onPlay: (Pack) -> Unit = {},
) {
    SectionCard(stringResource(R.string.set_billing)) {
        if (billing == null) {
            Text(stringResource(R.string.bill_loading), style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(
                stringResource(R.string.bill_wallet, fineUsd(billing.balanceUsd)),
                style = MaterialTheme.typography.headlineSmall,
                color = if (billing.balanceUsd <= 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            if (billing.pricePerMin > 0) {
                Text(
                    stringResource(R.string.bill_wallet_min, minutes(billing.balanceUsd.coerceAtLeast(0.0) / billing.pricePerMin * 60)),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Hint(stringResource(R.string.bill_note, fineUsd(billing.pricePerMin), usd(billing.trialUsd)))
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
        if (billing != null) {
            HorizontalDivider()
            Text(stringResource(R.string.bill_buy), style = MaterialTheme.typography.titleSmall)
            val transfer = billing.transferEnabled && transferAllowed
            if (!transfer && playPrices.isEmpty()) Hint(stringResource(R.string.aerr_payment_not_configured))
            billing.packs.forEach { p ->
                val playPrice = playPrices[p.playProductId]
                Column(
                    Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.bill_pack, usd(p.priceUsd)), fontWeight = FontWeight.SemiBold)
                            Text(
                                stringResource(R.string.bill_per_hour, usd(p.creditUsd), NumberFormat.getIntegerInstance().format(p.minutes)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val bonus = if (p.priceUsd > 0) ((p.creditUsd / p.priceUsd - 1) * 100).roundToInt() else 0
                        if (bonus > 0) Text(stringResource(R.string.bill_bonus, bonus), fontWeight = FontWeight.SemiBold)
                    }
                    if (playPrice != null || transfer) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (playPrice != null) {
                                Button(onClick = { onPlay(p) }, enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("Google Play", maxLines = 1)
                                        Text(playPrice, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                    }
                                }
                            }
                            if (transfer) {
                                OutlinedButton(onClick = { onBuy(p) }, enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                                    Text(stringResource(R.string.bill_pay_transfer), maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
            if (billing.orders.isNotEmpty()) {
                HorizontalDivider()
                Text(stringResource(R.string.bill_orders), style = MaterialTheme.typography.titleSmall)
                billing.orders.take(5).forEach { o ->
                    val status = when (o.status) {
                        "paid" -> R.string.bill_status_paid
                        "cancelled" -> R.string.bill_status_cancelled
                        else -> R.string.bill_status_pending
                    }
                    Text(
                        stringResource(R.string.bill_order_line, o.code, usd(o.amountUsd), usd(o.creditUsd)) + " — " + stringResource(status),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (billing.ledger.isNotEmpty()) {
                HorizontalDivider()
                Text(stringResource(R.string.bill_history), style = MaterialTheme.typography.titleSmall)
                val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
                val dayFmt = remember { DateFormat.getDateInstance(DateFormat.SHORT) }
                // Nạp/tặng từng dòng; dịch gộp mỗi ngày một dòng (máy chủ đã gộp).
                billing.ledger.take(15).forEach { l ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            if (l.kind == "usage") {
                                dayFmt.format(Date(l.at * 1000)) + "  " + stringResource(R.string.bill_usage_day, l.count, minutes(-l.seconds))
                            } else {
                                fmt.format(Date(l.at * 1000)) + "  " + stringResource(kindLabel(l.kind))
                            },
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                        )
                        Text(
                            (if (l.creditUsd > 0) "+" else "−") + fineUsd(kotlin.math.abs(l.creditUsd)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (l.creditUsd > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        TextButton(onClick = onRefresh, enabled = !busy) { Text(stringResource(R.string.bill_refresh)) }
    }
}

@Composable
private fun TransferDialog(t: Transfer, loadQr: suspend () -> ByteArray?, waitPaid: (suspend () -> Unit)?, onDone: () -> Unit) {
    var paid by remember { mutableStateOf(false) }
    if (waitPaid != null) LaunchedEffect(t.code) { waitPaid(); paid = true }
    if (paid) {
        AlertDialog(
            onDismissRequest = onDone,
            title = { Text(stringResource(R.string.bill_transfer_paid, usd(t.creditUsd))) },
            confirmButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.bill_close)) } },
        )
        return
    }
    val context = LocalContext.current
    var qr by remember { mutableStateOf<ImageBitmap?>(null) }
    var qrFailed by remember { mutableStateOf(false) }
    LaunchedEffect(t.qrUrl) {
        val b = loadQr()
        qr = b?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }
        qrFailed = qr == null
    }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.bill_transfer_title, usd(t.creditUsd))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.bill_transfer_text), style = MaterialTheme.typography.bodyMedium)
                // Mã QR luôn trên nền trắng để app ngân hàng quét được cả khi giao diện tối.
                Box(
                    Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp)).padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        qr != null -> Image(qr!!, contentDescription = null, modifier = Modifier.size(220.dp))
                        qrFailed -> Text(stringResource(R.string.bill_qr_failed), color = Color.Black, modifier = Modifier.padding(16.dp))
                        else -> CircularProgressIndicator(Modifier.padding(40.dp), color = Color.Black)
                    }
                }
                Field(stringResource(R.string.bill_bank), t.bankName, onCopy = null)
                Field(stringResource(R.string.bill_account), t.bankAccount) { copy(context, t.bankAccount) }
                Field(stringResource(R.string.bill_holder), t.bankHolder, onCopy = null)
                Field(stringResource(R.string.bill_amount), vnd(t.amountVnd)) { copy(context, t.amountVnd.toString()) }
                Text(
                    stringResource(R.string.bill_amount_usd, usd(t.amountUsd), NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(t.usdVnd.toLong())),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Field(stringResource(R.string.bill_content), t.code, strong = true) { copy(context, t.code) }
                if (waitPaid != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.bill_transfer_waiting), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.bill_done)) } },
    )
}

@Composable
private fun Field(label: String, value: String, strong: Boolean = false, onCopy: (() -> Unit)?) {
    if (value.isBlank()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = if (strong) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                fontWeight = if (strong) FontWeight.Bold else null)
        }
        if (onCopy != null) TextButton(onClick = onCopy) { Text(stringResource(R.string.bill_copy)) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("expanda", text))
}

private fun kindLabel(kind: String) = when (kind) {
    "trial" -> R.string.bill_kind_trial
    "purchase" -> R.string.bill_kind_purchase
    "grant" -> R.string.bill_kind_grant
    "refund" -> R.string.bill_kind_refund
    "usage" -> R.string.bill_kind_usage
    else -> R.string.bill_kind_adjust
}

/** Phút còn lại, một chữ số thập phân khi dưới 10 phút. */
internal fun formatMinutes(seconds: Double): String = minutes(seconds)

private fun minutes(seconds: Double): String {
    val m = seconds / 60
    return if (kotlin.math.abs(m) < 10) String.format(Locale.getDefault(), "%.1f", m) else NumberFormat.getIntegerInstance().format(m.toLong())
}

/** Tiền của hệ thống: USD, luôn 2 chữ số thập phân ($6.49). */
private fun usd(v: Double): String = "$" + String.format(Locale.US, "%,.2f", v)

/** Số tiền nhỏ (số dư, đơn giá, mỗi ngày dịch): tới 4 chữ số thập phân (6 nếu dưới $0,01), bỏ số 0 thừa, tối thiểu 2. */
fun fineUsd(v: Double): String {
    val a = kotlin.math.abs(v)
    val f = java.text.DecimalFormat(if (a > 0 && a < 0.01) "#,##0.00####" else "#,##0.00##", java.text.DecimalFormatSymbols(Locale.US))
    return (if (v < 0) "−$" else "$") + f.format(a)
}

/** Số VND phải chuyển khoản. */
private fun vnd(v: Long): String = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(v) + " đ"
