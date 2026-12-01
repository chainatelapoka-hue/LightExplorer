package com.example.lightexplorer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.lightexplorer.databinding.ActivityImageViewerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ImageViewerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATH = "path"
        private const val MAX_SIDE = 2048
    }

    private lateinit var b: ActivityImageViewerBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityImageViewerBinding.inflate(layoutInflater)
        setContentView(b.root)

        val path = intent.getStringExtra(EXTRA_PATH)
        if (path == null) { finish(); return }
        val file = File(path)
        b.fileTitle.text = file.name

        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) { decode(file) }
            if (bmp != null) {
                b.image.setImageBitmap(bmp)
            } else {
                Toast.makeText(this@ImageViewerActivity, "Cannot preview this image", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Decodes at reduced size so large photos don't exhaust memory on older phones. */
    private fun decode(f: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_SIDE || bounds.outHeight / (sample * 2) >= MAX_SIDE) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
