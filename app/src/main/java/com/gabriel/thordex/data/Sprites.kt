package com.gabriel.thordex.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.util.zip.ZipFile

/**
 * Sprites offline (PokeAPI/sprites), num único sprites.zip dentro do APK.
 * Pastas: default/ (todos os Pokémon) e uma por jogo clássico (red-blue, crystal, firered-leafgreen…).
 */
object Sprites {
    private const val ASSET = "sprites.zip"
    private const val FILE_NAME = "sprites_v1.zip"
    private var zip: ZipFile? = null
    private val cache = LruCache<String, Bitmap>(256)

    /** Jogos que têm sprites próprios; Black 2/White 2 usam os de Black/White. */
    private val alias = mapOf("black-2-white-2" to "black-white")

    @Synchronized
    fun init(context: Context) {
        if (zip != null) return
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) {
            context.filesDir.listFiles()?.filter { it.name.startsWith("sprites_v") }?.forEach { it.delete() }
            val tmp = File(context.filesDir, "$FILE_NAME.tmp")
            context.assets.open(ASSET).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(file)
        }
        zip = ZipFile(file)
    }

    /** Sprite do jogo, se existir; senão o padrão. */
    fun get(versionGroup: String?, speciesId: Int): Bitmap? {
        val z = zip ?: return null
        val folder = versionGroup?.let { alias[it] ?: it }
        val key = "$folder/$speciesId"
        cache.get(key)?.let { return it }
        val entry = (folder?.let { z.getEntry("./$it/$speciesId.png") ?: z.getEntry("$it/$speciesId.png") })
            ?: z.getEntry("./default/$speciesId.png") ?: z.getEntry("default/$speciesId.png")
            ?: return null
        val bmp = z.getInputStream(entry).use { BitmapFactory.decodeStream(it) } ?: return null
        cache.put(key, bmp)
        return bmp
    }
}
