package com.gabriel.thordex.ocr

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.util.DisplayMetrics
import android.view.Display
import com.gabriel.thordex.data.PlayerDb
import com.gabriel.thordex.data.RefDb
import com.gabriel.thordex.logic.BattleSummary
import com.gabriel.thordex.logic.NameMatcher
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.abs

/**
 * Captura a tela principal (de cima) com MediaProjection e roda OCR offline (ML Kit).
 *
 * Economia de bateria:
 * - a captura fica DESLIGADA entre leituras: o VirtualDisplay só recebe a superfície do ImageReader
 *   no instante da leitura (em vez de 120 quadros/s descartados);
 * - antes do OCR, compara uma miniatura com a anterior e pula a leitura se a tela não mudou;
 * - ritmo adaptativo: rápido logo após uma mudança/batalha, lento quando a tela está parada;
 * - pausa com a tela apagada e desacelera quando o aparelho esquenta.
 */
class CaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "stop"
        const val ACTION_PAUSE = "pause"
        const val ACTION_SCAN = "scan"
        const val ACTION_CAUGHT = "caught"
        const val EXTRA_SPECIES = "species"
        private const val CHANNEL = "ocr"
        private const val CHANNEL_ALERT = "ocr_alerts"
        private const val NOTIF_ID = 42
        private const val ALERT_ID = 43

        fun start(context: Context, resultCode: Int, data: Intent) {
            val i = Intent(context, CaptureService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            context.startForegroundService(i)
        }

        /** Lê a tela agora (botão de lupa do widget), mesmo se estiver pausado ou parado. */
        fun scanNow(context: Context) {
            context.startService(Intent(context, CaptureService::class.java).setAction(ACTION_SCAN))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, CaptureService::class.java).setAction(ACTION_STOP))
        }
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var recognizer: TextRecognizer? = null
    private var parser: OcrParser? = null
    private var power: PowerManager? = null

    @Volatile private var waitingFrame = false
    /** próxima leitura ignora a comparação de tela (pedido manual pela lupa) */
    @Volatile private var forceNext = false
    private var lastSignature: IntArray? = null
    private var lastChangeAt = 0L
    private var lastEventAt = 0L
    private var stopped = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_SCAN -> {
                if (projection != null) handler?.post {
                    OcrBus.paused.value = false
                    forceNext = true
                    handler?.removeCallbacksAndMessages(null)
                    requestFrame()
                }
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                OcrBus.paused.value = !OcrBus.paused.value
                lastSummary?.let { s -> handler?.post { showBattle(s, popup = false) } } ?: refreshIdle()
                return START_NOT_STICKY
            }
            ACTION_CAUGHT -> {
                val sp = intent.getIntExtra(EXTRA_SPECIES, -1)
                if (sp > 0) handler?.post {
                    val player = PlayerDb.get(this)
                    player.setCaught(player.currentVersionId, sp, true, "notification")
                    OcrBus.dexTick.value++
                    lastEvent?.let { e -> showBattle(BattleSummary.build(this, e.speciesId, e.level, e.kind == OcrEvent.Kind.WILD_APPEARED), popup = false) }
                }
                return START_NOT_STICKY
            }
        }
        if (projection != null) return START_NOT_STICKY // já rodando
        startInForeground()

        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java) else intent?.getParcelableExtra(EXTRA_DATA)
        if (code != Activity.RESULT_OK || data == null) {
            OcrBus.status.value = "Screen capture not allowed"
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            setup(code, data)
            forceNext = true
        } catch (t: Throwable) {
            OcrBus.status.value = "OCR error: ${t.message}"
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private var lastSummary: BattleSummary? = null
    private var lastEvent: OcrEvent? = null

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Live OCR", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ALERT, "New Pokémon pop-up", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Short pop-up at the top of the screen when a new Pokémon is identified"
            setSound(null, null)
            enableVibration(false)
        })
        val first = baseBuilder().setContentTitle("ThorDex · Live OCR").setContentText("Waiting for a battle…").build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(NOTIF_ID, first)
    }

    private fun pending(action: String, req: Int, species: Int? = null): PendingIntent =
        PendingIntent.getService(this, req, Intent(this, CaptureService::class.java).setAction(action).apply { species?.let { putExtra(EXTRA_SPECIES, it) } },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(this, 1, Intent(this, com.gabriel.thordex.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun baseBuilder(channel: String = CHANNEL): Notification.Builder =
        Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentIntent(openApp())
            .setColor(0xFFC8102E.toInt())
            .addAction(Notification.Action.Builder(null, "Open", openApp()).build())

    private fun refreshIdle() {
        val n = baseBuilder()
            .setContentTitle(if (OcrBus.paused.value) "ThorDex · OCR paused" else "ThorDex · Live OCR")
            .setContentText(if (OcrBus.paused.value) "Tap Resume to keep reading the game" else "Waiting for a battle…")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, if (OcrBus.paused.value) "Resume OCR" else "Pause OCR", pending(ACTION_PAUSE, 2)).build())
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
    }

    /** Atualiza a notificação do OCR com o Pokémon atual e, se for novo, mostra o aviso no topo. */
    private fun showBattle(s: BattleSummary, popup: Boolean) {
        val player = PlayerDb.get(this)
        if (!player.notifyCurrent) { refreshIdle(); return }
        val sprite = com.gabriel.thordex.data.Sprites.get(s.versionGroup, s.speciesId)?.let { Bitmap.createScaledBitmap(it, 192, 192, false) }
        val big = Notification.BigTextStyle().bigText((listOf(s.headline) + s.details).joinToString("\n"))
        val nm = getSystemService(NotificationManager::class.java)
        val main = baseBuilder()
            .setContentTitle(s.title + if (OcrBus.paused.value) " · paused" else "")
            .setContentText(s.headline)
            .setStyle(big)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply { if (sprite != null) setLargeIcon(sprite) }
            .addAction(Notification.Action.Builder(null, "Mark caught", pending(ACTION_CAUGHT, 3, s.speciesId)).build())
            .addAction(Notification.Action.Builder(null, if (OcrBus.paused.value) "Resume OCR" else "Pause OCR", pending(ACTION_PAUSE, 2)).build())
            .build()
        nm.notify(NOTIF_ID, main)
        if (popup && player.popupNew) {
            val alert = baseBuilder(CHANNEL_ALERT)
                .setContentTitle(s.title)
                .setContentText(s.headline)
                .setStyle(Notification.BigTextStyle().bigText(s.headline))
                .setAutoCancel(true)
                .setTimeoutAfter(8_000)
                .setCategory(Notification.CATEGORY_STATUS)
                .apply { if (sprite != null) setLargeIcon(sprite) }
                .addAction(Notification.Action.Builder(null, "Mark caught", pending(ACTION_CAUGHT, 4, s.speciesId)).build())
                .build()
            nm.notify(ALERT_ID, alert)
        }
    }

    private fun setup(code: Int, data: Intent) {
        val ref = RefDb.get(this)
        parser = OcrParser(NameMatcher(ref.speciesNames))
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        power = getSystemService(PowerManager::class.java)

        val mpm = getSystemService(MediaProjectionManager::class.java)
        // API 36: getMediaProjection pode devolver null (permissão negada ou expirada)
        val mp = mpm.getMediaProjection(code, data) ?: run { stopSelf(); return }
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, null)

        // Tela principal (de cima no Thor; a única tela num aparelho comum) = display padrão
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        // 1/3 da resolução: o texto dos jogos continua legível e o OCR fica bem mais leve
        val w = (metrics.widthPixels / 3).coerceAtLeast(320)
        val h = (metrics.heightPixels / 3).coerceAtLeast(180)

        val t = HandlerThread("ocr-capture").also { it.start() }
        thread = t
        val hd = Handler(t.looper)
        handler = hd
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        r.setOnImageAvailableListener({ ir ->
            val img = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            if (!waitingFrame) { img.close(); return@setOnImageAvailableListener }
            waitingFrame = false
            // desliga a captura até a próxima leitura
            virtualDisplay?.surface = null
            val bmp = try {
                val plane = img.planes[0]
                val pixelStride = plane.pixelStride
                val rowPadding = plane.rowStride - pixelStride * img.width
                val full = Bitmap.createBitmap(img.width + rowPadding / pixelStride, img.height, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(plane.buffer)
                if (full.width != img.width) Bitmap.createBitmap(full, 0, 0, img.width, img.height).also { full.recycle() } else full
            } finally {
                img.close()
            }
            onFrame(bmp)
        }, hd)

        // começa SEM superfície: nenhum quadro é produzido até a primeira leitura
        virtualDisplay = mp.createVirtualDisplay(
            "thordex-ocr", w, h, metrics.densityDpi / 3,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, hd
        )
        OcrBus.running.value = true
        OcrBus.status.value = "Live OCR on"
        lastChangeAt = System.currentTimeMillis()
        schedule(300)
    }

    /** Intervalo base conforme o modo escolhido na aba Game. */
    private fun baseInterval(): Long = when (PlayerDb.get(this).ocrMode) {
        "fast" -> 450L
        "eco" -> 1500L
        else -> 800L
    }

    private fun nextDelay(): Long {
        val now = System.currentTimeMillis()
        var d = baseInterval()
        val idleFor = now - maxOf(lastChangeAt, lastEventAt)
        if (now - lastEventAt in 0..5_000) d *= 3          // acabou de identificar: espera a tela mudar
        else if (idleFor > 20_000) d *= 3                  // tela parada há um tempo (menu, pausa)
        if (Build.VERSION.SDK_INT >= 29) {
            val thermal = power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
            if (thermal >= PowerManager.THERMAL_STATUS_SEVERE) d *= 3
            else if (thermal >= PowerManager.THERMAL_STATUS_MODERATE) d *= 2
        }
        return d.coerceAtMost(6_000)
    }

    private fun schedule(delay: Long) {
        if (stopped) return
        handler?.postDelayed({ requestFrame() }, delay)
    }

    private fun requestFrame() {
        if (stopped) return
        if (power?.isInteractive == false || OcrBus.paused.value) {
            OcrBus.status.value = if (OcrBus.paused.value) "OCR paused" else "OCR waiting (screen off)"
            schedule(3_000)
            return
        }
        val r = reader ?: return
        waitingFrame = true
        virtualDisplay?.surface = r.surface
        // garantia: se nenhum quadro chegar (tela estática pode não gerar quadros), tenta de novo
        handler?.postDelayed({
            if (waitingFrame) {
                waitingFrame = false
                virtualDisplay?.surface = null
                schedule(nextDelay())
            }
        }, 1_000)
    }

    private fun onFrame(bmp: Bitmap) {
        val sig = signature(bmp)
        val prev = lastSignature
        lastSignature = sig
        val now = System.currentTimeMillis()
        val changed = prev == null || diff(prev, sig) > 3.0
        if (changed) lastChangeAt = now
        // tela igual à última leitura: não roda o OCR
        val forced = forceNext
        forceNext = false
        if (forced) OcrBus.status.value = "Scanning…"
        if (!forced && !changed && now - lastChangeAt > 2_000) {
            bmp.recycle()
            OcrBus.status.value = "Live OCR on · idle"
            schedule(nextDelay())
            return
        }
        recognize(bmp)
    }

    /** Miniatura 32x18 em tons de cinza, para detectar se a tela mudou. */
    private fun signature(bmp: Bitmap): IntArray {
        val small = Bitmap.createScaledBitmap(bmp, 32, 18, true)
        val px = IntArray(32 * 18)
        small.getPixels(px, 0, 32, 0, 0, 32, 18)
        if (small != bmp) small.recycle()
        return IntArray(px.size) { i ->
            val c = px[i]
            ((c shr 16 and 0xFF) * 30 + (c shr 8 and 0xFF) * 59 + (c and 0xFF) * 11) / 100
        }
    }

    private fun diff(a: IntArray, b: IntArray): Double {
        var s = 0L
        for (i in a.indices) s += abs(a[i] - b[i])
        return s.toDouble() / a.size
    }

    private fun recognize(bmp: Bitmap) {
        val rec = recognizer ?: return
        val h = bmp.height.toFloat()
        val w = bmp.width.toFloat()
        rec.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { result ->
                val lines = result.textBlocks.flatMap { b -> b.lines }.map { l ->
                    val box = l.boundingBox
                    OcrLine(
                        text = l.text,
                        centerY = if (box != null) box.exactCenterY() / h else 0.5f,
                        centerX = if (box != null) box.exactCenterX() / w else 0.5f,
                    )
                }
                OcrBus.lastText.value = lines.joinToString(" · ") { it.text }.take(300)
                OcrBus.status.value = "Live OCR on"
                parser?.parse(lines)?.let { ev ->
                    OcrBus.source.value = "screen"
                    lastEventAt = System.currentTimeMillis()
                    if (OcrBus.emit(ev) && ev.kind != OcrEvent.Kind.CAUGHT) {
                        lastEvent = ev
                        handler?.post {
                            runCatching {
                                val s = BattleSummary.build(this, ev.speciesId, ev.level, ev.kind == OcrEvent.Kind.WILD_APPEARED)
                                lastSummary = s
                                showBattle(s, popup = true)
                            }
                        }
                    }
                }
            }
            .addOnCompleteListener {
                bmp.recycle()
                schedule(nextDelay())
            }
    }

    override fun onDestroy() {
        stopped = true
        handler?.removeCallbacksAndMessages(null)
        virtualDisplay?.release()
        reader?.close()
        projection?.stop()
        recognizer?.close()
        thread?.quitSafely()
        OcrBus.running.value = false
        OcrBus.status.value = "OCR off"
        super.onDestroy()
    }
}
