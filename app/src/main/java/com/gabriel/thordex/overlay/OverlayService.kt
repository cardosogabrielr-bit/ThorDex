package com.gabriel.thordex.overlay

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.gabriel.thordex.MainActivity
import com.gabriel.thordex.data.PlayerDb
import com.gabriel.thordex.data.RefDb
import com.gabriel.thordex.logic.GameRules
import com.gabriel.thordex.logic.Recommendation
import com.gabriel.thordex.logic.Recommender
import com.gabriel.thordex.ocr.OcrBus
import com.gabriel.thordex.ocr.OcrStartActivity
import com.gabriel.thordex.ui.C
import com.gabriel.thordex.ui.Pill
import com.gabriel.thordex.ui.PokeSprite
import com.gabriel.thordex.ui.cap
import com.gabriel.thordex.ui.fmtMult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Modo tela única: uma bolha flutuante sobre o jogo. Quando o OCR identifica um Pokémon, a bolha
 * mostra o sprite; tocando, abre um painel com a recomendação e as fraquezas. Arrastável.
 * A janela usa FLAG_SECURE, então fica de fora da captura de tela (o OCR não lê o próprio painel).
 */
class OverlayService : Service() {

    companion object {
        fun canDraw(context: Context) = Settings.canDrawOverlays(context)
        fun start(context: Context) { context.startService(Intent(context, OverlayService::class.java)) }
        fun stop(context: Context) { context.stopService(Intent(context, OverlayService::class.java)) }
    }

    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private lateinit var wm: WindowManager
    private lateinit var params: WindowManager.LayoutParams

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!canDraw(this)) { stopSelf(); return }
        com.gabriel.thordex.data.Sprites.init(this)
        wm = getSystemService(WindowManager::class.java)
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24; y = 160
        }
        val o = OverlayOwner().also { it.start() }
        owner = o
        val cv = ComposeView(this).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent { OverlayContent(onDrag = ::moveBy, onOpenApp = ::openApp, onClose = ::stopSelf) }
        }
        view = cv
        wm.addView(cv, params)
    }

    private fun moveBy(dx: Float, dy: Float) {
        val v = view ?: return
        params.x = (params.x + dx.toInt()).coerceAtLeast(0)
        params.y = (params.y + dy.toInt()).coerceAtLeast(0)
        wm.updateViewLayout(v, params)
    }

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    override fun onDestroy() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        owner?.stop()
        super.onDestroy()
    }

    /** Dono de ciclo de vida mínimo para hospedar Compose numa janela de serviço. */
    private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
        fun start() {
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }
        fun stop() { registry.currentState = Lifecycle.State.DESTROYED }
    }
}

