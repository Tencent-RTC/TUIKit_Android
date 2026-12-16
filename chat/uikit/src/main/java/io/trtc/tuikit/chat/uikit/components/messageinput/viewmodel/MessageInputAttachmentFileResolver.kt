package io.trtc.tuikit.chat.uikit.components.messageinput.viewmodel

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import io.trtc.tuikit.chat.uikit.components.common.FileUtil
import io.trtc.tuikit.chat.uikit.components.filepicker.impl.PickedFileHandle
import java.io.File
import java.io.IOException

internal class MessageInputAttachmentFileResolver {
    sealed class ResolvedFile {
        data class Success(
            val filePath: String,
            val fileName: String,
            val fileSize: Long
        ) : ResolvedFile()

        object FileTooLarge : ResolvedFile()

        object Failure : ResolvedFile()
    }

    fun getPathFromUri(context: Context, uri: Uri): String {
        val path = try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.KITKAT) {
                getPathByCopyFile(context, uri)
            } else {
                getRealFilePath(context, uri)
            }
        } catch (exception: Exception) {
            logError("getPathFromUri error: ${exception.message}", exception)
            null
        }
        return path.orEmpty()
    }

    fun resolveFileForSend(
        context: Context,
        uri: Uri,
        maxFileSizeBytes: Long,
        pickedFileHandle: PickedFileHandle? = null,
    ): ResolvedFile {
        val declaredSize = pickedFileHandle?.declaredSize ?: getDeclaredFileSize(context, uri)
        if (declaredSize != null && declaredSize > maxFileSizeBytes) {
            logWarn("resolveFileForSend rejected: declaredSize=$declaredSize > max=$maxFileSizeBytes, uri=$uri")
            return ResolvedFile.FileTooLarge
        }
        return when (val result = copyUriToCache(context, uri, maxFileSizeBytes, pickedFileHandle)) {
            is CopyUriResult.Success -> {
                val fileSize = result.file.length()
                if (fileSize > maxFileSizeBytes) {
                    logWarn("resolveFileForSend rejected after copy: fileSize=$fileSize > max=$maxFileSizeBytes, uri=$uri")
                    result.file.delete()
                    ResolvedFile.FileTooLarge
                } else {
                    ResolvedFile.Success(
                        filePath = result.file.absolutePath,
                        fileName = result.file.name,
                        fileSize = fileSize
                    )
                }
            }
            CopyUriResult.FileTooLarge -> ResolvedFile.FileTooLarge
            CopyUriResult.Failure -> ResolvedFile.Failure
        }
    }

    fun getFileName(context: Context, uri: Uri): String? = FileUtil.getFileName(context, uri)

    fun getFileName(filePath: String?): String? {
        if (filePath == null) {
            return null
        }
        val index = filePath.lastIndexOf('/')
        return filePath.substring(index + 1)
    }

    fun getFileSize(path: String): Long {
        val file = File(path)
        return if (file.exists()) file.length() else 0
    }

    fun getFileExtensionFromUrl(url: String): String = FileUtil.getFileExtensionFromUrl(url)

    private fun getRealFilePath(context: Context, uri: Uri?): String? {
        if (uri == null) {
            return null
        }
        return when (uri.scheme) {
            null -> uri.path
            ContentResolver.SCHEME_FILE -> uri.path
            ContentResolver.SCHEME_CONTENT -> {
                val cursor = context.contentResolver.query(
                    uri,
                    arrayOf(android.provider.MediaStore.Images.ImageColumns.DATA),
                    null,
                    null,
                    null
                )
                cursor?.use {
                    if (it.moveToFirst()) {
                        val index = it.getColumnIndex(
                            android.provider.MediaStore.Images.ImageColumns.DATA
                        )
                        if (index > -1) {
                            return it.getString(index)
                        }
                    }
                }
                null
            }

            else -> null
        }
    }

    private fun getPathByCopyFile(context: Context, uri: Uri): String? {
        return when (val result = copyUriToCache(context, uri, Long.MAX_VALUE)) {
            is CopyUriResult.Success -> result.file.absolutePath
            CopyUriResult.FileTooLarge, CopyUriResult.Failure -> null
        }
    }

    private fun copyUriToCache(
        context: Context,
        uri: Uri,
        maxFileSizeBytes: Long,
        pickedFileHandle: PickedFileHandle? = null,
    ): CopyUriResult {
        val rawFileName = pickedFileHandle?.displayName?.takeIf { it.isNotBlank() }
            ?: getFileName(context, uri)
        if (rawFileName == null) {
            logError("copyUriToCache failed: unable to resolve file name, uri=$uri")
            return CopyUriResult.Failure
        }
        val fileName = MessageInputFileCopyGuard.sanitizeFileName(rawFileName)
        if (fileName == null) {
            logError("copyUriToCache failed: invalid file name=$rawFileName, uri=$uri")
            return CopyUriResult.Failure
        }
        val cacheDir = getDocumentCacheDir(context)
        val file = generateFileName(fileName, cacheDir)
        if (file == null) {
            logError("copyUriToCache failed: unable to create cache file for name=$fileName")
            return CopyUriResult.Failure
        }
        val inputStream = pickedFileHandle?.takeInputStream() ?: try {
            context.contentResolver.openInputStream(uri)
        } catch (e: IOException) {
            logError("copyUriToCache failed: openInputStream IOException, uri=$uri", e)
            null
        } catch (e: SecurityException) {
            logError("copyUriToCache failed: openInputStream SecurityException, uri=$uri", e)
            null
        } catch (e: Exception) {
            logError("copyUriToCache failed: openInputStream error, uri=$uri", e)
            null
        }
        if (inputStream == null) {
            logError("copyUriToCache failed: openInputStream returned null, uri=$uri")
            file.delete()
            return CopyUriResult.Failure
        }
        return when (MessageInputFileCopyGuard.copyWithLimit(inputStream, file, maxFileSizeBytes)) {
            MessageInputFileCopyResult.SUCCESS -> CopyUriResult.Success(file)
            MessageInputFileCopyResult.TOO_LARGE -> {
                logWarn("copyUriToCache rejected: content exceeded maxFileSizeBytes=$maxFileSizeBytes, uri=$uri")
                CopyUriResult.FileTooLarge
            }
            MessageInputFileCopyResult.FAILED -> {
                logError("copyUriToCache failed: copyWithLimit returned FAILED, uri=$uri")
                CopyUriResult.Failure
            }
        }
    }

    fun getDeclaredFileSize(context: Context, uri: Uri): Long? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            return uri.path?.let { path -> File(path).takeIf { it.exists() }?.length() }
        }
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            return null
        }
        val openableColumnSize = try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        cursor.getLong(sizeIndex).takeIf { it >= 0L }
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            logWarn("getDeclaredFileSize query failed for uri=$uri: ${e.message}")
            null
        }
        if (openableColumnSize != null) {
            return openableColumnSize
        }
        return try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
                descriptor.length.takeIf { it >= 0L }
            }
        } catch (e: Exception) {
            logWarn("getDeclaredFileSize openAssetFileDescriptor failed for uri=$uri: ${e.message}")
            null
        }
    }

    private fun getDocumentCacheDir(context: Context): File {
        val directory = File(context.cacheDir, DOCUMENTS_DIR)
        if (!directory.exists()) {
            directory.mkdirs()
        }
        return directory
    }

    internal fun generateFileName(name: String, directory: File): File? {
        if (!directory.exists() && !directory.mkdirs() && !directory.exists()) {
            logError("generateFileName failed: unable to create directory=${directory.absolutePath}")
            return null
        }
        val dotIndex = name.lastIndexOf('.')
        val baseName = if (dotIndex > 0) name.substring(0, dotIndex) else name
        val extension = if (dotIndex > 0) name.substring(dotIndex) else ""

        for (index in 0..MAX_UNIQUE_FILE_ATTEMPTS) {
            val suffix = if (index == 0) "" else "($index)"
            val candidateName = buildBoundedFileName(baseName, suffix, extension)
            val file = File(directory, candidateName)
            try {
                if (file.createNewFile()) {
                    return file
                }
            } catch (e: IOException) {
                logError("generateFileName IOException for candidate=$candidateName in ${directory.absolutePath}", e)
                return null
            }
        }
        logError("generateFileName exhausted attempts for name=$name")
        return null
    }

    internal fun buildBoundedFileName(
        baseName: String,
        suffix: String,
        extension: String,
        maxBytes: Int = MAX_FILE_NAME_BYTES
    ): String {
        val fullName = "$baseName$suffix$extension"
        if (fullName.toByteArray(Charsets.UTF_8).size <= maxBytes) {
            return fullName
        }
        val suffixBytes = suffix.toByteArray(Charsets.UTF_8).size
        val extensionBytes = extension.toByteArray(Charsets.UTF_8).size
        val availableForBase = maxBytes - suffixBytes - extensionBytes
        if (availableForBase > 0) {
            val truncatedBase = truncateUtf8(baseName, availableForBase)
            if (truncatedBase.isNotEmpty()) {
                return "$truncatedBase$suffix$extension"
            }
        }
        val availableWithoutExt = (maxBytes - suffixBytes).coerceAtLeast(1)
        val truncatedFull = truncateUtf8("$baseName$extension", availableWithoutExt)
        return if (truncatedFull.isNotEmpty()) {
            "$truncatedFull$suffix"
        } else {
            "file$suffix"
        }
    }

    private fun truncateUtf8(text: String, maxBytes: Int): String {
        if (maxBytes <= 0 || text.isEmpty()) return ""
        val builder = StringBuilder()
        var usedBytes = 0
        var offset = 0
        while (offset < text.length) {
            val codePoint = text.codePointAt(offset)
            val charCount = Character.charCount(codePoint)
            val utf8Bytes = when {
                codePoint <= 0x7F -> 1
                codePoint <= 0x7FF -> 2
                codePoint <= 0xFFFF -> 3
                else -> 4
            }
            if (usedBytes + utf8Bytes > maxBytes) {
                break
            }
            builder.append(text, offset, offset + charCount)
            usedBytes += utf8Bytes
            offset += charCount
        }
        return builder.toString()
    }

    private fun logWarn(message: String) {
        runCatching { Log.w(TAG, message) }
    }

    private fun logError(message: String, throwable: Throwable? = null) {
        runCatching {
            if (throwable != null) {
                Log.e(TAG, message, throwable)
            } else {
                Log.e(TAG, message)
            }
        }
    }

    private companion object {
        const val TAG = "MsgInput.FileResolver"
        const val DOCUMENTS_DIR = "documents"
        const val MAX_FILE_NAME_BYTES = 255
        const val MAX_UNIQUE_FILE_ATTEMPTS = 10_000
    }

    private sealed class CopyUriResult {
        data class Success(val file: File) : CopyUriResult()
        object FileTooLarge : CopyUriResult()
        object Failure : CopyUriResult()
    }
}
