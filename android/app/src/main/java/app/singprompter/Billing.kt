package app.singprompter

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.billingclient.api.*

/**
 * Achat unique « unlock » via Google Play, après 30 minutes d'essai comptées pendant l'écoute.
 * Tant que le produit n'existe pas sur Play (versions de test), rien n'est bloqué.
 * Un achat reconnu une fois reste acquis sur ce téléphone : on ne risque jamais de bloquer en plein concert,
 * sans réseau, quelqu'un qui a payé.
 */
class Billing(ctx: Context) : PurchasesUpdatedListener {
    companion object { const val PRODUCT = "unlock"; const val TRIAL_MS = 30 * 60 * 1000L }

    private val prefs = ctx.getSharedPreferences("billing", Context.MODE_PRIVATE)
    var unlocked by mutableStateOf(prefs.getBoolean("unlocked", false)); private set
    var price by mutableStateOf<String?>(null); private set
    @Volatile private var details: ProductDetails? = null
    /** Le produit a été vu en vente au moins une fois : l'essai compte alors même sans réseau. */
    @Volatile private var onSale = prefs.getBoolean("onSale", false)
    var trialMs = prefs.getLong("trial", 0L); private set

    private val client = BillingClient.newBuilder(ctx).setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection().build()

    val locked get() = !unlocked && onSale && trialMs >= TRIAL_MS

    fun addTrial(ms: Long) { if (!unlocked) { trialMs += ms; prefs.edit().putLong("trial", trialMs).apply() } }

    fun connect() {
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(r: BillingResult) { if (r.responseCode == BillingClient.BillingResponseCode.OK) refresh() }
            override fun onBillingServiceDisconnected() {} // la bibliothèque se reconnecte toute seule
        })
    }

    /** Achats déjà faits et prix du produit. Rappelé à l'ouverture de l'écran d'achat, au cas où le réseau manquait au lancement. */
    fun refresh() {
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) { _, list -> handle(list) }
        if (details != null) return
        val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(
            QueryProductDetailsParams.Product.newBuilder().setProductId(PRODUCT).setProductType(BillingClient.ProductType.INAPP).build())).build()
        client.queryProductDetailsAsync(params) { _, res ->
            val d = res.productDetailsList.firstOrNull() ?: return@queryProductDetailsAsync
            details = d
            price = d.oneTimePurchaseOfferDetails?.formattedPrice
            if (!onSale) { onSale = true; prefs.edit().putBoolean("onSale", true).apply() }
        }
    }

    fun buy(a: Activity) {
        val d = details ?: return refresh()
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
