package app.etranslator.ui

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

/** Cài đặt > Gói phút: số dư, mua gói bằng chuyển khoản (VietQR), đơn gần đây, lịch sử phút. */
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

    BillingContent(
        billing = billing,
        busy = busy,
        error = error,
        onRefresh = ::load,
        onBuy = { p ->
            busy = true
            scope.launch {
                try { transfer = account.createOrder(p.id); error = null } catch (e: ApiError) { error = e.text(context) } finally { busy = false }
            }
        },
    )
    transfer?.let { t ->
        TransferDialog(t, loadQr = { account.qrImage(t.qrUrl) }, onDone = { transfer = null; load() })
    }
}

@Composable
fun BillingContent(billing: Billing?, busy: Boolean, error: String?, onRefresh: () -> Unit, onBuy: (Pack) -> Unit) {
    SectionCard(stringResource(R.string.set_billing)) {
        if (billing == null) {
            Text(stringResource(R.string.bill_loading), style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(
                stringResource(R.string.bill_balance, minutes(billing.balanceSeconds)),
                style = MaterialTheme.typography.headlineSmall,
                color = if (billing.balanceSeconds <= 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            Hint(stringResource(R.string.bill_note, billing.trialMinutes))
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        if (billing != null) {
            HorizontalDivider()
            Text(stringResource(R.string.bill_buy), style = MaterialTheme.typography.titleSmall)
            if (!billing.transferEnabled) Hint(stringResource(R.string.aerr_payment_not_configured))
            billing.packs.forEach { p ->
                OutlinedButton(
                    onClick = { onBuy(p) },
                    enabled = billing.transferEnabled && !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.bill_pack, p.minutes), fontWeight = FontWeight.SemiBold)
                        Text(
                            "  " + stringResource(R.string.bill_per_hour, vnd(p.priceVnd * 60 / p.minutes)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(vnd(p.priceVnd))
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
                        stringResource(R.string.bill_order_line, o.code, o.minutes, vnd(o.amountVnd)) + " — " + stringResource(status),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (billing.ledger.isNotEmpty()) {
                HorizontalDivider()
                Text(stringResource(R.string.bill_history), style = MaterialTheme.typography.titleSmall)
                val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
                billing.ledger.take(10).forEach { l ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            fmt.format(Date(l.at * 1000)) + "  " + stringResource(kindLabel(l.kind)),
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                        )
                        Text(
                            (if (l.seconds > 0) "+" else "−") + minutes(kotlin.math.abs(l.seconds)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (l.seconds > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        TextButton(onClick = onRefresh, enabled = !busy) { Text(stringResource(R.string.bill_refresh)) }
    }
}

@Composable
private fun TransferDialog(t: Transfer, loadQr: suspend () -> ByteArray?, onDone: () -> Unit) {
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
        title = { Text(stringResource(R.string.bill_transfer_title, t.minutes)) },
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
                Field(stringResource(R.string.bill_content), t.code, strong = true) { copy(context, t.code) }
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

private fun vnd(v: Long): String = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(v) + " đ"
