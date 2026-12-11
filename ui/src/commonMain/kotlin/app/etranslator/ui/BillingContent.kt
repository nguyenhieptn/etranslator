package app.etranslator.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.etranslator.account.Billing
import app.etranslator.account.Pack
import app.etranslator.account.Transfer
import app.etranslator.account.text
import app.etranslator.text.S
import app.etranslator.text.decimal
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlin.math.roundToInt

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
    val lang = LocalUiLang.current
    SectionCard(str(S.set_billing)) {
        if (billing == null) {
            Text(str(S.bill_loading), style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(
                str(S.bill_wallet, fineUsd(billing.balanceUsd)),
                style = MaterialTheme.typography.headlineSmall,
                color = if (billing.balanceUsd <= 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            if (billing.pricePerMin > 0) {
                Text(
                    str(S.bill_wallet_min, formatMinutes(billing.balanceUsd.coerceAtLeast(0.0) / billing.pricePerMin * 60, lang)),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Hint(str(S.bill_note, fineUsd(billing.pricePerMin), usd(billing.trialUsd)))
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
        if (billing != null) {
            HorizontalDivider()
            Text(str(S.bill_buy), style = MaterialTheme.typography.titleSmall)
            val transfer = billing.transferEnabled && transferAllowed
            if (!transfer && playPrices.isEmpty()) Hint(str(S.aerr_payment_not_configured))
            billing.packs.forEach { p ->
                val playPrice = playPrices[p.playProductId]
                Column(
                    Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(str(S.bill_pack, usd(p.priceUsd)), fontWeight = FontWeight.SemiBold)
                            Text(
                                str(S.bill_per_hour, usd(p.creditUsd), decimal(p.minutes.toDouble(), 0, lang, grouping = true)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val bonus = if (p.priceUsd > 0) ((p.creditUsd / p.priceUsd - 1) * 100).roundToInt() else 0
                        if (bonus > 0) Text(str(S.bill_bonus, bonus), fontWeight = FontWeight.SemiBold)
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
                                    Text(str(S.bill_pay_transfer), maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
            if (billing.orders.isNotEmpty()) {
                HorizontalDivider()
                Text(str(S.bill_orders), style = MaterialTheme.typography.titleSmall)
                billing.orders.take(5).forEach { o ->
                    val status = when (o.status) {
                        "paid" -> S.bill_status_paid
                        "cancelled" -> S.bill_status_cancelled
                        else -> S.bill_status_pending
                    }
                    Text(
                        str(S.bill_order_line, o.code, usd(o.amountUsd), usd(o.creditUsd)) + " — " + str(status),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (billing.ledger.isNotEmpty()) {
                HorizontalDivider()
                Text(str(S.bill_history), style = MaterialTheme.typography.titleSmall)
                // Nạp/tặng từng dòng; dịch gộp mỗi ngày một dòng (máy chủ đã gộp).
                billing.ledger.take(15).forEach { l ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            if (l.kind == "usage") {
                                shortDate(l.at, time = false) + "  " + str(S.bill_usage_day, l.count, formatMinutes(-l.seconds, lang))
                            } else {
                                shortDate(l.at, time = true) + "  " + str(kindLabel(l.kind))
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
        TextButton(onClick = onRefresh, enabled = !busy) { Text(str(S.bill_refresh)) }
    }
}

@Composable
fun TransferDialog(t: Transfer, loadQr: suspend () -> ByteArray?, waitPaid: (suspend () -> Unit)?, onDone: () -> Unit) {
    var paid by remember { mutableStateOf(false) }
    if (waitPaid != null) LaunchedEffect(t.code) { waitPaid(); paid = true }
    if (paid) {
        AlertDialog(
            onDismissRequest = onDone,
            title = { Text(str(S.bill_transfer_paid, usd(t.creditUsd))) },
            confirmButton = { TextButton(onClick = onDone) { Text(str(S.bill_close)) } },
        )
        return
    }
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    fun copy(text: String) = clipboard.setText(AnnotatedString(text))
    var qr by remember { mutableStateOf<ImageBitmap?>(null) }
    var qrFailed by remember { mutableStateOf(false) }
    LaunchedEffect(t.qrUrl) {
        val b = loadQr()
        qr = b?.let(::decodeImage)
        qrFailed = qr == null
    }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(str(S.bill_transfer_title, usd(t.creditUsd))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(str(S.bill_transfer_text), style = MaterialTheme.typography.bodyMedium)
                // Mã QR luôn trên nền trắng để app ngân hàng quét được cả khi giao diện tối.
                Box(
                    Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp)).padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        qr != null -> Image(qr!!, contentDescription = null, modifier = Modifier.size(220.dp))
                        qrFailed -> Text(str(S.bill_qr_failed), color = Color.Black, modifier = Modifier.padding(16.dp))
                        else -> CircularProgressIndicator(Modifier.padding(40.dp), color = Color.Black)
                    }
                }
                Field(str(S.bill_bank), t.bankName, onCopy = null)
                Field(str(S.bill_account), t.bankAccount) { copy(t.bankAccount) }
                Field(str(S.bill_holder), t.bankHolder, onCopy = null)
                Field(str(S.bill_amount), vnd(t.amountVnd)) { copy(t.amountVnd.toString()) }
                Text(
                    str(S.bill_amount_usd, usd(t.amountUsd), decimal(t.usdVnd.toLong().toDouble(), 0, "vi", grouping = true)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Field(str(S.bill_content), t.code, strong = true) { copy(t.code) }
                if (waitPaid != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(str(S.bill_transfer_waiting), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(str(S.bill_done)) } },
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
        if (onCopy != null) TextButton(onClick = onCopy) { Text(str(S.bill_copy)) }
    }
}

private fun kindLabel(kind: String) = when (kind) {
    "trial" -> S.bill_kind_trial
    "purchase" -> S.bill_kind_purchase
    "grant" -> S.bill_kind_grant
    "refund" -> S.bill_kind_refund
    "usage" -> S.bill_kind_usage
    else -> S.bill_kind_adjust
}
