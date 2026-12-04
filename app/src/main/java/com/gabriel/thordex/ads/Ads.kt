package com.gabriel.thordex.ads

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.gabriel.thordex.BuildConfig
import com.gabriel.thordex.ui.C
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Anúncio leve: um banner no rodapé (AdMob).
 * - Pede o consentimento (UMP / GDPR / LGPD) antes de carregar anúncios.
 * - Builds de desenvolvimento usam o bloco de TESTE do Google, para não gerar cliques inválidos na conta.
 */
object Ads {
    /** App ID real fica no AndroidManifest (com.google.android.gms.ads.APPLICATION_ID). */
    private const val BANNER_UNIT = "ca-app-pub-1853804616122123/1266186377"
    private const val TEST_BANNER_UNIT = "ca-app-pub-3940256099942544/9214589741" // bloco de teste oficial do Google

    val bannerUnit: String get() = if (BuildConfig.USE_TEST_ADS) TEST_BANNER_UNIT else BANNER_UNIT

    /** true quando o SDK está iniciado e o consentimento permite pedir anúncios */
    val ready = MutableStateFlow(false)
    private val started = AtomicBoolean(false)

    const val PRIVACY_POLICY_URL = "https://cardosogabrielr-bit.github.io/ThorDex/privacy.html"

    /** true quando a lei local (ex.: GDPR) exige um botão para rever a escolha de anúncios */
    val privacyOptionsRequired = MutableStateFlow(false)

    /** Reabre o formulário de consentimento do Google (UMP) */
    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { _ ->
            val consent = UserMessagingPlatform.getConsentInformation(activity)
            if (consent.canRequestAds()) start(activity)
        }
    }

    private fun refreshPrivacyFlag(activity: Activity) {
        privacyOptionsRequired.value = UserMessagingPlatform.getConsentInformation(activity)
            .privacyOptionsRequirementStatus == com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    fun init(activity: Activity) {
        val consent = UserMessagingPlatform.getConsentInformation(activity)
        consent.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { _ ->
                    refreshPrivacyFlag(activity)
                    if (consent.canRequestAds()) start(activity)
                }
            },
            { _ -> if (consent.canRequestAds()) start(activity) },
        )
        // consentimento já dado numa sessão anterior: começa sem esperar a rede
        if (consent.canRequestAds()) start(activity)
    }

    private fun start(activity: Activity) {
        if (!started.compareAndSet(false, true)) return
        Thread {
            MobileAds.initialize(activity.applicationContext) { ready.value = true }
        }.start()
    }
}

/** Banner adaptativo ancorado no rodapé. Não ocupa espaço enquanto não houver anúncio autorizado. */
@Composable
fun AdBanner(modifier: Modifier = Modifier) {
    val ready by Ads.ready.collectAsState()
    if (!ready) return
    val context = LocalContext.current
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().background(C.bg), contentAlignment = Alignment.Center) {
    val widthDp = maxWidth.value.toInt() // largura real da área do banner (com ou sem menu lateral)
    val adView = remember(widthDp) {
        AdView(context).apply {
            setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp.coerceAtLeast(320)))
            adUnitId = Ads.bannerUnit
            loadAd(AdRequest.Builder().build())
        }
    }
    DisposableEffect(adView) { onDispose { adView.destroy() } }
    AndroidView(factory = { adView })
    }
}
