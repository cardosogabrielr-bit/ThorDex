package com.gabriel.thordex.ocr

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
        private const val CHANNEL = "ocr"
        private const val NOTIF_ID = 42

        fun start(context: Context, resultCode: Int, data: Intent) {
            val i = Intent(context, CaptureService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            context.startForegroundService(i)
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
    private var lastSignature: IntArray? = null
    private var lastChangeAt = 0L
    private var lastEventAt = 0L
    private var stopped = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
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
        } catch (t: Throwable) {
            OcrBus.status.value = "OCR error: ${t.message}"
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Live OCR", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("ThorDex")
            .setContentText("Reading the game screen for Pokémon")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
        startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
    }

    private fun setup(code: Int, data: Intent) {
        val ref = RefDb.get(this)
        parser = OcrParser(NameMatcher(ref.speciesNames))
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        power = getSystemService(PowerManager::class.java)

        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = mpm.getMediaProjection(code, data)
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
        val thermal = power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
        if (thermal >= PowerManager.THERMAL_STATUS_SEVERE) d *= 3
        else if (thermal >= PowerManager.THERMAL_STATUS_MODERATE) d *= 2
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
        if (!changed && now - lastChangeAt > 2_000) {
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
                parser?.parse(lines)?.let {
                    OcrBus.source.value = "screen"
                    OcrBus.emit(it)
                    lastEventAt = System.currentTimeMillis()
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
