package com.gabriel.thordex.ocr

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/**
 * Tela invisível usada pelo widget flutuante para ligar o OCR sem abrir o app.
 * O Android só deixa pedir a captura de tela a partir de uma Activity; com a permissão permanente
 * (PROJECT_MEDIA liberado via adb) o pedido é aprovado na hora, sem diálogo.
 */
class OcrStartActivity : Activity() {

    companion object {
        private const val REQ = 7
        fun launch(context: Context) {
            context.startActivity(Intent(context, OcrStartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (OcrBus.running.value) { CaptureService.scanNow(this); finish(); return }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ && resultCode == RESULT_OK && data != null) CaptureService.start(this, resultCode, data)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
