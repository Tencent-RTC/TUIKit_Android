package io.trtc.tuikit.chat.uikit.components.filepicker.impl

import android.net.Uri
import io.trtc.tuikit.chat.uikit.components.filepicker.FilePickerConfig
import io.trtc.tuikit.chat.uikit.components.filepicker.FilePickerListener
import java.io.Closeable
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

internal class PickedFileHandle(
    val uri: Uri,
    val displayName: String?,
    val declaredSize: Long?,
    private val inputStream: InputStream,
    private val onReleasePermission: (() -> Unit)? = null,
) : Closeable {

    private val streamTaken = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val permissionReleased = AtomicBoolean(false)

    fun takeInputStream(): InputStream? {
        if (closed.get() || !streamTaken.compareAndSet(false, true)) {
            return null
        }
        return inputStream
    }

    fun close(releasePermission: Boolean) {
        if (closed.compareAndSet(false, true)) {
            runCatching { inputStream.close() }
        }
        if (releasePermission && permissionReleased.compareAndSet(false, true)) {
            onReleasePermission?.let { release -> runCatching { release() } }
        }
    }

    override fun close() {
        close(releasePermission = true)
    }
}

internal object FilePickerSessionStore {

    private var activeSession: FilePickerSession? = null
    private val pendingHandles = ArrayDeque<PickedFileHandle>()

    @Synchronized
    fun start(config: FilePickerConfig, listener: FilePickerListener): Boolean {
        if (activeSession != null) {
            return false
        }
        activeSession = FilePickerSession(config, listener)
        return true
    }

    @Synchronized
    fun current(): FilePickerSession? = activeSession

    @Synchronized
    fun hasActiveSession(): Boolean = activeSession != null

    @Synchronized
    fun clear(): FilePickerSession? {
        val session = activeSession
        activeSession = null
        return session
    }

    @Synchronized
    fun takeHandle(uri: Uri): PickedFileHandle? {
        val iterator = pendingHandles.iterator()
        while (iterator.hasNext()) {
            val handle = iterator.next()
            if (handle.uri == uri) {
                iterator.remove()
                return handle
            }
        }
        return null
    }

    fun completePicked(result: List<Uri>, handles: List<PickedFileHandle> = emptyList()) {
        val staleHandles = mutableListOf<PickedFileHandle>()
        val listener = synchronized(this) {
            staleHandles.addAll(pendingHandles)
            pendingHandles.clear()
            pendingHandles.addAll(handles)
            val session = activeSession
            activeSession = null
            session?.listener
        }
        staleHandles.forEach { it.close(releasePermission = false) }
        try {
            listener?.onPicked(result)
        } finally {
            discardPendingHandles(releasePermission = false)
        }
    }

    fun cancelActive() {
        val listener = clear()?.listener
        discardPendingHandles(releasePermission = true)
        listener?.onCanceled()
    }

    private fun discardPendingHandles(releasePermission: Boolean) {
        val remaining = synchronized(this) {
            val copy = pendingHandles.toList()
            pendingHandles.clear()
            copy
        }
        remaining.forEach { it.close(releasePermission = releasePermission) }
    }
}

internal data class FilePickerSession(
    val config: FilePickerConfig,
    val listener: FilePickerListener,
)
