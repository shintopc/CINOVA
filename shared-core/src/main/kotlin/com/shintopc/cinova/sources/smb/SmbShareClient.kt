package com.shintopc.cinova.sources.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.net.URLEncoder
import java.util.EnumSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure-JVM SMBv2/v3 browser and loopback HTTP Range proxy powered by `smbj` + `NanoHTTPD`.
 */
class SmbShareClient {
    private val client by lazy { SMBClient() }
    private val shares = ConcurrentHashMap<String, DiskShare>()
    private val configs = ConcurrentHashMap<String, SmbShareConfig>()

    fun register(config: SmbShareConfig) {
        configs[config.id] = config
    }

    fun unregister(id: String) {
        configs.remove(id)
        shares.remove(id)?.let { runCatching { it.close() } }
    }

    @Synchronized
    fun connectShare(config: SmbShareConfig): DiskShare {
        register(config)
        shares[config.id]?.takeIf { it.isConnected }?.let { return it }
        val parsed = config.parsedLocation()
        val auth = when {
            config.username.isBlank() -> AuthenticationContext.anonymous()
            config.username.equals("guest", ignoreCase = true) -> AuthenticationContext.guest()
            else -> {
                val domain = config.username.substringBefore('\\', "")
                val user = config.username.substringAfter('\\')
                AuthenticationContext(user, config.password.toCharArray(), domain)
            }
        }
        val connected = client.connect(parsed.host).authenticate(auth).connectShare(parsed.shareName) as? DiskShare
            ?: error("${parsed.shareName} is not a file share")
        shares[config.id] = connected
        return connected
    }

    suspend fun list(config: SmbShareConfig, relativePath: String = ""): Result<List<SmbEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val share = connectShare(config)
                val target = resolveSmbPath(config.parsedLocation().basePath, relativePath)
                share.list(target)
                    .filter { it.fileName != "." && it.fileName != ".." && !it.fileName.startsWith(".") }
                    .map { info ->
                        val isDir = (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                        val childPath = listOf(relativePath, info.fileName)
                            .filter { it.isNotBlank() }
                            .joinToString("/")
                        SmbEntry(
                            path = childPath,
                            name = info.fileName,
                            isDirectory = isDir,
                            sizeBytes = info.endOfFile,
                        )
                    }
                    .sortedWith(compareByDescending<SmbEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
            }
        }

    fun streamUrl(config: SmbShareConfig, relativePath: String): String {
        register(config)
        val port = SmbStreamProxy.ensure(this)
        val encoded = URLEncoder.encode(relativePath, Charsets.UTF_8)
        return "http://127.0.0.1:$port/smb/${SmbStreamProxy.token}/${config.id}?p=$encoded"
    }

    internal fun openFile(shareId: String, relativePath: String): com.hierynomus.smbj.share.File? {
        val config = configs[shareId] ?: return null
        val share = connectShare(config)
        val smbPath = resolveSmbPath(config.parsedLocation().basePath, relativePath)
        return share.openFile(
            smbPath,
            EnumSet.of(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null,
        )
    }

    private fun resolveSmbPath(basePath: String, relativePath: String): String =
        listOf(basePath, relativePath.trim('/').replace('/', '\\'))
            .filter { it.isNotBlank() }
            .joinToString("\\")
}

object SmbStreamProxy {
    val token: String = UUID.randomUUID().toString().replace("-", "")

    @Volatile
    private var server: NanoHTTPD? = null

    @Volatile
    private var activeClient: SmbShareClient? = null

    @Synchronized
    fun ensure(client: SmbShareClient): Int {
        activeClient = client
        server?.takeIf { it.isAlive }?.let { return it.listeningPort }
        val instance = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response = runCatching { handle(session) }
                .getOrElse { newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, it.message ?: "error") }
        }
        instance.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
        server = instance
        return instance.listeningPort
    }

    @Synchronized
    fun stop() {
        runCatching { server?.stop() }
        server = null
    }

    private fun NanoHTTPD.handle(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val parts = session.uri.trim('/').split('/')
        if (parts.size < 3 || parts[0] != "smb" || parts[1] != token) {
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.FORBIDDEN, NanoHTTPD.MIME_PLAINTEXT, "forbidden")
        }
        val path = session.parameters["p"]?.firstOrNull()
            ?: return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.BAD_REQUEST, NanoHTTPD.MIME_PLAINTEXT, "missing path")
        val file = activeClient?.openFile(parts[2], path)
            ?: return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, NanoHTTPD.MIME_PLAINTEXT, "share not found")
        val size = file.fileInformation.standardInformation.endOfFile
        val range = session.headers["range"]?.removePrefix("bytes=")?.split("-")
        val start = range?.getOrNull(0)?.toLongOrNull() ?: 0L
        val end = range?.getOrNull(1)?.toLongOrNull()?.coerceAtMost(size - 1) ?: (size - 1)
        val length = (end - start + 1).coerceAtLeast(0)
        val mime = NanoHTTPD.getMimeTypeForFile(path).takeIf { it != "application/octet-stream" } ?: "video/*"
        val stream = object : InputStream() {
            var pos = start
            override fun read(): Int {
                val b = ByteArray(1)
                return if (read(b, 0, 1) <= 0) -1 else b[0].toInt() and 0xff
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos > end) return -1
                val n = file.read(b, pos, off, minOf(len.toLong(), end - pos + 1).toInt())
                if (n <= 0) return -1
                pos += n
                return n
            }

            override fun close() {
                runCatching { file.close() }
            }
        }
        val status = if (range != null) NanoHTTPD.Response.Status.PARTIAL_CONTENT else NanoHTTPD.Response.Status.OK
        return NanoHTTPD.newFixedLengthResponse(status, mime, stream, length).apply {
            addHeader("Accept-Ranges", "bytes")
            if (range != null) addHeader("Content-Range", "bytes $start-$end/$size")
        }
    }
}
