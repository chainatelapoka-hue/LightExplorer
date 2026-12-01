package com.example.lightexplorer

import java.io.File

/** All file-system reads live here. Call from Dispatchers.IO. */
object FileRepository {

    fun list(dir: File): List<FileItem> {
        val children = dir.listFiles() ?: return emptyList()
        return children
            .map { f ->
                FileItem(
                    file = f,
                    name = f.name,
                    isDirectory = f.isDirectory,
                    size = if (f.isFile) f.length() else 0L,
                    modified = f.lastModified()
                )
            }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }
}
