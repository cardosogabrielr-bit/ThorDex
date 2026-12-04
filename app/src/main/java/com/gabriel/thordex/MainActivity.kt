package com.gabriel.thordex

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.os.Process
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.gabriel.thordex.data.PlayerDb
import com.gabriel.thordex.ocr.CaptureService
import com.gabriel.thordex.ocr.OcrBus
import com.gabriel.thordex.ui.AboutScreen
import com.gabriel.thordex.ui.BattleScreen
import com.gabriel.thordex.ui.CameraScreen
import com.gabriel.thordex.ui.C
import com.gabriel.thordex.ui.DexScreen
import com.gabriel.thordex.ui.EntryScreen
import com.gabriel.thordex.ui.GameScreen
import com.gabriel.thordex.ui.T
import com.gabriel.thordex.ui.TeamScreen

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    private val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) CaptureService.start(this, result.resultCode, data)
    }

    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { startCapture() }
    private var autoTried = false

    /** Captura de tela liberada para sempre? (appop PROJECT_MEDIA = allow, via adb — ver tarefa grantOcrPermission) */
    fun ocrPermanentlyAllowed(): Boolean = try {
        val ops = getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow("android:project_media", Process.myUid(), packageName)
        else @Suppress("DEPRECATION") ops.checkOpNoThrow("android:project_media", Process.myUid(), packageName)
        mode == AppOpsManager.MODE_ALLOWED
    } catch (_: Throwable) { false }

    override fun onResume() {
        super.onResume()
        OcrBus.permanent.value = ocrPermanentlyAllowed()
        // painel flutuante ligado (modo tela única): reabre ao voltar para o app
        if (PlayerDb.get(this).overlayEnabled && com.gabriel.thordex.overlay.OverlayService.canDraw(this)) {
            com.gabriel.thordex.overlay.OverlayService.start(this)
        }
        // Início automático: com a permissão permanente não aparece nenhum diálogo
        if (!autoTried && !OcrBus.running.value && PlayerDb.get(this).autoOcr && OcrBus.permanent.value) {
            autoTried = true
            requestOcr()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 15+: o app desenha atrás das barras; ícones claros sobre o fundo escuro
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        com.gabriel.thordex.ads.Ads.init(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = C.bg, surface = C.bg, primary = C.cyan)) {
                App(vm, onStartOcr = { requestOcr() }, onStopOcr = { CaptureService.stop(this) })
            }
        }
    }

    private fun requestOcr() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else startCapture()
    }

    private fun startCapture() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }
}

/** Telas estreitas em pé (celulares na vertical): menu embaixo em vez do trilho lateral. */
@Composable
private fun isCompactPortrait(): Boolean {
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    return cfg.screenWidthDp < 600 && cfg.screenHeightDp > cfg.screenWidthDp
}

@Composable
private fun App(vm: AppViewModel, onStartOcr: () -> Unit, onStopOcr: () -> Unit) {
    val compact = isCompactPortrait()
    androidx.compose.runtime.CompositionLocalProvider(com.gabriel.thordex.ui.LocalCompact provides compact) {
        // fundo vermelho atrás das barras do sistema; o conteúdo respeita a barra de status/gestos
        Box(Modifier.fillMaxSize().background(if (compact) C.bg else C.red)) {
            if (compact) {
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    Box(Modifier.weight(1f).fillMaxWidth().background(C.bg)) { Content(vm, onStartOcr, onStopOcr) }
                    com.gabriel.thordex.ads.AdBanner()
                    BottomBar(vm)
                }
            } else {
                Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    Rail(vm)
                    Column(Modifier.weight(1f).fillMaxHeight().background(C.bg)) {
                        Box(Modifier.weight(1f).fillMaxWidth()) { Content(vm, onStartOcr, onStopOcr) }
                        // banner de rodapé (some sozinho se não houver anúncio/consentimento)
                        com.gabriel.thordex.ads.AdBanner()
                    }
                }
            }
        }
    }
}

@Composable
private fun Content(vm: AppViewModel, onStartOcr: () -> Unit, onStopOcr: () -> Unit) {
    if (!vm.ready) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            T("Preparing the offline Pokédex…", 14.sp, C.muted)
        }
        return
    }
    val entry = vm.entrySpecies
    if (vm.cameraOpen) {
        CameraScreen(vm)
    } else if (entry != null) {
        EntryScreen(vm, entry)
    } else when (vm.tab) {
        Tab.BATTLE -> BattleScreen(vm, onStartOcr, onStopOcr)
        Tab.TEAM -> TeamScreen(vm)
        Tab.DEX -> DexScreen(vm)
        Tab.GAME -> GameScreen(vm)
        Tab.ABOUT -> AboutScreen()
    }
}

/** Menu inferior para celulares na vertical */
@Composable
private fun BottomBar(vm: AppViewModel) {
    Row(
        Modifier.fillMaxWidth().background(C.red).padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Tab.entries.forEach { t ->
            val on = vm.tab == t && vm.entrySpecies == null && !vm.cameraOpen
            Box(
                Modifier
                    .weight(1f)
                    .background(if (on) C.text else C.redDark, RoundedCornerShape(12.dp))
                    .clickable { vm.tab = t; vm.entrySpecies = null; vm.cameraOpen = false }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(t.label, color = if (on) C.red else C.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Rail(vm: AppViewModel) {
    Column(
        Modifier
            .width(76.dp)
            .fillMaxHeight()
            .background(C.red)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.size(30.dp).background(C.cyan, CircleShape).border(3.dp, C.text, CircleShape))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(6.dp).background(C.yellow, CircleShape))
            Box(Modifier.size(6.dp).background(C.text, CircleShape))
        }
        Tab.entries.forEach { t ->
            val on = vm.tab == t && vm.entrySpecies == null
            Box(
                Modifier
                    .padding(horizontal = 6.dp)
                    .fillMaxWidth()
                    .background(if (on) C.text else C.redDark, RoundedCornerShape(12.dp))
                    .clickable { vm.tab = t; vm.entrySpecies = null; vm.cameraOpen = false }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(t.label, color = if (on) C.red else C.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
