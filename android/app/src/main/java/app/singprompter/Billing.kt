package app.singprompter

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.billingclient.api.*

/**
 * Achat unique « unlock » (3 €) via Google Play, avec 30 minutes d'essai comptées pendant l'écoute.
 * Tant que le produit n'existe pas sur Play (versions de test), rien n'est bloqué.
 */
class Billing(private val ctx: Context) : PurchasesUpdatedListener {
    companion object { const val PRODUCT = "unlock"; const val TRIAL_MS = 30 * 60 * 1000L }

    private val prefs = ctx.getSharedPreferences("billing", Context.MODE_PRIVATE)
    var unlocked by mutableStateOf(prefs.getBoolean("unlocked", false)); private set
    var price by mutableStateOf<String?>(null); private set
    private var details: ProductDetails? = null
    var trialMs = prefs.getLong("trial", 0L); private set

    private val client = BillingClient.newBuilder(ctx).setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()).build()

    val locked get() = !unlocked && details != null && trialMs >= TRIAL_MS

    fun addTrial(ms: Long) { if (!unlocked) { trialMs += ms; prefs.edit().putLong("trial", trialMs).apply() } }

    fun connect() {
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(r: BillingResult) {
                if (r.responseCode != BillingClient.BillingResponseCode.OK) return
                refreshPurchases()
                val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(
                    QueryProductDetailsParams.Product.newBuilder().setProductId(PRODUCT).setProductType(BillingClient.ProductType.INAPP).build())).build()
                client.queryProductDetailsAsync(params) { _, res ->
                    details = res.productDetailsList.firstOrNull()
                    price = details?.oneTimePurchaseOfferDetails?.formattedPrice
                }
            }
            override fun onBillingServiceDisconnected() {}
        })
    }

    private fun refreshPurchases() {
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) { _, list -> handle(list) }
    }

    fun buy(a: Activity) {
        val d = details ?: return
        client.launchBillingFlow(a, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(
            BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build())).build())
    }

    override fun onPurchasesUpdated(r: BillingResult, purchases: MutableList<Purchase>?) { if (purchases != null) handle(purchases) }

    private fun handle(list: List<Purchase>) {
        for (p in list) if (PRODUCT in p.products && p.purchaseState == Purchase.PurchaseState.PURCHASED) {
            unlocked = true; prefs.edit().putBoolean("unlocked", true).apply()
            if (!p.isAcknowledged) client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { }
        }
    }
}
