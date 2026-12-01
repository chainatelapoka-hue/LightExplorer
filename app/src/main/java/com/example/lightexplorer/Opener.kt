package com.example.lightexplorer

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/** Opens, installs and shares local files through FileProvider. */
object Opener {

    private const val APK_MIME = "application/vnd.android.package-archive"

    private fun uriFor(ctx: Context, f: File): Uri =
        FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)

    fun open(ctx: Context, f: File) {
        val ext = f.extension.lowercase()
        when {
            ext in Ext.text -> ctx.startActivity(
                Intent(ctx, TextViewerActivity::class.java).putExtra(TextViewerActivity.EXTRA_PATH, f.path)
            )
            ext in Ext.image -> ctx.startActivity(
                Intent(ctx, ImageViewerActivity::class.java).putExtra(ImageViewerActivity.EXTRA_PATH, f.path)
            )
            else -> {
                val mime = if (ext == "apk") APK_MIME
                else MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
                val intent = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uriFor(ctx, f), mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    ctx.startActivity(intent)
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(ctx, "No app can open this file", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun share(ctx: Context, files: List<File>) {
        if (files.isEmpty()) return
        val uris = ArrayList(files.map { uriFor(ctx, it) })
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        intent.type = "*/*"
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(intent, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