/** Lupa: com o OCR desligado, liga; com ele ligado, lê a tela na hora. Ciano = OCR ligado. */
@Composable
private fun ScanButton(running: Boolean, onClick: () -> Unit) {
    val ring = if (running) C.cyan else C.text
    Box(
        Modifier.size(40.dp).background(C.bg, CircleShape).border(2.dp, ring, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
            val stroke = 2.5.dp.toPx()
            val r = size.minDimension * 0.32f
            val c = androidx.compose.ui.geometry.Offset(size.width * 0.42f, size.height * 0.42f)
            drawCircle(color = ring, radius = r, center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
            drawLine(
                color = ring, strokeWidth = stroke,
                start = androidx.compose.ui.geometry.Offset(c.x + r * 0.72f, c.y + r * 0.72f),
                end = androidx.compose.ui.geometry.Offset(size.width * 0.92f, size.height * 0.92f),
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
        }
    }
}

private data class OverlayData(val rec: Recommendation, val weak: List<Pair<String, Double>>, val versionGroup: String)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverlayContent(onDrag: (Float, Float) -> Unit, onOpenApp: () -> Unit, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val event by OcrBus.events.collectAsState()
    val running by OcrBus.running.collectAsState()
    var expanded by remember { mutableStateOf(false) }

    val data by produceState<OverlayData?>(null, event) {
        val e = event ?: return@produceState
        value = withContext(Dispatchers.IO) {
            val ref = RefDb.get(ctx)
            val player = PlayerDb.get(ctx)
            val version = ref.version(player.currentVersionId)
            ref.championsMode = version.versionGroup == "champions"
            val rules = GameRules.forGeneration(version.generation, player.ruleOverrides(version.id))
            val recommender = Recommender(ref)
            val level = e.level ?: if (ref.championsMode) 50 else player.team(version.id).map { it.level }.average().takeIf { !it.isNaN() }?.toInt() ?: 10
            val rec = recommender.recommend(version, rules, e.speciesId, level, player.team(version.id))
            val weak = ref.typesInGeneration(version.generation)
                .filter { rules.fairyType || it != "fairy" }
                .map { it to recommender.effectiveness(it, rec.enemy, rules) }
                .filter { it.second > 1.0 }
                .sortedByDescending { it.second }
            OverlayData(rec, weak, version.versionGroup)
        }
    }

    val drag = Modifier.pointerInput(Unit) {
        detectDragGestures { change, amount -> change.consume(); onDrag(amount.x, amount.y) }
    }

    if (!expanded) {
        // bolha + botão de lupa (liga o OCR / lê a tela agora)
        Row(drag, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier.size(60.dp).background(C.red, CircleShape).border(3.dp, C.text, CircleShape).clickable { expanded = true },
                contentAlignment = Alignment.Center,
            ) {
                val d = data
                if (d != null) PokeSprite(d.rec.enemy.speciesId, d.versionGroup, 44)
                else Box(Modifier.size(22.dp).background(if (running) C.cyan else C.muted, CircleShape))
            }
            ScanButton(running) { OcrStartActivity.launch(ctx) }
        }
        return
    }

    // painel aberto
    Column(
        drag.width(300.dp).background(C.bg.copy(alpha = 0.94f), RoundedCornerShape(16.dp)).border(2.dp, C.red, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ThorDex", color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ScanButton(running) { OcrStartActivity.launch(ctx) }
            Text("App", color = C.cyan, fontSize = 12.sp, modifier = Modifier.clickable { onOpenApp() }.padding(6.dp))
            Text("—", color = C.text, fontSize = 16.sp, modifier = Modifier.clickable { expanded = false }.padding(6.dp))
            Text("✕", color = C.muted, fontSize = 14.sp, modifier = Modifier.clickable { onClose() }.padding(6.dp))
        }
        val d = data
        if (d == null) {
            Text(if (running) "Waiting for a battle… tap the magnifier to scan now." else "Live OCR is off. Tap the magnifier to start it.", color = C.muted, fontSize = 12.sp)
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PokeSprite(d.rec.enemy.speciesId, d.versionGroup, 48)
            Column {
                Text(d.rec.enemy.name, color = C.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Lv. ${d.rec.enemyLevel} · " + d.rec.enemy.types.joinToString(" / ") { cap(it) }, color = C.muted, fontSize = 11.sp)
            }
        }
        if (d.weak.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            d.weak.forEach { (t, m) -> Pill("${cap(t)} ${fmtMult(m)}×", C.orange, size = 11.sp) }
        }
        val top = d.rec.ranking.firstOrNull()
        if (top == null) Text("Add your team in the app to get a recommendation.", color = C.muted, fontSize = 12.sp)
        else Column(Modifier.background(C.card, RoundedCornerShape(10.dp)).border(1.dp, C.yellow, RoundedCornerShape(10.dp)).padding(8.dp)) {
            Text("Send ${top.mon.name}" + (top.bestMove?.let { " · $it" } ?: ""), color = C.yellow, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(top.reasons.take(3).joinToString(" · ") { it.first }, color = C.text, fontSize = 11.sp)
            d.rec.ranking.drop(1).take(2).forEach { c ->
                Text("${c.mon.name}: ${c.bestMove ?: "no moves"} (%.1f)".format(c.score), color = C.muted, fontSize = 11.sp, modifier = Modifier.alpha(0.9f))
            }
        }
    }
}
