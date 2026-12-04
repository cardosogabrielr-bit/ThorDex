package com.gabriel.thordex.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gabriel.thordex.BuildConfigInfo
import com.gabriel.thordex.data.AboutInfo
import com.gabriel.thordex.logic.PixCode
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

@Composable
fun AboutScreen() {
    val context = LocalContext.current
    val about = remember { AboutInfo.load(context) }
    val clipboard = LocalClipboardManager.current
    val uri = LocalUriHandler.current
    var copied by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("ThorDex", 22.sp, weight = FontWeight.Bold)
                T("Version ${BuildConfigInfo.versionName(context)} · by ${about.author}", 12.sp, C.muted)
            }
        }
        if (about.tagline.isNotBlank()) T(about.tagline, 13.sp, C.muted)

        // ---------------------------------------------------------------- apoio
        if (about.kofiUrl.isNotBlank() || about.pixKey.isNotBlank()) {
            Card(borderColor = C.yellow) {
                Label("Support the project", C.yellow)
                T("ThorDex is free. If it helps you, consider supporting new tools.", 13.sp, C.muted)
                if (about.kofiUrl.isNotBlank()) {
                    Btn("Support on Ko-fi", primary = true, color = C.yellow) { uri.openUri(about.kofiUrl) }
                }
                if (about.pixKey.isNotBlank()) {
                    val payload = remember(about) { PixCode.payload(about.pixKey, about.pixName, about.pixCity) }
                    val qr = remember(payload) { qrBitmap(payload, 512) }
                    Label("Pix (Brasil)")
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(150.dp).background(androidx.compose.ui.graphics.Color.White, RoundedCornerShape(10.dp)).padding(8.dp)) {
                            Image(qr.asImageBitmap(), contentDescription = "Pix QR code", modifier = Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            T("Key", 11.sp, C.muted)
                            T(about.pixKey, 14.sp, weight = FontWeight.SemiBold)
                            Btn("Copy Pix key") { clipboard.setText(AnnotatedString(about.pixKey)); copied = "Pix key copied" }
                            Btn("Copy Pix copia e cola") { clipboard.setText(AnnotatedString(payload)); copied = "Pix copia e cola copied" }
                        }
                    }
                }
                copied?.let { T(it, 12.sp, C.cyan) }
            }
        }

        if (about.kofiUrl.isBlank() && about.pixKey.isBlank() && about.discordUrl.isBlank()) {
            Card {
                Label("Support & community")
                T("Ko-fi, Pix and Discord coming soon.", 13.sp, C.muted)
            }
        }

        // ---------------------------------------------------------------- comunidade
        if (about.discordUrl.isNotBlank()) {
            Card {
                Label("Community")
                T("Join the Discord to suggest features, report bugs and follow the other apps.", 13.sp, C.muted)
                Btn("Join the Discord", primary = true, color = androidx.compose.ui.graphics.Color(0xFF8EA1F2)) { uri.openUri(about.discordUrl) }
            }
        }

        // ---------------------------------------------------------------- outros apps
        val others = about.apps.filter { it.id != "thordex" }
        if (others.isNotEmpty()) {
            Card {
                Label("More apps by ${about.author.substringBefore(' ')}")
                others.forEach { a ->
                    Column(Modifier.fillMaxWidth().background(C.chip, RoundedCornerShape(10.dp)).padding(10.dp)) {
                        T(a.name, 14.sp, weight = FontWeight.Bold)
                        if (a.description.isNotBlank()) T(a.description, 12.sp, C.muted)
                    }
                }
            }
        }

        // ---------------------------------------------------------------- privacidade
        val adPrivacy by com.gabriel.thordex.ads.Ads.privacyOptionsRequired.collectAsState()
        Card {
            Label("Privacy")
            T("Screen reading and camera run only on this device. Nothing is saved or uploaded. Ads are served by Google AdMob.", 12.sp, C.muted)
            Btn("Privacy policy") { uri.openUri(com.gabriel.thordex.ads.Ads.PRIVACY_POLICY_URL) }
            if (adPrivacy) {
                Btn("Ad privacy choices") {
                    var c: android.content.Context? = context
                    while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
                    (c as? android.app.Activity)?.let { com.gabriel.thordex.ads.Ads.showPrivacyOptions(it) }
                }
            }
        }

        // ---------------------------------------------------------------- licenças
        Card {
            Label("License")
            T(about.appLicenseName, 14.sp, weight = FontWeight.SemiBold)
            T(about.appLicenseText, 12.sp, C.muted)
        }
        Card {
            Label("Open-source and data licenses")
            about.thirdParty.forEach { t ->
                Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    T(t.name, 13.sp, weight = FontWeight.SemiBold)
                    T(t.license, 11.sp, C.muted)
                    if (t.url.isNotBlank()) T(t.url, 11.sp, C.cyan, modifier = Modifier.padding(top = 1.dp).clickable { uri.openUri(t.url) })
                }
            }
        }
    }
}

private fun qrBitmap(text: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    for (x in 0 until size) for (y in 0 until size) {
        bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
    return bmp
}
