package com.example.lightexplorer

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.lightexplorer.databinding.ActivityRemoteBrowserBinding
import com.example.lightexplorer.databinding.ItemFileBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class RemoteBrowserActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_INDEX = "index"
    }

    private lateinit var b: ActivityRemoteBrowserBinding
    private lateinit var cfg: ConnectionConfig
    private var source: RemoteSource? = null
    private var path = ""
    private val adapter = RemoteAdapter(::onItem)

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) upload(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityRemoteBrowserBinding.inflate(layoutInflater)
        setContentView(b.root)

        val found = ConnectionStore.all(this).getOrNull(intent.getIntExtra(EXTRA_INDEX, -1))
        if (found == null) { finish(); return }
        cfg = found

        b.recycler.layoutManager = LinearLayoutManager(this)
        b.recycler.adapter = adapter
        b.fabUpload.setOnClickListener { picker.launch(arrayOf("*/*")) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (path.isNotEmpty()) {
                    path = path.substringBeforeLast('/', "")
                    load()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        lifecycleScope.launch {
            runCatching { withContext(Dispatchers.IO) { openRemote(cfg) } }
                .onSuccess { source = it; load() }
                .onFailure { toast("Connection failed: ${it.message}"); finish() }
        }
    }

    private fun load() {
        val src = source ?: return
        val dir = path
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    src.list(dir).sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
                }
            }.onSuccess { items ->
                b.pathText.text = "${cfg.name} / $dir"
                adapter.submitList(items)
                b.emptyText.isVisible = items.isEmpty()
            }.onFailure { toast("Failed: ${it.message}") }
        }
    }

    private fun onItem(e: RemoteEntry) {
        if (e.isDir) {
            path = e.path
            load()
        } else {
            download(e)
        }
    }

    private fun download(e: RemoteEntry) {
        val src = source ?: return
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val dir = File(cacheDir, "remote").apply { mkdirs() }
                    val f = File(dir, e.name)
                    FileOutputStream(f).use { src.read(e.path, it) }
                    f
                }
            }.onSuccess { Opener.open(this@RemoteBrowserActivity, it) }
                .onFailure { toast("Download failed: ${it.message}") }
        }
    }

    private fun upload(uri: Uri) {
        val src = source ?: return
        val dir = path
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val name = contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (c.moveToFirst() && i >= 0) c.getString(i) else null
                    } ?: "upload.bin"
                    val input = contentResolver.openInputStream(uri) ?: throw IOException("Cannot open file")
                    input.use { src.write(joinPath(dir, name), it) }
                }
            }.onSuccess { toast("Uploaded"); load() }
                .onFailure { toast("Upload failed: ${it.message}") }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        val s = source
        if (s != null) Thread { s.close() }.start()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

private class RemoteAdapter(private val onClick: (RemoteEntry) -> Unit) :
    ListAdapter<RemoteEntry, RemoteAdapter.VH>(object : DiffUtil.ItemCallback<RemoteEntry>() {
        override fun areItemsTheSame(a: RemoteEntry, b: RemoteEntry) = a.path == b.path
        override fun areContentsTheSame(a: RemoteEntry, b: RemoteEntry) = a == b
    }) {

    class VH(val b: ItemFileBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemFileBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val e = getItem(position)
        holder.b.fileName.text = e.name
        holder.b.fileMeta.text =
            if (e.isDir) "Folder" else Formatter.formatFileSize(holder.itemView.context, e.size)
        holder.b.fileIcon.setImageResource(if (e.isDir) R.drawable.ic_folder else R.drawable.ic_file)
        holder.itemView.setOnClickListener { onClick(e) }
    }
}
