package com.example.lightexplorer

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.lightexplorer.databinding.ActivityTextViewerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class TextViewerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATH = "path"
        private const val MAX_BYTES = 512 * 1024
    }

    private lateinit var b: ActivityTextViewerBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityTextViewerBinding.inflate(layoutInflater)
        setContentView(b.root)

        val path = intent.getStringExtra(EXTRA_PATH)
        if (path == null) { finish(); return }
        val file = File(path)
        b.fileTitle.text = file.name

        lifecycleScope.launch {
            val (text, truncated) = withContext(Dispatchers.IO) { readHead(file) }
            b.content.text = if (truncated) "$text\n\n… file truncated to the first 512 KB" else text
        }
    }

    private fun readHead(f: File): Pair<String, Boolean> = f.inputStream().use { s ->
        val buf = ByteArray(MAX_BYTES)
        var total = 0
        while (total < MAX_BYTES) {
            val r = s.read(buf, total, MAX_BYTES - total)
            if (r < 0) break
            total += r
        }
        String(buf, 0, total, Charsets.UTF_8) to (f.length() > MAX_BYTES)
    }
}
