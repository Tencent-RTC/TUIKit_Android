package com.tencent.qcloud.tuikit.tuicallkit.common

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import io.trtc.tuikit.atomicxcore.api.call.CallMediaType
import java.util.UUID

internal enum class CallKitPermissionKind(val permission: String) {
    MICROPHONE(Manifest.permission.RECORD_AUDIO),
    CAMERA(Manifest.permission.CAMERA),
    OVERLAY(Manifest.permission.SYSTEM_ALERT_WINDOW)
}

internal object CallKitPermission {

    private val logger = CallKitLogger.getLogger("CallKitPermission")
    private val mainHandler = Handler(Looper.getMainLooper())
    private val shownDialogs = mutableSetOf<String>()
    private var requesting = false
    private var pendingKinds: List<CallKitPermissionKind> = emptyList()
    private var pendingSession = ""
    private var preDeniedKinds: List<CallKitPermissionKind> = emptyList()
    private var pendingCompletion: ((Boolean) -> Unit)? = null
    private data class WaitingRequest(
        val mediaType: CallMediaType?, val session: String, val completion: (Boolean) -> Unit
    )
    private val waiting = ArrayDeque<WaitingRequest>()

    val isEnsuring: Boolean
        get() = requesting

    fun ensure(mediaType: CallMediaType?, session: String, onBusy: (() -> Unit)? = null,
               completion: (Boolean) -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { ensure(mediaType, session, onBusy, completion) }
            return
        }
        if (requesting) {
            if (onBusy != null) {
                onBusy()
            } else {
                waiting.addLast(WaitingRequest(mediaType, session, completion))
            }
            return
        }
        val kinds = mutableListOf(CallKitPermissionKind.MICROPHONE)
        if (mediaType == CallMediaType.Video) {
            kinds.add(CallKitPermissionKind.CAMERA)
        }
        val context = CallKitContext.requireContext()
        val missing = kinds.filter {
            ContextCompat.checkSelfPermission(context, it.permission) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            completion(true)
            return
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        preDeniedKinds = missing.filter { prefs.contains(it.permission) }
        prefs.edit().apply {
            missing.forEach { putBoolean(it.permission, true) }
            apply()
        }
        requesting = true
        pendingKinds = missing
        pendingSession = session
        pendingCompletion = completion
        CallKitPermissionActivity.start(context, missing.map { it.permission }.toTypedArray())
    }

    fun onRequestResult(denied: Set<String>?) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onRequestResult(denied) }
            return
        }
        val completion = pendingCompletion ?: return
        val kinds = pendingKinds
        val session = pendingSession
        val preDenied = preDeniedKinds
        preDeniedKinds = emptyList()
        requesting = false
        pendingCompletion = null
        pendingKinds = emptyList()
        pendingSession = ""
        val missing = kinds.filter { kind ->
            denied == null || denied.contains(kind.permission) ||
                ContextCompat.checkSelfPermission(
                    CallKitContext.requireContext(), kind.permission
                ) != PackageManager.PERMISSION_GRANTED
        }
        completion(missing.isEmpty())
        missing.forEach { kind ->
            logger.warn("permission denied: $kind session=$session")
        }
        present(missing.filter { preDenied.contains(it) }, session, 0)
        drainWaiting()
    }

    private fun drainWaiting() {
        if (requesting || waiting.isEmpty()) {
            return
        }
        val next = waiting.removeFirst()
        ensure(next.mediaType, next.session, completion = next.completion)
    }

    fun reset(session: String) {
        mainHandler.post {
            shownDialogs.removeAll { it.startsWith("$session|") }
        }
    }

    private fun present(missing: List<CallKitPermissionKind>, session: String, index: Int) {
        if (index >= missing.size) {
            return
        }
        val kind = missing[index]
        val key = "$session|$kind"
        if (shownDialogs.contains(key)) {
            present(missing, session, index + 1)
            return
        }
        shownDialogs.add(key)
        CallKitPermissionDialog.show(kind) { continueNext ->
            if (continueNext) {
                present(missing, session, index + 1)
            }
        }
    }

    fun newOutgoingSession(): String = "outgoing-${UUID.randomUUID()}"

    private const val PREFS_NAME = "tuicallkit_permission_requested"
}
