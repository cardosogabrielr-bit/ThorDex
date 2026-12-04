package com.gabriel.thordex.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gabriel.thordex.AppViewModel
import com.gabriel.thordex.ocr.OcrBus
import com.gabriel.thordex.ocr.OcrLine
import com.gabriel.thordex.ocr.OcrParser
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Modo "Jogo na TV": a câmera traseira filma a tela da TV e o mesmo OCR/leitor de frases identifica o Pokémon.
 * Lê no máximo ~1,5 vez por segundo para economizar bateria.
 */
@Composable
fun CameraScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permLauncher.launch(Manifest.permission.CAMERA) }
    val lastText by OcrBus.lastText.collectAsState()
    val lastEvent by OcrBus.events.collectAsState()

    Column(Modifier.fillMaxSize().background(C.bg).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("← Back") { vm.cameraOpen = false }
            T("Game on TV — point the camera at the TV", 13.sp, C.muted, modifier = Modifier.weight(1f))
        }
        if (!granted) {
            Card {
                T("Camera permission needed", 16.sp, weight = FontWeight.Bold)
                T("ThorDex only reads text from the camera on this device; nothing is recorded or uploaded.", 13.sp, C.muted)
                Btn("Allow camera", primary = true) { permLauncher.launch(Manifest.permission.CAMERA) }
            }
            return@Column
        }
        val compact = LocalCompact.current
        val preview: @Composable (Modifier) -> Unit = { m ->
            Box(m.background(C.card, RoundedCornerShape(14.dp))) {
                CameraPreview(vm, lifecycleOwner)
                // quadro guia: enquadrar a caixa de texto / HUD do jogo
                Box(
                    Modifier.align(Alignment.Center)
                        .fillMaxWidth(if (compact) 0.9f else 0.85f).fillMaxHeight(if (compact) 0.35f else 0.6f)
                        .border(2.dp, C.cyan, RoundedCornerShape(12.dp))
                )
            }
        }
        val info: @Composable (Modifier) -> Unit = { m ->
            Column(m, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Card {
                    Label("Identified")
                    val ev = lastEvent
                    if (ev != null && OcrBus.source.value == "camera") {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PokeSprite(ev.speciesId, vm.version?.versionGroup, 48)
                            Column {
                                T(vm.ref.speciesName(ev.speciesId), 18.sp, weight = FontWeight.Bold)
                                T(ev.level?.let { "Lv. $it" } ?: "Level not read", 12.sp, C.muted)
                            }
                        }
                        Btn("Open in Battle", primary = true) { vm.cameraOpen = false }
                    } else T("Waiting for a battle message…", 13.sp, C.muted)
                }
                if (!compact) Card {
                    Label("Tips")
                    T("Face the TV straight on, keep the text box inside the frame and avoid reflections.", 12.sp, C.muted)
                } else T("Tip: face the TV straight on and keep the text box inside the frame.", 11.sp, C.muted)
                if (lastText.isNotBlank()) T("Reading: $lastText", 10.sp, C.muted)
            }
        }
        if (compact) {
            // celular na vertical: câmera em cima, resultado embaixo
            preview(Modifier.weight(1f).fillMaxWidth())
            info(Modifier.fillMaxWidth())
        } else Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            preview(Modifier.weight(1.4f).fillMaxHeight())
            info(Modifier.weight(1f))
        }
    }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraPreview(vm: AppViewModel, lifecycleOwner: androidx.lifecycle.LifecycleOwner) {
    val context = LocalContext.current
    val previewView = remember { PreviewView(context) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val parser = remember { OcrParser(vm.matcher) }
    val busy = remember { AtomicBoolean(false) }
    val lastRun = remember { java.util.concurrent.atomic.AtomicLong(0L) }

    DisposableEffect(lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { proxy ->
                val now = System.currentTimeMillis()
                val media = proxy.image
                if (media == null || busy.get() || now - lastRun.get() < 650) { proxy.close(); return@setAnalyzer }
                lastRun.set(now)
                busy.set(true)
                val rotation = proxy.imageInfo.rotationDegrees
                val (w, h) = if (rotation % 180 == 0) proxy.width.toFloat() to proxy.height.toFloat() else proxy.height.toFloat() to proxy.width.toFloat()
                recognizer.process(InputImage.fromMediaImage(media, rotation))
                    .addOnSuccessListener { result ->
                        val lines = result.textBlocks.flatMap { it.lines }.map { l ->
                            val box = l.boundingBox
                            OcrLine(l.text, if (box != null) box.exactCenterY() / h else 0.5f, if (box != null) box.exactCenterX() / w else 0.5f)
                        }
                        OcrBus.lastText.value = lines.joinToString(" · ") { it.text }.take(200)
                        parser.parse(lines)?.let { OcrBus.source.value = "camera"; OcrBus.emit(it) }
                    }
                    .addOnCompleteListener { busy.set(false); proxy.close() }
            }
            try {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (t: Throwable) {
                OcrBus.status.value = "Camera error: ${t.message}"
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            runCatching { providerFuture.get().unbindAll() }
            executor.shutdown()
            recognizer.close()
        }
    }
    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}
