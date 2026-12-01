package com.example.lightexplorer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.format.Formatter
import android.view.Menu
import android.view.MenuItem
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.lightexplorer.databinding.ActivityMainBinding
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class MainActivity : AppCompatActivity() {

    private sealed interface Mode {
        data object Browse : Mode
        data class Category(val cat: FileCategory) : Mode
        data class Search(val query: String) : Mode
    }

    private lateinit var b: ActivityMainBinding
    private lateinit var adapter: FileAdapter

    private val storageRoot: File = Environment.getExternalStorageDirectory()
    private var currentDir: File = storageRoot
    private var mode: Mode = Mode.Browse
    private var grid = false
    private var clipboard: List<File> = emptyList()
    private var clipboardIsMove = false

    private val legacyPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.all { it }) refresh() else toast(getString(R.string.permission_denied))
    }

    private val allFilesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Environment.isExternalStorageManager()) refresh() else toast(getString(R.string.permission_denied))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)

        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        setSupportActionBar(b.toolbar)

        adapter = FileAdapter(onClick = ::onItemClick, onLong = ::onItemLong)
        b.recycler.adapter = adapter
        applyLayoutManager()

        // Category shortcuts (like the home screen chips in the design)
        FileCategory.values().forEach { cat -> addChip(cat.label) { setMode(Mode.Category(cat)) } }
        addChip("Downloads") { navigate(File(storageRoot, "Download")) }

        b.searchBox.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val q = v.text.toString().trim()
                setMode(if (q.isEmpty()) Mode.Browse else Mode.Search(q))
            }
            true
        }

        b.fabPaste.setOnClickListener { pasteHere() }
        b.btnCopy.setOnClickListener {
            clipboard = adapter.selectedFiles()
            clipboardIsMove = false
            adapter.clearSelection()
            toast("Copied ${clipboard.size} item(s). Open a folder and tap +")
            renderChrome()
        }
        b.btnMove.setOnClickListener {
            clipboard = adapter.selectedFiles()
            clipboardIsMove = true
            adapter.clearSelection()
            toast("Moving ${clipboard.size} item(s). Open a folder and tap +")
            renderChrome()
        }
        b.btnRename.setOnClickListener {
            val one = adapter.selectedFiles().singleOrNull()
            if (one == null) toast("Select exactly one item") else askRename(one)
        }
        b.btnDelete.setOnClickListener {
            val files = adapter.selectedFiles()
            AlertDialog.Builder(this)
                .setMessage("Delete ${files.size} item(s)? This cannot be undone.")
                .setPositiveButton("Delete") { _, _ -> runIo("Deleted") { files.forEach { FileOps.delete(it) } } }
                .setNegativeButton("Cancel", null)
                .show()
        }
        b.btnZip.setOnClickListener {
            val files = adapter.selectedFiles()
            val dir = workDir()
            runIo("Created archive") { FileOps.zip(files, FileOps.uniqueTarget(dir, "Archive.zip")) }
        }
        b.btnUnzip.setOnClickListener {
            val zips = adapter.selectedFiles().filter { it.extension.equals("zip", ignoreCase = true) }
            if (zips.isEmpty()) {
                toast("Select .zip file(s) first")
            } else {
                val dir = workDir()
                runIo("Extracted") {
                    zips.forEach { z ->
                        val target = FileOps.uniqueTarget(dir, z.nameWithoutExtension)
                        target.mkdirs()
                        FileOps.unzip(z, target)
                    }
                }
            }
        }
        b.btnShare.setOnClickListener { Opener.share(this, adapter.selectedFiles()) }
        b.btnClear.setOnClickListener { adapter.clearSelection(); renderChrome() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val parent = currentDir.parentFile
                when {
                    adapter.selectedFiles().isNotEmpty() -> { adapter.clearSelection(); renderChrome() }
                    mode != Mode.Browse -> { b.searchBox.setText(""); setMode(Mode.Browse) }
                    currentDir != storageRoot && parent != null -> navigate(parent)
                    else -> { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
                }
            }
        })

        checkPermissionAndLoad()
    }

    // ---------- Menu ----------

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_search -> {
            b.searchBox.isVisible = !b.searchBox.isVisible
            if (b.searchBox.isVisible) b.searchBox.requestFocus()
            true
        }
        R.id.action_view -> {
            grid = !grid
            adapter.setGrid(grid)
            applyLayoutManager()
            true
        }
        R.id.action_new_folder -> {
            askText("New folder", "") { name -> runIo("Folder created") { File(workDir(), name).mkdirs() } }
            true
        }
        R.id.action_network -> {
            startActivity(Intent(this, ConnectionsActivity::class.java))
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    // ---------- Permissions & loading ----------

    private fun checkPermissionAndLoad() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                refresh()
            } else {
                allFilesLauncher.launch(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
                )
            }
        } else {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                refresh()
            } else {
                legacyPermissionLauncher.launch(
                    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                )
            }
        }
    }

    private fun refresh() {
        renderChrome()
        lifecycleScope.launch {
            b.loading.isVisible = true
            val items = withContext(Dispatchers.IO) {
                when (val m = mode) {
                    Mode.Browse -> FileRepository.list(currentDir)
                    is Mode.Category -> FileRepository.search(storageRoot) { m.cat.matches(it) }
                    is Mode.Search -> FileRepository.search(storageRoot) { it.name.contains(m.query, ignoreCase = true) }
                }
            }
            b.loading.isVisible = false
            adapter.submitList(items)
            b.emptyText.isVisible = items.isEmpty()
        }
    }

    // ---------- Navigation ----------

    private fun navigate(dir: File) {
        mode = Mode.Browse
        currentDir = dir
        adapter.clearSelection()
        refresh()
    }

    private fun setMode(m: Mode) {
        mode = m
        adapter.clearSelection()
        refresh()
    }

    private fun workDir(): File = if (mode == Mode.Browse) currentDir else storageRoot

    private fun applyLayoutManager() {
        b.recycler.layoutManager = if (grid) GridLayoutManager(this, 3) else LinearLayoutManager(this)
    }

    private fun addChip(label: String, onClick: () -> Unit) {
        val chip = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = label
            isAllCaps = false
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = 12 }
        }
        b.categoryRow.addView(chip)
    }

    // ---------- Item interaction ----------

    private fun onItemClick(item: FileItem) {
        if (adapter.selectedFiles().isNotEmpty()) {
            adapter.toggle(item.file)
            renderChrome()
        } else if (item.isDirectory) {
            navigate(item.file)
        } else {
            Opener.open(this, item.file)
        }
    }

    private fun onItemLong(item: FileItem) {
        adapter.toggle(item.file)
        renderChrome()
    }

    private fun pasteHere() {
        val dest = workDir()
        val sources = clipboard
        val move = clipboardIsMove
        clipboard = emptyList()
        runIo("Pasted ${sources.size} item(s)") {
            sources.forEach { src ->
                if (dest.canonicalPath.startsWith(src.canonicalPath)) {
                    throw IOException("Cannot paste a folder into itself")
                }
                val target = FileOps.uniqueTarget(dest, src.name)
                if (move) FileOps.move(src, target) else FileOps.copy(src, target)
            }
        }
    }

    private fun askRename(f: File) {
        askText("Rename", f.name) { newName ->
            runIo("Renamed") {
                if (!f.renameTo(File(f.parentFile, newName))) throw IOException("Could not rename")
            }
        }
    }

    private fun askText(title: String, initial: String, onOk: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(initial)
            setSingleLine(true)
            setPadding(48, 32, 48, 32)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onOk)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Runs a blocking file operation off the main thread, then reports and refreshes. */
    private fun runIo(done: String, work: () -> Unit) {
        lifecycleScope.launch {
            runCatching { withContext(Dispatchers.IO) { work() } }
                .onSuccess { toast(done) }
                .onFailure { toast("Failed: ${it.message}") }
            adapter.clearSelection()
            refresh()
        }
    }

    // ---------- Chrome (toolbar, storage card, breadcrumb, selection bar) ----------

    private fun renderChrome() {
        b.toolbar.title = when (val m = mode) {
            Mode.Browse -> "Light Explorer"
            is Mode.Category -> m.cat.label
            is Mode.Search -> "Search: ${m.query}"
        }
        b.toolbar.subtitle = if (mode == Mode.Browse) currentDir.absolutePath else null
        renderCrumbs()
        renderStorage()

        val hasSelection = adapter.selectedFiles().isNotEmpty()
        b.selectionBar.isVisible = hasSelection
        b.fabPaste.isVisible = clipboard.isNotEmpty() && mode == Mode.Browse
        b.storageCard.isVisible = mode == Mode.Browse && currentDir == storageRoot && !hasSelection
    }

    private fun renderStorage() {
        val (total, free) = FileRepository.storage(storageRoot)
        val used = total - free
        val pct = if (total > 0) (used * 100 / total).toInt() else 0
        b.storageRing.progress = pct
        b.storagePercent.text = "$pct%"
        b.storageText.text = "${Formatter.formatFileSize(this, used)} of ${Formatter.formatFileSize(this, total)} used"
    }

    private fun renderCrumbs() {
        b.crumbScroll.isVisible = mode == Mode.Browse
        b.crumbs.removeAllViews()
        if (mode != Mode.Browse) return
        val segments = generateSequence(currentDir) { if (it == storageRoot) null else it.parentFile }
            .toList()
            .reversed()
        segments.forEachIndexed { i, dir ->
            val label = if (dir == storageRoot) "Storage" else dir.name
            val tv = TextView(this).apply {
                text = if (i == 0) label else " › $label"
                textSize = 14f
                setPadding(12, 16, 12, 16)
                setTextColor(ContextCompat.getColor(this@MainActivity,
                    if (dir == currentDir) R.color.text_primary else R.color.text_secondary))
                setOnClickListener { navigate(dir) }
            }
            b.crumbs.addView(tv)
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
