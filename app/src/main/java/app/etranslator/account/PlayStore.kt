package app.etranslator.account

import android.app.Activity
import android.content.Context
import app.etranslator.diag.EventLog
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Mua gói bằng Google Play Billing. Gói = sản phẩm một lần, tiêu hao (mã = Pack.playProductId); máy chủ kiểm giao dịch
 * với Google, nạp ví rồi consume (app không tự consume/acknowledge). Giao dịch chưa được máy chủ nhận (mất mạng giữa
 * chừng) được gửi lại mỗi lần mở màn Ví ([recover]); máy chủ không nạp hai lần.
 */
class PlayStore(private val context: Context, private val account: Account) {
    sealed interface Event {
        data class Credited(val balanceUsd: Double?) : Event
        data object Pending : Event
        data object Cancelled : Event
        data class Failed(val message: String) : Event
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _prices = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Giá theo tiền tệ của khách (do Google Play trả về), theo mã sản phẩm. Trống = Play chưa sẵn sàng. */
    val prices = _prices.asStateFlow()
    private val _event = MutableStateFlow<Event?>(null)
    val event = _event.asStateFlow()
    private var details: Map<String, ProductDetails> = emptyMap()

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener { result, purchases -> onPurchases(result, purchases) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    /** App cài từ Google Play: theo chính sách của Play thì không được bán hàng số bằng cách khác (chuyển khoản). */
    val installedFromPlay: Boolean = runCatching {
        context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName == "com.android.vending"
    }.getOrDefault(false)

    fun consumeEvent() { _event.value = null }

    fun close() = client.endConnection()

    private suspend fun connect(): Boolean {
        if (client.isReady) return true
        return suspendCancellableCoroutine { c ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(r: BillingResult) {
                    if (r.responseCode != BillingClient.BillingResponseCode.OK) EventLog.log("play", "setup ${r.responseCode} ${r.debugMessage}")
                    if (c.isActive) c.resume(r.responseCode == BillingClient.BillingResponseCode.OK)
                }
                override fun onBillingServiceDisconnected() { if (c.isActive) c.resume(false) }
            })
        }
    }

    /** Lấy giá của các gói từ Google Play; gói chưa tạo trên Play Console thì không có giá (ẩn nút). */
    suspend fun load(productIds: List<String>) {
        if (productIds.isEmpty() || !connect()) return
        val params = QueryProductDetailsParams.newBuilder().setProductList(productIds.map {
            QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(BillingClient.ProductType.INAPP).build()
        }).build()
        val r = client.queryProductDetails(params)
        val list = r.productDetailsList.orEmpty()
        details = list.associateBy { it.productId }
        _prices.value = list.mapNotNull { d -> d.oneTimePurchaseOfferDetails?.formattedPrice?.let { d.productId to it } }.toMap()
        if (r.billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
            EventLog.log("play", "products ${r.billingResult.responseCode} ${r.billingResult.debugMessage}")
        }
    }

    /** Gửi lại cho máy chủ các giao dịch đã trả mà chưa consume (lần trước gửi không tới). */
    suspend fun recover() {
        if (!connect()) return
        val r = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build())
        r.purchasesList.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }.forEach { deliver(it) }
    }

    fun buy(activity: Activity, productId: String, accountTag: String?) {
        val d = details[productId] ?: return
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build()))
            .apply { if (accountTag != null) setObfuscatedAccountId(accountTag) }
            .build()
        val r = client.launchBillingFlow(activity, params)
        if (r.responseCode != BillingClient.BillingResponseCode.OK) EventLog.log("play", "launch ${r.responseCode} ${r.debugMessage}")
    }

    private fun onPurchases(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> purchases.orEmpty().forEach { p ->
                when (p.purchaseState) {
                    Purchase.PurchaseState.PURCHASED -> scope.launch { deliver(p) }
                    Purchase.PurchaseState.PENDING -> _event.value = Event.Pending
                    else -> Unit
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> _event.value = Event.Cancelled
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch { recover() }
            else -> {
                EventLog.log("play", "purchase ${result.responseCode} ${result.debugMessage}")
                _event.value = Event.Failed(result.debugMessage)
            }
        }
    }

    private suspend fun deliver(p: Purchase) {
        val productId = p.products.firstOrNull() ?: return
        try {
            _event.value = Event.Credited(account.playPurchase(productId, p.purchaseToken))
            EventLog.log("play", "credited $productId")
        } catch (e: ApiError) {
            EventLog.log("play", "server ${e.code}")
            _event.value = if (e.code == "purchase_pending") Event.Pending else Event.Failed(e.text(context))
        }
    }
}
