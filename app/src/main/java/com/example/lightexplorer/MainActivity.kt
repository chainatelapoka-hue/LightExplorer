package com.example.lightexplorer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.Formatter
import android.view.Menu
import android.view.MenuItem
import android.view.View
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
import com.example.lightexplorer.databinding.ItemFileBinding
import com.example.lightexplorer.databinding.ItemFolderCardBinding
import com.example.lightexplorer.databinding.ItemStorageBinding
import com.example.lightexplorer.databinding.ItemStorageMainBinding
import com.example.lightexplorer.databinding.RowCategoryBarBinding
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Date

class MainActivity : AppCompatActivity() {

    private sealed interface Mode {
        data object Browse : Mode
        data class Category(val cat: FileCategory) : Mode
        data class Search(val query: String) : Mode
    }

    private lateinit var b: ActivityMainBinding
    private lateinit var adapter: FileAdapter

    private val internalRoot: File = Environment.getExternalStorageDirectory()
    private var roots: List<StorageRoot> = emptyList()
    private var homeState: HomeState? = null
    /** null means the storage home screen. */
    private var currentDir: File? = null
    private var mode: Mode = Mode.Browse
    private var grid = false
    private var searchOpen = false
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

        FileCategory.values().forEach { cat -> addChip(cat.label) { setMode(Mode.Category(cat)) } }
        addChip("Downloads") { navigate(File(internalRoot, "Download")) }

