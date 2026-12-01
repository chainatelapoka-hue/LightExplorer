package com.example.lightexplorer

import java.io.File

data class FileItem(
    val file: File,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val modified: Long
)

object Ext {
    val image = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic")
    val video = setOf("mp4", "mkv", "avi", "3gp", "webm", "mov")
    val audio = setOf("mp3", "wav", "ogg", "m4a", "flac", "aac")
    val apk = setOf("apk")
    val text = setOf(
        "txt", "md", "log", "json", "xml", "csv", "kt", "java", "py", "js", "ts",
        "html", "css", "gradle", "properties", "yml", "yaml", "sh", "c", "cpp", "h"
    )
}

enum class FileCategory(val label: String, private val exts: Set<String>) {
    IMAGES("Images", Ext.image),
    VIDEOS("Videos", Ext.video),
    AUDIO("Audio", Ext.audio),
    DOCUMENTS("Documents", setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv")),
    APKS("APKs", Ext.apk);

    fun matches(f: File) = f.isFile && f.extension.lowercase() in exts
}
