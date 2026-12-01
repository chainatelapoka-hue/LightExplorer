package com.example.lightexplorer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Loads small thumbnails for images and videos. Cache is a fraction of app memory. */
object ThumbnailLoader {

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun load(file: File, view: ImageView, fallbackRes: Int) {
        view.tag = file.path
        cache.get(file.path)?.let { view.setImageBitmap(it); return }
        view.setImageResource(fallbackRes)
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { decode(file) } ?: return@launch
            cache.put(file.path, bmp)
            if (view.tag == file.path) view.setImageBitmap(bmp)
        }
    }

    private fun decode(file: File): Bitmap? {
        val ext = file.extension.lowercase()
        return try {
            when (ext) {
                in Ext.image -> {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.path, bounds)
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
                    }
                    BitmapFactory.decodeFile(file.path, opts)
                }
                in Ext.video -> MediaMetadataRetriever().run {
                    try {
                        setDataSource(file.path)
                        getFrameAtTime(0)
                    } finally {
                        release()
                    }
                }
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun sampleSize(w: Int, h: Int): Int {
        var s = 1
        while (w / (s * 2) >= 160 && h / (s * 2) >= 160) s *= 2
        return s
    }
}
