package com.example.lightexplorer

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** File operations. All blocking; call from Dispatchers.IO. */
object FileOps {

    fun copy(src: File, dst: File) {
        if (src.isDirectory) {
            dst.mkdirs()
            src.listFiles()?.forEach { copy(it, File(dst, it.name)) }
        } else {
            dst.parentFile?.mkdirs()
            src.inputStream().use { i -> dst.outputStream().use { o -> i.copyTo(o) } }
        }
    }

    fun move(src: File, dst: File) {
        if (src.renameTo(dst)) return
        copy(src, dst)
        delete(src)
    }

    fun delete(f: File): Boolean {
        if (f.isDirectory) f.listFiles()?.forEach { delete(it) }
        return f.delete()
    }

    /** Returns a path in [dir] that does not exist yet, e.g. "photo (1).jpg". */
    fun uniqueTarget(dir: File, name: String): File {
        var f = File(dir, name)
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var i = 1
        while (f.exists()) {
            f = File(dir, "$base ($i)$ext")
            i++
        }
        return f
    }

    fun zip(files: List<File>, out: File) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(out))).use { z ->
            files.forEach { addToZip(z, it, it.name) }
        }
    }

    private fun addToZip(z: ZipOutputStream, f: File, entryName: String) {
        if (f.isDirectory) {
            z.putNextEntry(ZipEntry("$entryName/"))
            z.closeEntry()
            f.listFiles()?.forEach { addToZip(z, it, "$entryName/${it.name}") }
        } else {
            z.putNextEntry(ZipEntry(entryName))
            f.inputStream().use { it.copyTo(z) }
            z.closeEntry()
        }
    }

    fun unzip(zip: File, destDir: File) {
        val destPath = destDir.canonicalPath + File.separator
        ZipInputStream(BufferedInputStream(zip.inputStream())).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val out = File(destDir, e.name)
                // Block "zip slip" paths that escape the destination folder
                if (!out.canonicalPath.startsWith(destPath)) throw IOException("Unsafe zip entry: ${e.name}")
                if (e.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { z.copyTo(it) }
                }
                z.closeEntry()
            }
        }
    }
}
