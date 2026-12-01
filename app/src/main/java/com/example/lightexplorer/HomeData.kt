package com.example.lightexplorer

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File

data class VolumeStats(val volume: StorageRoot, val total: Long, val free: Long) {
    val used: Long get() = total - free
    val percent: Int get() = if (total > 0) (used * 100 / total).toInt() else 0
}

data class CategoryBytes(val videos: Long, val pictures: Long, val documents: Long)

data class RecentFile(val file: File, val modifiedMs: Long)

data class HomeState(
    val volumes: List<VolumeStats>,
    val categories: CategoryBytes,
    val folders: List<Pair<File, Int>>,
    val recents: List<RecentFile>
)

/** Data for the home screen. Blocking calls; run on Dispatchers.IO. */
object HomeData {

    private val docMimes = listOf(
        "application/pdf",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-powerpoint",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "text/plain",
        "text/csv"
    )

    fun load(ctx: Context, roots: List<StorageRoot>): HomeState {
        val volumes = roots.map { r ->
            val (total, free) = FileRepository.storage(r.root)
            VolumeStats(r, total, free)
        }
        val internal = roots.first().root
        val folders = listOf("Download", "DCIM", "Pictures", "Documents", "Movies", "Music")
            .map { File(internal, it) }
            .filter { it.isDirectory }
            .map { it to (it.listFiles()?.size ?: 0) }
        return HomeState(volumes, categories(ctx), folders, recents(ctx))
    }

    private fun categories(ctx: Context): CategoryBytes {
        val cr = ctx.contentResolver
        val videos = sumSizes(cr, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, null, null)
        val pictures = sumSizes(cr, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null, null)
        val sel = "${MediaStore.Files.FileColumns.MIME_TYPE} IN (${docMimes.joinToString(",") { "?" }})"
        val docs = sumSizes(cr, MediaStore.Files.getContentUri("external"), sel, docMimes.toTypedArray())
        return CategoryBytes(videos, pictures, docs)
    }

    private fun sumSizes(cr: ContentResolver, uri: Uri, sel: String?, args: Array<String>?): Long =
        try {
            cr.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), sel, args, null)?.use { c ->
                val i = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                var total = 0L
                if (i >= 0) while (c.moveToNext()) total += c.getLong(i)
                total
            } ?: 0L
        } catch (e: SecurityException) {
            0L
        }

    private fun recents(ctx: Context, limit: Int = 5): List<RecentFile> {
        val out = mutableListOf<RecentFile>()
        val cursor = ctx.contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            arrayOf(MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.DATE_MODIFIED),
            "${MediaStore.Files.FileColumns.DATA} NOT LIKE ?",
            arrayOf("%/.%"),
            "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        ) ?: return out
        cursor.use { c ->
            val dataIdx = c.getColumnIndex(MediaStore.Files.FileColumns.DATA)
            val modIdx = c.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
            var scanned = 0
            while (c.moveToNext() && out.size < limit && scanned++ < 200) {
                val path = c.getString(dataIdx) ?: continue
                val f = File(path)
                if (f.isFile) out += RecentFile(f, c.getLong(modIdx) * 1000L)
            }
        }
        return out
    }
}