        b.searchBox.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val q = v.text.toString().trim()
                setMode(if (q.isEmpty()) Mode.Browse else Mode.Search(q))
            }
            true
        }

        b.fabPaste.setOnClickListener {
            if (clipboard.isNotEmpty()) pasteHere() else askNewFolder()
        }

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
            val dir = needDir() ?: return@setOnClickListener
            val files = adapter.selectedFiles()
            runIo("Created archive") { FileOps.zip(files, FileOps.uniqueTarget(dir, "Archive.zip")) }
        }
        b.btnUnzip.setOnClickListener {
            val zips = adapter.selectedFiles().filter { it.extension.equals("zip", ignoreCase = true) }
            if (zips.isEmpty()) {
                toast("Select .zip file(s) first")
                return@setOnClickListener
            }
            val dir = needDir() ?: return@setOnClickListener
            runIo("Extracted") {
                zips.forEach { z ->
                    val target = FileOps.uniqueTarget(dir, z.nameWithoutExtension)
                    target.mkdirs()
                    FileOps.unzip(z, target)
                }
            }
        }
        b.btnShare.setOnClickListener { Opener.share(this, adapter.selectedFiles()) }
        b.btnClear.setOnClickListener { adapter.clearSelection(); renderChrome() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val dir = currentDir
                when {
                    adapter.selectedFiles().isNotEmpty() -> { adapter.clearSelection(); renderChrome() }
                    mode != Mode.Browse -> { b.searchBox.setText(""); setMode(Mode.Browse) }
                    dir == null -> { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
                    isVolumeRoot(dir) -> navigate(null)
                    dir.parentFile != null -> navigate(dir.parentFile)
                    else -> navigate(null)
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
            searchOpen = !searchOpen
            renderChrome()
            if (searchOpen) b.searchBox.requestFocus()
            true
        }
        R.id.action_view -> {
            grid = !grid
            adapter.setGrid(grid)
            applyLayoutManager()
            true
        }
        R.id.action_new_folder -> { askNewFolder(); true }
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
        roots = StorageRoots.detect(internalRoot)
        val dir = currentDir

        if (mode == Mode.Browse && dir == null) {
            adapter.submitList(emptyList())
            b.emptyText.isVisible = false
            renderChrome()
            lifecycleScope.launch {
                homeState = withContext(Dispatchers.IO) { HomeData.load(this@MainActivity, roots) }
                renderChrome()
            }
            return
        }

        renderChrome()
        lifecycleScope.launch {
            b.loading.isVisible = true
            val items = withContext(Dispatchers.IO) {
                when (val m = mode) {
                    Mode.Browse -> FileRepository.list(dir ?: internalRoot)
                    is Mode.Category -> searchAllRoots { m.cat.matches(it) }
                    is Mode.Search -> searchAllRoots { it.name.contains(m.query, ignoreCase = true) }
                }
            }
            b.loading.isVisible = false
            adapter.submitList(items)
            b.emptyText.isVisible = items.isEmpty()
        }
    }

    private fun searchAllRoots(match: (File) -> Boolean): List<FileItem> =
        roots.flatMap { FileRepository.search(it.root, 2000, match) }
            .sortedBy { it.name.lowercase() }
            .take(2000)

    // ---------- Navigation ----------

    private fun isVolumeRoot(dir: File) = roots.any { it.root == dir }

    private fun navigate(dir: File?) {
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

    /** Folder for paste, new folder, zip and unzip. Null on the storage home screen. */
    private fun workDir(): File? = if (mode == Mode.Browse) currentDir else internalRoot

    private fun needDir(): File? = workDir() ?: run {
        toast("Open a storage folder first")
        null
    }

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
        val dest = needDir() ?: return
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

    private fun askNewFolder() {
        val dir = needDir() ?: return
        askText("New folder", "") { name -> runIo("Folder created") { File(dir, name).mkdirs() } }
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

    // ---------- Chrome ----------

    private fun renderChrome() {
        val home = mode == Mode.Browse && currentDir == null

        b.toolbar.title = when (val m = mode) {
            Mode.Browse -> "Light Explorer"
            is Mode.Category -> m.cat.label
            is Mode.Search -> "Search: ${m.query}"
        }
        b.toolbar.subtitle = when {
            mode != Mode.Browse -> null
            home -> null
            else -> currentDir?.absolutePath
        }

        b.homeContent.homeScroll.isVisible = home
        b.recycler.isVisible = !home
        b.searchBox.isVisible = home || searchOpen
        if (home) renderHome()

        renderCrumbs()

        b.selectionBar.isVisible = adapter.selectedFiles().isNotEmpty()
        b.fabPaste.isVisible = mode == Mode.Browse && !home
        b.fabPaste.contentDescription = if (clipboard.isNotEmpty()) "Paste" else "New folder"
    }

    private fun renderHome() {
        val state = homeState
        val internal = state?.volumes?.firstOrNull { !it.volume.removable }

        b.homeContent.greetSmall.text = "Hello,"
        b.homeContent.headline.text = if (internal != null && internal.percent >= 80) {
            "Your storage almost full."
        } else {
            "Your storage at a glance."
        }

        b.homeContent.storageContainer.removeAllViews()
        state?.volumes?.forEach { v ->
            val view = if (!v.volume.removable && state != null) {
                mainStorageCard(v, state.categories)
            } else {
                smallStorageCard(v)
            }
            b.homeContent.storageContainer.addView(view)
        }

        b.homeContent.foldersRow.removeAllViews()
        state?.folders?.forEach { (dir, count) -> b.homeContent.foldersRow.addView(folderCard(dir, count)) }

        b.homeContent.recentContainer.removeAllViews()
        state?.recents?.forEach { r -> b.homeContent.recentContainer.addView(recentRow(r)) }
    }

    private fun mainStorageCard(v: VolumeStats, cats: CategoryBytes): View {
        val c = ItemStorageMainBinding.inflate(layoutInflater, b.homeContent.storageContainer, false)
        c.storageLabel.text = v.volume.label
        c.storageRing.progress = v.percent
        c.storagePercent.text = "${v.percent}%"
        c.storageText.text = "${fmt(v.used)} of ${fmt(v.total)} used"
        bindCategory(c.catVideos, "Videos", cats.videos, v.total)
        bindCategory(c.catPics, "Pictures", cats.pictures, v.total)
        bindCategory(c.catDocs, "Documents", cats.documents, v.total)
        c.root.setOnClickListener { navigate(v.volume.root) }
        return c.root
    }

    private fun bindCategory(row: RowCategoryBarBinding, name: String, bytes: Long, total: Long) {
        row.catName.text = name
        row.catSize.text = fmt(bytes)
        row.catBar.progress = if (total > 0) (bytes * 100 / total).toInt().coerceIn(0, 100) else 0
    }

    private fun smallStorageCard(v: VolumeStats): View {
        val c = ItemStorageBinding.inflate(layoutInflater, b.homeContent.storageContainer, false)
        c.storageLabel.text = v.volume.label
        c.storageRing.progress = v.percent
        c.storagePercent.text = "${v.percent}%"
        c.storageText.text = "${fmt(v.used)} of ${fmt(v.total)} used"
        c.root.setOnClickListener { navigate(v.volume.root) }
        return c.root
    }

    private fun folderCard(dir: File, count: Int): View {
        val c = ItemFolderCardBinding.inflate(layoutInflater, b.homeContent.foldersRow, false)
        c.folderName.text = dir.name
        c.folderCount.text = "$count items"
        c.root.setOnClickListener { navigate(dir) }
        return c.root
    }

    private fun recentRow(r: RecentFile): View {
        val row = ItemFileBinding.inflate(layoutInflater, b.homeContent.recentContainer, false)
        row.fileName.text = r.file.name
        val date = DateFormat.format("d MMM yyyy, h:mm a", Date(r.modifiedMs))
        row.fileMeta.text = "$date  •  ${fmt(r.file.length())}"
        row.fileIcon.setImageResource(R.drawable.ic_file)
        row.root.setOnClickListener { Opener.open(this, r.file) }
        return row.root
    }

    private fun renderCrumbs() {
        b.crumbs.removeAllViews()
        val dir = currentDir
        val show = mode == Mode.Browse && dir != null
        b.crumbScroll.isVisible = show
        if (!show || dir == null) return

        addCrumb("Home", null, current = false)

        val volume = roots.firstOrNull { dir.path.startsWith(it.root.path) }
        val rootDir = volume?.root ?: internalRoot
        val label = volume?.label ?: "Storage"
        val chain = generateSequence(dir) { if (it == rootDir) null else it.parentFile }
            .toList()
            .reversed()
        chain.forEach { d ->
            addCrumb(if (d == rootDir) label else d.name, d, current = d == dir)
        }
    }

    private fun addCrumb(label: String, target: File?, current: Boolean) {
        val tv = TextView(this).apply {
            text = "  ›  $label"
            textSize = 14f
            setPadding(8, 16, 8, 16)
            setTextColor(
                ContextCompat.getColor(this@MainActivity, if (current) R.color.text_primary else R.color.text_secondary)
            )
            setOnClickListener { navigate(target) }
        }
        b.crumbs.addView(tv)
    }

    private fun fmt(bytes: Long) = Formatter.formatFileSize(this, bytes)

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
