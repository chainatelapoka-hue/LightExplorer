package com.example.lightexplorer

import android.content.Context
import android.util.Base64
import android.util.Xml
import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPSClient
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.Properties
import java.util.concurrent.TimeUnit

enum class ConnType(val defaultPort: Int) { FTP(21), FTPS(21), SMB(445), WEBDAV(443) }

/** A saved server. For WEBDAV, [host] holds the full base URL. [basePath] is the start folder. */
data class ConnectionConfig(
    val name: String,
    val type: ConnType,
    val host: String,
    val port: Int,
    val user: String,
    val password: String,
    val basePath: String
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("type", type.name).put("host", host).put("port", port)
        .put("user", user).put("password", password).put("basePath", basePath)

    companion object {
        fun fromJson(o: JSONObject) = ConnectionConfig(
            name = o.getString("name"),
            type = ConnType.valueOf(o.getString("type")),
            host = o.getString("host"),
            port = o.getInt("port"),
            user = o.getString("user"),
            password = o.getString("password"),
            basePath = o.getString("basePath")
        )
    }
}

data class RemoteEntry(val name: String, val path: String, val isDir: Boolean, val size: Long, val modified: Long)

/** Paths are relative to the connection's base folder; "" means the base folder itself. */
interface RemoteSource : Closeable {
    fun list(path: String): List<RemoteEntry>
    fun read(path: String, out: OutputStream)
    fun write(path: String, input: InputStream)
}

fun joinPath(parent: String, name: String) = if (parent.isEmpty()) name else "$parent/$name"

fun openRemote(c: ConnectionConfig): RemoteSource = when (c.type) {
    ConnType.FTP, ConnType.FTPS -> FtpSource(c)
    ConnType.SMB -> SmbSource(c)
    ConnType.WEBDAV -> WebDavSource(c)
}

// ---------- FTP / FTPS ----------

class FtpSource(private val c: ConnectionConfig) : RemoteSource {
    private val client: FTPClient =
        if (c.type == ConnType.FTPS) FTPSClient("TLS", false) else FTPClient()
    private val base = c.basePath.trimEnd('/')

    init {
        client.connectTimeout = 15_000
        client.connect(c.host, c.port)
        if (!client.login(c.user, c.password)) throw IOException("FTP login failed")
        val secure = client
        if (secure is FTPSClient) {
            secure.execPBSZ(0)
            secure.execPROT("P")
        }
        client.enterLocalPassiveMode()
        client.setFileType(FTP.BINARY_FILE_TYPE)
    }

    private fun abs(path: String): String =
        if (path.isEmpty()) base.ifEmpty { "/" } else "$base/$path"

    override fun list(path: String): List<RemoteEntry> =
        client.listFiles(abs(path))
            .filter { it.name != "." && it.name != ".." }
            .map { f ->
                RemoteEntry(f.name, joinPath(path, f.name), f.isDirectory, f.size, f.timestamp?.timeInMillis ?: 0L)
            }

    override fun read(path: String, out: OutputStream) {
        if (!client.retrieveFile(abs(path), out)) throw IOException("Download failed")
    }

    override fun write(path: String, input: InputStream) {
        if (!client.storeFile(abs(path), input)) throw IOException("Upload failed")
    }

    override fun close() {
        runCatching { client.logout(); client.disconnect() }
    }
}

// ---------- SMB / Windows shares (jcifs-ng) ----------

class SmbSource(private val c: ConnectionConfig) : RemoteSource {
    private val ctx: CIFSContext = BaseContext(PropertyConfiguration(Properties()))
        .withCredentials(NtlmPasswordAuthenticator("", c.user, c.password))
    // e.g. smb://192.168.1.10/Share/Folder/
    private val root = "smb://${c.host}/${c.basePath.trim('/')}".trimEnd('/') + "/"

    private fun dirUrl(path: String) = if (path.isEmpty()) root else "$root$path/"
    private fun fileUrl(path: String) = "$root$path"

