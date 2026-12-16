package io.trtc.tuikit.chat.uikit.components.filepicker.impl

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import io.trtc.tuikit.chat.uikit.components.common.FileUtil
import io.trtc.tuikit.chat.uikit.components.filepicker.FilePickerConfig
import java.io.InputStream

class FilePickerBridgeActivity : ComponentActivity() {

    companion object {
        private const val TAG = "FilePickerActivity"
    }

    private data class FileMetadata(
        val displayName: String?,
        val size: Long?,
    )

    private data class OpenedStream(
        val inputStream: InputStream,
        val length: Long?,
    )

    private lateinit var filePickerLauncher: ActivityResultLauncher<Intent>

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(android.R.style.Theme_Translucent_NoTitleBar)
        super.onCreate(savedInstanceState)

        val session = FilePickerSessionStore.current()
        if (session == null) {
            finish()
            return
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    FilePickerSessionStore.cancelActive()
                    finish()
                }
            }
        )

        filePickerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            try {
                if (result.resultCode == RESULT_OK && result.data != null) {
                    val selectedHandles = collectSelectedFiles(result.data, session.config.maxCount)
                    FilePickerSessionStore.completePicked(
                        result = selectedHandles.map { it.uri },
                        handles = selectedHandles,
                    )
                } else {
                    FilePickerSessionStore.cancelActive()
                }
            } finally {
                finish()
            }
        }

        try {
            filePickerLauncher.launch(createOpenDocumentIntent(session.config))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start file picker", e)
            FilePickerSessionStore.cancelActive()
            finish()
        }
    }

    private fun createOpenDocumentIntent(config: FilePickerConfig): Intent {
        val resolvedMimeTypes = FilePickerMimeTypePolicy.resolve(config.allowedMimeType)
        return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = resolvedMimeTypes.intentType
            if (resolvedMimeTypes.hasExtraMimeTypes) {
                putExtra(Intent.EXTRA_MIME_TYPES, resolvedMimeTypes.extraMimeTypes)
            }
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, config.maxCount > 1)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
    }

    private fun collectSelectedFiles(data: Intent?, maxCount: Int): List<PickedFileHandle> {
        val selectedHandles = mutableListOf<PickedFileHandle>()
        val clipData: ClipData? = data?.clipData
        if (clipData != null) {
            val itemCount = clipData.itemCount.coerceAtMost(maxCount)
            for (i in 0 until itemCount) {
                val uri = clipData.getItemAt(i).uri ?: continue
                openPickedFileHandle(uri)?.let { selectedHandles.add(it) }
            }
        } else {
            val uri = data?.data
            if (uri != null) {
                openPickedFileHandle(uri)?.let { selectedHandles.add(it) }
            }
        }
        return selectedHandles
    }

    private fun openPickedFileHandle(uri: Uri): PickedFileHandle? {
        val tookPersistable = tryTakePersistableReadPermission(uri)
        val metadata = queryFileMetadata(uri)
        val opened = openStreamAndLength(uri, hasDeclaredSize = metadata.size != null)
        if (opened == null) {
            if (tookPersistable) {
                releasePersistableReadPermission(applicationContext, uri)
            }
            return null
        }
        val displayName = metadata.displayName ?: FileUtil.getFileName(this, uri)
        val declaredSize = metadata.size ?: opened.length
        val appContext = applicationContext
        val onReleasePermission: (() -> Unit)? = if (tookPersistable) {
            { releasePersistableReadPermission(appContext, uri) }
        } else {
            null
        }
        return PickedFileHandle(
            uri = uri,
            displayName = displayName,
            declaredSize = declaredSize,
            inputStream = opened.inputStream,
            onReleasePermission = onReleasePermission,
        )
    }

    private fun tryTakePersistableReadPermission(uri: Uri): Boolean {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            return false
        }
        val alreadyPersisted = runCatching {
            contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        }.getOrDefault(false)
        if (alreadyPersisted) {
            return false
        }
        return try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "Persistable read permission not available for uri=$uri: ${e.message}")
            false
        } catch (e: Exception) {
            Log.w(TAG, "Failed to take persistable read permission for uri=$uri", e)
            false
        }
    }

    private fun releasePersistableReadPermission(appContext: Context, uri: Uri) {
        try {
            appContext.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to release persistable read permission for uri=$uri", e)
        }
    }

    private fun queryFileMetadata(uri: Uri): FileMetadata {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            return FileMetadata(displayName = null, size = null)
        }
        return try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    return@use FileMetadata(displayName = null, size = null)
                }
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val displayName = if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    cursor.getLong(sizeIndex).takeIf { it >= 0L }
                } else {
                    null
                }
                FileMetadata(displayName = displayName, size = size)
            } ?: FileMetadata(displayName = null, size = null)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query metadata for uri=$uri", e)
            FileMetadata(displayName = null, size = null)
        }
    }

    private fun openStreamAndLength(uri: Uri, hasDeclaredSize: Boolean): OpenedStream? {
        if (!hasDeclaredSize && uri.scheme == ContentResolver.SCHEME_CONTENT) {
            val afdResult = try {
                val afd = contentResolver.openAssetFileDescriptor(uri, "r")
                if (afd != null) {
                    val length = afd.length.takeIf { it >= 0L }
                    try {
                        OpenedStream(inputStream = afd.createInputStream(), length = length)
                    } catch (e: Exception) {
                        runCatching { afd.close() }
                        Log.w(TAG, "Failed to create input stream from AssetFileDescriptor for uri=$uri", e)
                        null
                    }
                } else {
                    null
                }
            } catch (e: Exception) {
                Log.w(TAG, "openAssetFileDescriptor failed for uri=$uri, falling back to openInputStream", e)
                null
            }
            if (afdResult != null) {
                return afdResult
            }
        }

        return try {
            val stream = contentResolver.openInputStream(uri)
            if (stream == null) {
                Log.e(TAG, "openInputStream returned null for uri=$uri")
                null
            } else {
                OpenedStream(inputStream = stream, length = null)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error validating file URI: $uri", e)
            null
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}
