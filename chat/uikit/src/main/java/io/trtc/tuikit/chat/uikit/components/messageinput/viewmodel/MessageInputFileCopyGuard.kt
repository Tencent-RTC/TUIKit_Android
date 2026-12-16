package io.trtc.tuikit.chat.uikit.components.messageinput.viewmodel

import android.util.Log
import io.trtc.tuikit.chat.uikit.components.common.FileUtil
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

internal enum class MessageInputFileCopyResult {
    SUCCESS,
    TOO_LARGE,
    FAILED
}

internal object MessageInputFileCopyGuard {
    fun copyWithLimit(
        inputStream: InputStream,
        targetFile: File,
        maxBytes: Long
    ): MessageInputFileCopyResult {
        return try {
            targetFile.parentFile?.mkdirs()
            inputStream.use { input ->
                FileOutputStream(targetFile, false).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE_BYTES)
                    var totalBytes = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        totalBytes += read.toLong()
                        if (totalBytes > maxBytes) {
                            output.flush()
                            targetFile.delete()
                            return MessageInputFileCopyResult.TOO_LARGE
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            MessageInputFileCopyResult.SUCCESS
        } catch (e: IOException) {
            logError("copyWithLimit IOException for target=${targetFile.name}", e)
            targetFile.delete()
            MessageInputFileCopyResult.FAILED
        } catch (e: SecurityException) {
            logError("copyWithLimit SecurityException for target=${targetFile.name}", e)
            targetFile.delete()
            MessageInputFileCopyResult.FAILED
        }
    }

    fun sanitizeFileName(fileName: String): String? = FileUtil.sanitizeFileName(fileName)

    private fun logError(message: String, throwable: Throwable) {
        runCatching { Log.e(TAG, message, throwable) }
    }

    private const val TAG = "MsgInput.FileCopyGuard"
    private const val BUFFER_SIZE_BYTES = 8 * 1024
}
