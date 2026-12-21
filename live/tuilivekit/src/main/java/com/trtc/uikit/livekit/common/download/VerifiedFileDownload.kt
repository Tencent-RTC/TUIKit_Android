package com.trtc.uikit.livekit.common.download

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** 阻塞式文件下载；调用方在 I/O 线程负责调度、重试和缓存策略。 */
internal object VerifiedFileDownload {
    private const val TIMEOUT_MS = 15_000
    private const val MD5 = "MD5"

    fun readText(url: URL, maxBytes: Int): String = open(url) { _, input ->
        val bytes = ByteArray(maxBytes + 1)
        var size = 0
        while (size < bytes.size) {
            val read = input.read(bytes, size, bytes.size - size)
            if (read < 0) break
            size += read
        }
        if (size > maxBytes) throw IOException("Response exceeds $maxBytes bytes")
        String(bytes, 0, size, Charsets.UTF_8)
    }

    fun download(url: URL, destination: File, md5: String, onProgress: (Int) -> Unit) {
        val directory = requireNotNull(destination.parentFile)
        val temp = File.createTempFile("download-", ".part", directory)
        try {
            val digest = MessageDigest.getInstance(MD5)
            open(url) { connection, input ->
                val length = connection.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
                FileOutputStream(temp).use { output ->
                    var total = 0L
                    var previous = -1
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        if (length > 0L) {
                            val progress = (total * 100.0 / length).toInt().coerceIn(0, 99)
                            if (progress != previous) {
                                previous = progress
                                onProgress(progress)
                            }
                        }
                    }
                    if (total == 0L || (length >= 0L && total != length)) throw IOException("Incomplete download")
                    if (!digest.hex().equals(md5, ignoreCase = true)) throw IOException("MD5 mismatch")
                    output.fd.sync()
                }
            }
            // Android 的同目录 rename 原子替换目标，不提前删除已有文件。
            if (!temp.renameTo(destination)) throw IOException("Could not publish downloaded file")
        } finally {
            temp.delete()
        }
    }

    fun matches(file: File, md5: String): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        val digest = MessageDigest.getInstance(MD5)
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.hex().equals(md5, ignoreCase = true)
    }

    private fun MessageDigest.hex(): String = digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private inline fun <T> open(url: URL, read: (HttpURLConnection, InputStream) -> T): T {
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Unexpected HTTP status ${connection.responseCode}")
            }
            return connection.inputStream.buffered().use { read(connection, it) }
        } finally {
            connection.disconnect()
        }
    }
}
