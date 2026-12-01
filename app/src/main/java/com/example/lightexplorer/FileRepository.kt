package com.example.lightexplorer

import android.os.StatFs
import java.io.File

/** All local file-system reads. Call from Dispatchers.IO. */
object FileRepository {

    fun list(dir: File): List<FileItem> {
        val children = dir.listFiles() ?: return emptyList()
        return children
            .map { it.toItem() }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }

    /** Recursive search (skips hidden entries), capped at [limit] results. */
    fun search(root: File, limit: Int = 2000, match: (File) -> Boolean): List<FileItem> {
        val out = ArrayList<FileItem>()
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        while (stack.isNotEmpty() && out.size < limit) {
            val dir = stack.removeLast()
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith(".")) return@forEach
                if (f.isDirectory) stack.addLast(f)
                if (match(f) && out.size < limit) out.add(f.toItem())
            }
        }
        return out.sortedBy { it.name.lowercase() }
    }

    /** Returns (total bytes, free bytes) for the volume holding [root]. */
    fun storage(root: File): Pair<Long, Long> {
        val s = StatFs(root.path)
        return s.totalBytes to s.availableBytes
    }

    private fun File.toItem() = FileItem(
        file = this,
        name = name,
        isDirectory = isDirectory,
        size = if (isFile) length() else 0L,
        modified = lastModified()
    )
}

/** One storage volume: internal memory or an SD card. */
data class StorageRoot(val label: String, val root: File, val removable: Boolean)

object StorageRoots {
    /** Internal storage plus any SD card mounted under /storage (excluding the emulated volume). */
    fun detect(internal: File): List<StorageRoot> {
        val roots = mutableListOf(StorageRoot("Internal storage", internal, false))
        val internalCanon = runCatching { internal.canonicalPath }.getOrDefault(internal.path)
        val cards = File("/storage").listFiles()
            ?.filter { it.isDirectory && it.name != "emulated" && it.name != "self" && it.canRead() }
            ?.filter { runCatching { it.canonicalPath != internalCanon }.getOrDefault(false) }
            ?: emptyList()
        cards.forEachIndexed { i, d ->
            roots += StorageRoot(if (cards.size == 1) "SD card" else "SD card ${i + 1}", d, true)
        }
        return roots
    }
}