    override fun list(path: String): List<RemoteEntry> =
        SmbFile(dirUrl(path), ctx).listFiles().map { f ->
            val name = f.name.trimEnd('/')
            RemoteEntry(name, joinPath(path, name), f.isDirectory(), f.length(), f.lastModified())
        }

    override fun read(path: String, out: OutputStream) {
        SmbFile(fileUrl(path), ctx).inputStream.use { it.copyTo(out) }
    }

    override fun write(path: String, input: InputStream) {
        SmbFile(fileUrl(path), ctx).outputStream.use { input.copyTo(it) }
    }

    override fun close() {}
}

// ---------- WebDAV (OkHttp + PROPFIND) ----------

class WebDavSource(private val c: ConnectionConfig) : RemoteSource {
    private val base = c.host.trimEnd('/')
    private val auth = "Basic " + Base64.encodeToString("${c.user}:${c.password}".toByteArray(), Base64.NO_WRAP)
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun url(path: String): String =
        if (path.isEmpty()) "$base/"
        else "$base/" + path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun req(path: String) = Request.Builder().url(url(path)).header("Authorization", auth)

    override fun list(path: String): List<RemoteEntry> {
        val body = (
            """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop>""" +
                """<d:resourcetype/><d:getcontentlength/><d:getlastmodified/>""" +
                """</d:prop></d:propfind>"""
            ).toRequestBody("application/xml".toMediaType())
        val request = req(path).method("PROPFIND", body).header("Depth", "1").build()
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("WebDAV HTTP ${r.code}")
            return parse(r.body!!.byteStream(), path)
        }
    }

    private fun parse(stream: InputStream, path: String): List<RemoteEntry> {
        val p = Xml.newPullParser()
        p.setInput(stream, "UTF-8")
        val out = mutableListOf<RemoteEntry>()
        var index = 0
        var href = ""
        var isDir = false
        var size = 0L
        var mod = 0L
        var text = ""
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name.substringAfter(':')) {
                    "response" -> { href = ""; isDir = false; size = 0L; mod = 0L }
                    "collection" -> isDir = true
                }
                XmlPullParser.TEXT -> text = p.text.trim()
                XmlPullParser.END_TAG -> when (p.name.substringAfter(':')) {
                    "href" -> href = URLDecoder.decode(text, "UTF-8")
                    "getcontentlength" -> size = text.toLongOrNull() ?: 0L
                    "getlastmodified" -> mod = parseDate(text)
                    "response" -> {
                        // The first response describes the folder itself; skip it
                        if (index++ > 0) {
                            val name = href.trimEnd('/').substringAfterLast('/')
                            if (name.isNotEmpty()) out += RemoteEntry(name, joinPath(path, name), isDir, size, mod)
                        }
                    }
                }
            }
            ev = p.next()
        }
        return out
    }

    private fun parseDate(s: String): Long = runCatching {
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).parse(s)?.time ?: 0L
    }.getOrDefault(0L)

    override fun read(path: String, out: OutputStream) {
        http.newCall(req(path).get().build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("WebDAV HTTP ${r.code}")
            r.body!!.byteStream().use { it.copyTo(out) }
        }
    }

    override fun write(path: String, input: InputStream) {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun writeTo(sink: BufferedSink) {
                input.source().use { sink.writeAll(it) }
            }
        }
        http.newCall(req(path).put(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("WebDAV HTTP ${r.code}")
        }
    }

    override fun close() {}
}

// ---------- Saved connections (SharedPreferences) ----------

object ConnectionStore {
    private const val PREF = "connections"
    private const val KEY = "list"

    fun all(ctx: Context): List<ConnectionConfig> {
        val arr = JSONArray(prefs(ctx).getString(KEY, "[]") ?: "[]")
        return List(arr.length()) { ConnectionConfig.fromJson(arr.getJSONObject(it)) }
    }

    fun add(ctx: Context, c: ConnectionConfig) = save(ctx, all(ctx) + c)

    fun remove(ctx: Context, index: Int) {
        val list = all(ctx).toMutableList()
        if (index in list.indices) list.removeAt(index)
        save(ctx, list)
    }

    private fun save(ctx: Context, list: List<ConnectionConfig>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
}
