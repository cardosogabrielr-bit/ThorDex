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
import android.util.DisplayMetrics
import android.view.Display
import com.gabriel.thordex.data.RefDb
import com.gabriel.thordex.logic.NameMatcher
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captura a tela principal (de cima) do Thor com MediaProjection e roda OCR offline (ML Kit)
 * cerca de 1,5 vez por segundo. Os eventos vão para o OcrBus.
 */
class CaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "stop"
        private const val CHANNEL = "ocr"
        private const val NOTIF_ID = 42
        private const val INTERVAL_MS = 650L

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
    private var recognizer: TextRecognizer? = null
    private var parser: OcrParser? = null
    private val busy = AtomicBoolean(false)
    private var lastRun = 0L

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
            .setContentText("Reading the top screen for Pokémon")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(NOTIF_ID, n)
    }

    private fun setup(code: Int, data: Intent) {
        val ref = RefDb.get(this)
        parser = OcrParser(NameMatcher(ref.speciesNames))
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = mpm.getMediaProjection(code, data)
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, null)

        // Tela principal (de cima) = display padrão
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        // metade da resolução já é suficiente para o texto dos jogos e economiza bateria
        val w = metrics.widthPixels / 2
        val h = metrics.heightPixels / 2

        val t = HandlerThread("ocr-capture").also { it.start() }
        thread = t
        val handler = Handler(t.looper)
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        r.setOnImageAvailableListener({ ir ->
            val img = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastRun < INTERVAL_MS || busy.get()) return@setOnImageAvailableListener
                lastRun = now
                val plane = img.planes[0]
                val pixelStride = plane.pixelStride
                val rowPadding = plane.rowStride - pixelStride * img.width
                val full = Bitmap.createBitmap(img.width + rowPadding / pixelStride, img.height, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(plane.buffer)
                val bmp = if (full.width != img.width) Bitmap.createBitmap(full, 0, 0, img.width, img.height).also { full.recycle() } else full
                recognize(bmp)
            } finally {
                img.close()
            }
        }, handler)

        virtualDisplay = mp.createVirtualDisplay(
            "thordex-ocr", w, h, metrics.densityDpi / 2,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler
        )
        OcrBus.running.value = true
        OcrBus.status.value = "Live OCR on"
    }

    private fun recognize(bmp: Bitmap) {
        val rec = recognizer ?: return
        busy.set(true)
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
                parser?.parse(lines)?.let { OcrBus.emit(it) }
            }
            .addOnCompleteListener {
                bmp.recycle()
                busy.set(false)
            }
    }

    override fun onDestroy() {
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
