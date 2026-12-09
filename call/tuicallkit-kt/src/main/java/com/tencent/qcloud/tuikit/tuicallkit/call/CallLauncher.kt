package com.tencent.qcloud.tuikit.tuicallkit.call

import android.os.SystemClock
import com.tencent.qcloud.tuikit.tuicallkit.R
import com.tencent.qcloud.tuikit.tuicallkit.call.incoming.IncomingBannerView
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitContext
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitLogger
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitPermission
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitToast
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.ai.AITranscriberStore
import io.trtc.tuikit.atomicxcore.api.ai.SourceLanguage
import io.trtc.tuikit.atomicxcore.api.ai.TranscriptionConfig
import io.trtc.tuikit.atomicxcore.api.call.CallEndReason
import io.trtc.tuikit.atomicxcore.api.call.CallListener
import io.trtc.tuikit.atomicxcore.api.call.CallMediaType
import io.trtc.tuikit.atomicxcore.api.call.CallParticipantStatus
import io.trtc.tuikit.atomicxcore.api.call.CallStore
import io.trtc.tuikit.atomicxcore.api.device.DeviceError
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal object CallLauncher {

    private val logger = CallKitLogger.getLogger("CallLauncher")

    private var isHangingUp = false
    private var isAnswering = false
    private var expandedIncomingCallId = ""
    private var preparedCallId = ""
    private var joiningCallId = ""
    private var transcriber: AITranscriberStore? = null
    private var runningCallId = ""
    private var appliedLanguage: SourceLanguage? = null
    private var transcriptionGeneration = 0
    private var isTranscriptionBusy = false
    private var didRetryStopTranscription = false
    private var lastTranscriptionRequestTime = 0L
    private const val TRANSCRIPTION_REQUEST_INTERVAL_MS = 500L
    private var incomingPermissionCallId = ""
    private var incomingPermissionInFlight = false
    private var permissionGeneration = 0

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private val callListener = object : CallListener() {
        override fun onCallEnded(callId: String, mediaType: CallMediaType, reason: CallEndReason, userId: String) {
            scope.launch { handleCallEnded(reason, userId) }
        }
    }

    fun init() {
        scope.launch {
            combine(
                CallStore.shared.observerState.activeCall,
                CallStore.shared.observerState.selfInfo
            ) { call, self -> "${call.callId}|${self.status}|${call.inviterId}|${call.mediaType}" }
                .distinctUntilChanged()
                .collect { routeToCurrentState() }
        }
        CallStore.shared.addListener(callListener)
        CallKitContext.addTopActivityObserver { activity ->
            if (activity != null) {
                scope.launch { restoreIncomingUIIfNeeded() }
            }
        }
        Ringtone
        subscribeDeviceErrors()
        setupTranscriptionObserver()
    }

    private fun subscribeDeviceErrors() {
        scope.launch {
            DeviceStore.shared().deviceState.microphoneLastError.collect { error ->
                if (error == DeviceError.OCCUPIED_ERROR) {
                    DeviceStore.shared().closeLocalMicrophone()
                }
            }
        }
    }

    private fun setupTranscriptionObserver() {
        scope.launch {
            CallKitConfig.shared.transcriptionChanged.collect { applyTranscriptionState() }
        }
        scope.launch {
            combine(
                CallStore.shared.observerState.activeCall,
                CallStore.shared.observerState.selfInfo
            ) { call, self -> "${call.callId}|${self.status}" }
                .distinctUntilChanged()
                .collect { applyTranscriptionState() }
        }
    }

    private val sourceLanguage: SourceLanguage
        get() = when (CallKitConfig.shared.transcriptionTargetLanguage) {
            "zh" -> SourceLanguage.CHINESE
            "en" -> SourceLanguage.ENGLISH
            "ko" -> SourceLanguage.KOREAN
            "ja" -> SourceLanguage.JAPANESE
            else -> SourceLanguage.CHINESE_ENGLISH
        }

    private fun applyTranscriptionState() {
        val state = CallStore.shared.observerState
        val callId = state.activeCall.value.callId
        if (transcriber != null && runningCallId != callId) {
            releaseTranscriber()
        }
        if (isTranscriptionBusy) {
            return
        }
        val shouldRun = CallKitConfig.shared.enableAITranscriber
            && callId.isNotEmpty()
            && state.selfInfo.value.status == CallParticipantStatus.Accept

        if (!shouldRun) {
            if (transcriber != null) {
                stopTranscriber()
            }
            return
        }
        didRetryStopTranscription = false
        if (transcriber == null) {
            startTranscriber(callId)
        } else if (appliedLanguage != sourceLanguage) {
            updateTranscriberLanguages()
        }
    }

    private fun sendTranscriptionRequest(
        send: (AITranscriberStore, CompletionHandler) -> Unit,
        onResult: (error: String?) -> Unit
    ) {
        val store = transcriber ?: return
        isTranscriptionBusy = true
        val generation = transcriptionGeneration
        val wait = lastTranscriptionRequestTime + TRANSCRIPTION_REQUEST_INTERVAL_MS - SystemClock.elapsedRealtime()
        scope.launch {
            if (wait > 0) {
                delay(wait)
            }
            if (generation != transcriptionGeneration) {
                return@launch
            }
            lastTranscriptionRequestTime = SystemClock.elapsedRealtime()
            send(store, object : CompletionHandler {
                override fun onSuccess() = finish(null)

                override fun onFailure(code: Int, desc: String) = finish("code=$code desc=$desc")

                private fun finish(error: String?) {
                    scope.launch {
                        if (generation != transcriptionGeneration) {
                            return@launch
                        }
                        isTranscriptionBusy = false
                        onResult(error)
                        applyTranscriptionState()
                    }
                }
            })
        }
    }

    private fun startTranscriber(callId: String) {
        val language = sourceLanguage
        transcriber = AITranscriberStore.create(callId)
        runningCallId = callId
        appliedLanguage = language
        sendTranscriptionRequest({ store, done ->
            store.startTranscription(language, TranscriptionConfig(enableTranslation = true), done)
        }) { error ->
            if (error == null) {
                return@sendTranscriptionRequest
            }
            logger.error("startTranscription failed: $error")
            transcriber = null
            runningCallId = ""
            appliedLanguage = null
            if (!CallKitConfig.shared.enableAITranscriber) {
                return@sendTranscriptionRequest
            }
            val context = CallKitContext.requireContext().applicationContext
            CallKitToast.show(context.getString(R.string.tuicallkit_cc_start_failed))
            CallKitConfig.shared.updateCurrentCallAITranscriber(false)
        }
    }

    private fun updateTranscriberLanguages() {
        val language = sourceLanguage
        appliedLanguage = language
        sendTranscriptionRequest({ store, done ->
            store.updateTranscription(language, TranscriptionConfig(enableTranslation = true), done)
        }) { error ->
            if (error != null) {
                logger.error("updateTranscription failed: $error")
            }
        }
    }

    private fun stopTranscriber() {
        sendTranscriptionRequest({ store, done -> store.stopTranscription(done) }) { error ->
            if (error != null) {
                logger.warn("stopTranscription failed: $error")
                if (!didRetryStopTranscription) {
                    didRetryStopTranscription = true
                    return@sendTranscriptionRequest
                }
            }
            didRetryStopTranscription = false
            transcriber = null
            runningCallId = ""
            appliedLanguage = null
        }
    }

    private fun releaseTranscriber() {
        transcriptionGeneration += 1
        isTranscriptionBusy = false
        didRetryStopTranscription = false
        transcriber?.stopTranscription(object : CompletionHandler {
            override fun onSuccess() {}
            override fun onFailure(code: Int, desc: String) {
                logger.warn("stopTranscription failed: code=$code desc=$desc")
            }
        })
        transcriber = null
        runningCallId = ""
        appliedLanguage = null
    }

    fun join(callId: String, completion: CompletionHandler?) {
        joiningCallId = callId
        CallStore.shared.join(callId, object : CompletionHandler {
            override fun onSuccess() {
                completion?.onSuccess()
            }

            override fun onFailure(code: Int, desc: String) {
                if (joiningCallId == callId) {
                    joiningCallId = ""
                }
                completion?.onFailure(code, desc)
            }
        })
    }

    fun hangup() {
        val callId = CallStore.shared.observerState.activeCall.value.callId
        if (isHangingUp || callId.isEmpty()) {
            return
        }
        isHangingUp = true
        CallStore.shared.hangup(object : CompletionHandler {
            override fun onSuccess() = resetHangingUp()
            override fun onFailure(code: Int, desc: String) {
                logger.error("hangup failed: code=$code desc=$desc")
                resetHangingUp()
            }
        })
    }

    fun acceptIncoming() {
        val call = CallStore.shared.observerState.activeCall.value
        val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
        val status = CallStore.shared.observerState.selfInfo.value.status
        val isIncomingWaiting = call.callId.isNotEmpty() && status == CallParticipantStatus.Waiting &&
            call.inviterId.isNotEmpty() && call.inviterId != selfID
        if (!isIncomingWaiting) {
            respondIncoming(accept = true)
            return
        }
        if (incomingPermissionInFlight) {
            return
        }
        incomingPermissionCallId = call.callId
        incomingPermissionInFlight = true
        val generation = permissionGeneration
        CallKitPermission.ensure(call.mediaType, "incoming-${call.callId}") { granted ->
            incomingPermissionInFlight = false
            val current = CallStore.shared.observerState.activeCall.value
            if (generation != permissionGeneration || current.callId != call.callId) {
                return@ensure
            }
            respondIncoming(accept = granted)
        }
    }

    fun rejectIncoming() {
        respondIncoming(accept = false)
    }

    private fun respondIncoming(accept: Boolean) {
        if (isAnswering) {
            return
        }
        isAnswering = true
        val handler = object : CompletionHandler {
            override fun onSuccess() = resetAnswering()
            override fun onFailure(code: Int, desc: String) {
                logger.error("respondIncoming(accept=$accept) failed: code=$code desc=$desc")
                resetAnswering()
            }
        }
        if (accept) {
            CallStore.shared.accept(handler)
        } else {
            CallStore.shared.reject(handler)
        }
    }

    private fun resetHangingUp() {
        scope.launch { isHangingUp = false }
    }

    private fun resetAnswering() {
        scope.launch { isAnswering = false }
    }

    private fun routeToCurrentState() {
        val call = CallStore.shared.observerState.activeCall.value
        val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
        val isOutgoing = call.inviterId.isNotEmpty() && call.inviterId == selfID
        val status = CallStore.shared.observerState.selfInfo.value.status

        if (call.callId.isEmpty()) {
            dismissAllCallUI()
            return
        }
        if (call.callId == joiningCallId && joiningCallId.isNotEmpty() &&
            status == CallParticipantStatus.Waiting) {
            return
        }

        when {
            status == CallParticipantStatus.Waiting && isOutgoing -> {
                prepareCall(call.callId)
                showCallViewIfNeeded()
                Ringtone.startDialTone()
            }
            status == CallParticipantStatus.Waiting -> {
                Ringtone.startRinging()
                routeIncoming(call.callId)
            }
            status == CallParticipantStatus.Accept -> {
                joiningCallId = ""
                CallWindow.dismissBanner()
                prepareCall(call.callId)
                showCallViewIfNeeded()
                Ringtone.stopAll()
            }
            status == CallParticipantStatus.None -> CallWindow.dismissBanner()
            else -> {}
        }
    }

    private fun routeIncoming(callId: String) {
        if (expandedIncomingCallId == callId || CallWindow.isShowing) {
            showCallViewIfNeeded()
            return
        }
        val isBackground = !CallKitContext.isAppRunningForeground()
        val isLocked = CallKitContext.isScreenLocked()
        val bannerEnabled = CallKitConfig.shared.enableIncomingBanner
        logger.info("routeIncoming locked=$isLocked background=$isBackground bannerEnabled=$bannerEnabled")
        when {
            isLocked -> showCallViewIfNeeded()
            isBackground && bannerEnabled -> Unit
            isBackground -> showCallViewIfNeeded()
            else -> showForegroundIncoming()
        }
    }

    private fun showForegroundIncoming() {
        if (CallKitConfig.shared.enableIncomingBanner) {
            showIncomingBanner()
        } else {
            showCallViewIfNeeded()
        }
    }

    private fun restoreIncomingUIIfNeeded() {
        val call = CallStore.shared.observerState.activeCall.value
        val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
        val status = CallStore.shared.observerState.selfInfo.value.status
        val isIncomingWaiting = call.callId.isNotEmpty() && status == CallParticipantStatus.Waiting &&
            call.inviterId.isNotEmpty() && call.inviterId != selfID
        if (!isIncomingWaiting || CallWindow.isShowing || CallWindow.isBannerShowing || CallKitContext.isScreenLocked()) {
            return
        }
        if (expandedIncomingCallId == call.callId) {
            showCallViewIfNeeded()
        } else {
            showForegroundIncoming()
        }
    }

    private fun showIncomingBanner() {
        if (CallWindow.isBannerShowing || CallWindow.isShowing) {
            return
        }
        val context = CallKitContext.topActivity() ?: CallKitContext.requireContext()
        val mediaType = CallStore.shared.observerState.activeCall.value.mediaType
        val banner = IncomingBannerView(context, mediaType)
        banner.reload()
        banner.onAccept = { acceptIncoming() }
        banner.onReject = { rejectIncoming() }
        banner.onExpand = {
            expandedIncomingCallId = CallStore.shared.observerState.activeCall.value.callId
            CallWindow.dismissBanner()
            showCallViewIfNeeded()
        }
        CallWindow.showBanner(banner)
    }

    private fun showCallViewIfNeeded() {
        if (CallWindow.isShowing) {
            return
        }
        CallWindow.showFullScreen()
    }

    private fun dismissAllCallUI() {
        permissionGeneration += 1
        if (incomingPermissionCallId.isNotEmpty()) {
            CallKitPermission.reset("incoming-$incomingPermissionCallId")
        }
        incomingPermissionCallId = ""
        incomingPermissionInFlight = false
        Ringtone.stopAll()
        CallWindow.dismissBanner()
        CallWindow.dismissFloat()
        if (CallWindow.isShowing) {
            CallWindow.dismiss()
        }
        CallKeepAliveService.stop(CallKitContext.requireContext())
        CallKitConfig.shared.resetCurrentCallAITranscriber()
        teardownCall()
        expandedIncomingCallId = ""
    }

    private fun handleCallEnded(reason: CallEndReason, userId: String) {
        joiningCallId = ""
        val call = CallStore.shared.observerState.activeCall.value
        val isMulti = call.chatGroupId.isNotEmpty() || call.inviteeIds.size > 1
        val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
        if (selfID.isNotEmpty() && userId != selfID && (!isMulti || reason == CallEndReason.EndByServer)) {
            val textRes = when (reason) {
                CallEndReason.Hangup,
                CallEndReason.Unknown,
                CallEndReason.Offline,
                CallEndReason.EndByServer -> R.string.tuicallkit_call_call_ended
                CallEndReason.Reject -> R.string.tuicallkit_call_peer_rejected
                CallEndReason.NoResponse -> R.string.tuicallkit_call_peer_no_answer
                CallEndReason.LineBusy -> R.string.tuicallkit_call_peer_busy
                CallEndReason.Canceled -> R.string.tuicallkit_call_peer_canceled
                else -> null
            }
            if (textRes != null) {
                val context = CallKitContext.requireContext()
                CallKitToast.show(context.getString(textRes))
            }
        }
        dismissAllCallUI()
    }

    private fun prepareCall(callId: String) {
        if (preparedCallId == callId) {
            return
        }
        preparedCallId = callId
        val isVideo = CallStore.shared.observerState.activeCall.value.mediaType == CallMediaType.Video
        setDefaultAudioRoute(earpiece = !isVideo)
    }

    private fun teardownCall() {
        preparedCallId = ""
        setDefaultAudioRoute(earpiece = false)
    }

    private fun setDefaultAudioRoute(earpiece: Boolean) {
        val targetId = if (earpiece) "speaker_0" else "speaker_1"
        val device = DeviceStore.shared().deviceState.speakerList.value.firstOrNull { it.deviceId == targetId } ?: return
        DeviceStore.shared().setCurrentSpeaker(device)
    }
}
