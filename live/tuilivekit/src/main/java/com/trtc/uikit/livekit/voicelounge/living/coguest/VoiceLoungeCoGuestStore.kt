package com.trtc.uikit.livekit.voicelounge.living.coguest

import android.os.SystemClock
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.log.LiveKitLog
import com.trtc.uikit.livekit.common.theme.LiveDevicePermission
import com.trtc.uikit.livekit.common.theme.LiveToast
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeEvents
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeCallbackList
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeRole
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceFace
import com.trtc.uikit.livekit.voicelounge.voiceLoungeAppContext
import com.trtc.uikit.livekit.voicelounge.vlString
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.barrage.Barrage
import io.trtc.tuikit.atomicxcore.api.barrage.BarrageStore
import io.trtc.tuikit.atomicxcore.api.barrage.CustomMessageEvent
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.live.CoGuestStore
import io.trtc.tuikit.atomicxcore.api.live.GuestListener
import io.trtc.tuikit.atomicxcore.api.live.HostListener
import io.trtc.tuikit.atomicxcore.api.live.LiveSeatStore
import io.trtc.tuikit.atomicxcore.api.live.LiveUserInfo
import io.trtc.tuikit.atomicxcore.api.live.NoResponseReason
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

internal class VoiceLoungeCoGuestStore(private val liveID: String, private val role: VoiceLoungeRole) {
    enum class InvitationEvent { Received, Cancelled }

    private var scope: CoroutineScope? = null
    private var detachCoGuest: ((Boolean) -> Unit)? = null
    private var audienceReceivedInvitationHostID: String? = null
    private var isAcceptingInvitation = false
    private var invitationAcceptanceGeneration = 0L
    private var pendingApplicationSeatIndex: Int? = null
    private var isRequestingApplicationPermission = false
    private var applicationGeneration = 0L
    private val hostActionInFlightUserIDs = mutableSetOf<String>()
    private val hostSentInvitationSeats = mutableMapOf<String, Int>()
    private val autoCancelAttemptedUserIDs = mutableSetOf<String>()
    private val cancelledInviteesStillListed = mutableSetOf<String>()

    private var voiceAvatarKeysByUserID: Map<String, String> = emptyMap()
    private var selfFaceKey: String? = null
    private var shouldSendSelfVoiceAvatar = false
    private var lastFaceReplyAt = 0L
    private val logger = LiveKitLog.getVoiceRoomLogger("VoiceLoungeCoGuestStore")
    private val selfUserID: String get() = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()

    var onMicOpenRequested: (() -> Unit)? = null

    val invitationEvents = VoiceLoungeEvents<InvitationEvent>()
    val changes = VoiceLoungeCallbackList()
    val audienceSentApplicationSeatIndex: Int? get() = pendingApplicationSeatIndex
    val isAcceptingHostInvitation: Boolean get() = isAcceptingInvitation
    val voiceAvatar: Map<String, String> get() = voiceAvatarKeysByUserID
    val isOnSeat: Boolean
        get() {
            if (scope == null || role != VoiceLoungeRole.AUDIENCE) return false
            val userID = selfUserID
            return userID.isNotEmpty() && CoGuestStore.create(
                liveID
            ).coGuestState.connected.value.any { it.userID == userID }
        }

    fun activate() {
        if (liveID.isEmpty() || scope != null) return
        val store = CoGuestStore.create(liveID)
        val barrageStore = BarrageStore.create(liveID)
        val activeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = activeScope
        currentSessionScope = activeScope
        val state = store.coGuestState
        when (role) {
            VoiceLoungeRole.AUDIENCE -> {
                val listener = guestListener(activeScope)
                store.addGuestListener(listener)
                detachCoGuest = detach@{ roomEnded ->
                    store.removeGuestListener(listener)
                    if (currentSessionScope !== activeScope) return@detach
                    if (!roomEnded) {
                        val onSeat = state.connected.value.any { it.userID == selfUserID }
                        if (onSeat) {
                            store.disconnect(null)
                        } else if (pendingApplicationSeatIndex != null) {
                            store.cancelApplication(null)
                        }
                        audienceReceivedInvitationHostID?.let { store.rejectInvitation(it, null) }
                    }
                    if (currentSessionScope === activeScope) DeviceStore.shared().closeLocalMicrophone()
                }
                activeScope.launch {
                    state.connected.map { users -> users.any { it.userID == selfUserID } }.distinctUntilChanged()
                        .collect { onSeat ->
                            if (onSeat) {
                                pendingApplicationSeatIndex = null
                                isAcceptingInvitation = false
                            }
                            changes.send()
                        }
                }
            }

            VoiceLoungeRole.HOST -> {
                val listener = hostListener(activeScope)
                store.addHostListener(listener)
                detachCoGuest = { store.removeHostListener(listener) }
                val occupiedSeats = LiveSeatStore.create(liveID).liveSeatState.seatList.map { seats ->
                    seats.filter { it.userInfo.userID.isNotEmpty() }.associate { it.index to it.userInfo.userID }
                }.distinctUntilChanged()
                activeScope.launch {
                    combine(state.invitees, state.applicants, occupiedSeats) { _, _, _ -> Unit }.collect {
                        if (cancelledInviteesStillListed.isNotEmpty()) {
                            cancelledInviteesStillListed.retainAll(state.invitees.value.map { it.userID }.toSet())
                        }
                        cancelInvitationsForOccupiedSeats()
                        changes.send()
                    }
                }
            }
        }
        activeScope.launch {
            barrageStore.customMessageEvent.collect { event ->
                if (event is CustomMessageEvent.CustomMessageReceived) handleCustomMessage(event.barrage)
            }
        }
        selfFaceKey?.let { key ->
            if (selfUserID.isNotEmpty()) voiceAvatarKeysByUserID = voiceAvatarKeysByUserID + (selfUserID to key)
            shouldSendSelfVoiceAvatar = true
            sendSelfVoiceFace()
        }
        activeScope.launch {
            delay(VOICE_FACE_SYNC_DELAY_MS)
            barrageStore.sendCustomMessage(VOICE_FACE_REQUEST_BUSINESS_ID, "{}", null)
        }
    }

    fun deactivate(roomEnded: Boolean = false) {
        scope?.let { activeScope ->
            activeScope.cancel()
            detachCoGuest?.invoke(roomEnded)
            if (currentSessionScope === activeScope) currentSessionScope = null
            if (!roomEnded && selfFaceKey != null) {
                selfFaceKey = null
                shouldSendSelfVoiceAvatar = true
                sendSelfVoiceFace()
            }
        }
        scope = null
        detachCoGuest = null
        pendingApplicationSeatIndex = null
        isRequestingApplicationPermission = false
        applicationGeneration++
        audienceReceivedInvitationHostID = null
        isAcceptingInvitation = false
        hostActionInFlightUserIDs.clear()
        hostSentInvitationSeats.clear()
        autoCancelAttemptedUserIDs.clear()
        cancelledInviteesStillListed.clear()
        voiceAvatarKeysByUserID = emptyMap()
        selfFaceKey = null
        shouldSendSelfVoiceAvatar = false
        lastFaceReplyAt = 0L
        changes.send()
    }

    // MARK: Audience
    fun applyForSeat(seatIndex: Int) {
        val activeScope = scope ?: return
        if (currentSessionScope !== activeScope || role != VoiceLoungeRole.AUDIENCE) return
        if (isOnSeat || isAcceptingInvitation || pendingApplicationSeatIndex != null || showHostInvitationIfPending()) {
            return
        }
        if (isRequestingApplicationPermission || !canApplyToSeat(seatIndex)) return
        isRequestingApplicationPermission = true
        val invitationGeneration = invitationAcceptanceGeneration
        activeScope.launch {
            val granted = try {
                LiveDevicePermission.requestMicrophonePermission(voiceLoungeAppContext, showSettingTips = true)
            } finally {
                if (scope === activeScope) isRequestingApplicationPermission = false
            }
            if (!granted || !isActive || currentSessionScope !== activeScope) return@launch
            if (invitationAcceptanceGeneration != invitationGeneration || isOnSeat || isAcceptingInvitation || pendingApplicationSeatIndex != null || showHostInvitationIfPending()) return@launch
            if (canApplyToSeat(seatIndex)) sendSeatApplication(seatIndex)
        }
    }

    private fun canApplyToSeat(seatIndex: Int): Boolean {
        val seats = LiveSeatStore.create(liveID).liveSeatState.seatList.value
        val error = if (seatIndex == AUTO_SEAT_INDEX) {
            if (seats.none { it.index > 0 && !it.isLocked && it.userInfo.userID.isEmpty() }) {
                R.string.livekit_player_coguest_error_seat_full
            } else null
        } else {
            val seat = seats.firstOrNull { it.index == seatIndex && it.index > 0 }
            when {
                seat == null -> R.string.livekit_player_coguest_error_apply_failed
                seat.userInfo.userID.isNotEmpty() -> R.string.livekit_player_coguest_error_seat_occupied
                seat.isLocked -> R.string.livekit_player_coguest_error_seat_locked
                else -> null
            }
        }
        if (error == null) return true
        LiveToast.show(voiceLoungeAppContext, vlString(error))
        return false
    }

    fun cancelApplication() {
        if (scope == null || isOnSeat || pendingApplicationSeatIndex == null) return
        CoGuestStore.create(liveID).cancelApplication(null)
        clearApplication()
    }

    fun leaveSeat() {
        val activeScope = scope ?: return
        if (!isOnSeat) return
        CoGuestStore.create(liveID).disconnect(object : CompletionHandler {
            override fun onSuccess() {
                if (!activeScope.isActive || currentSessionScope !== activeScope) return
                DeviceStore.shared().closeLocalMicrophone()
            }

            override fun onFailure(code: Int, desc: String) {
                if (activeScope.isActive) LiveToast.show(voiceLoungeAppContext, VoiceLoungeErrorText.coGuest(code))
            }
        })
    }

    fun acceptInvitation() {
        val activeScope = scope ?: return
        val inviterID = audienceReceivedInvitationHostID ?: return
        if (currentSessionScope !== activeScope || isOnSeat || isAcceptingInvitation) return
        isAcceptingInvitation = true
        val generation = ++invitationAcceptanceGeneration
        audienceReceivedInvitationHostID = null
        cancelApplication()
        CoGuestStore.create(liveID).acceptInvitation(inviterID, object : CompletionHandler {
            override fun onSuccess() {
                activeScope.launch {
                    if (currentSessionScope === activeScope && invitationAcceptanceGeneration == generation) {
                        openMicrophone()
                    }
                }
            }

            override fun onFailure(code: Int, desc: String) {
                activeScope.launch {
                    if (currentSessionScope !== activeScope || invitationAcceptanceGeneration != generation) return@launch
                    isAcceptingInvitation = false
                    LiveToast.show(voiceLoungeAppContext, VoiceLoungeErrorText.coGuest(code))
                }
            }
        })
    }

    fun rejectInvitation() {
        val inviterID = audienceReceivedInvitationHostID ?: return
        audienceReceivedInvitationHostID = null
        CoGuestStore.create(liveID).rejectInvitation(inviterID, null)
    }

    fun showHostInvitationIfPending(): Boolean {
        if (audienceReceivedInvitationHostID == null || isOnSeat) return false
        invitationEvents.send(InvitationEvent.Received)
        return true
    }

    private fun sendSeatApplication(seatIndex: Int) {
        val activeScope = scope ?: return
        pendingApplicationSeatIndex = seatIndex
        val generation = ++applicationGeneration
        changes.send()
        CoGuestStore.create(liveID)
            .applyForSeat(seatIndex, APPLY_TIMEOUT_SECONDS, "{\"mediaType\":\"audio\"}", object : CompletionHandler {
                override fun onSuccess() = Unit

                override fun onFailure(code: Int, desc: String) {
                    activeScope.launch {
                        if (currentSessionScope !== activeScope || applicationGeneration != generation || isOnSeat) {
                            return@launch
                        }
                        logger.error("applyForSeat failed: code=$code, message=$desc")
                        clearApplication()
                        LiveToast.show(voiceLoungeAppContext, VoiceLoungeErrorText.coGuestApply(code))
                    }
                }
            })
    }

    private fun clearApplication() {
        if (pendingApplicationSeatIndex == null) return
        pendingApplicationSeatIndex = null
        applicationGeneration++
        changes.send()
    }

    private fun guestListener(activeScope: CoroutineScope) = object : GuestListener() {
        override fun onGuestApplicationResponded(isAccept: Boolean, hostUser: LiveUserInfo) {
            activeScope.launch {
                if (isAccept) {
                    openMicrophone()
                } else {
                    val seatIndex = pendingApplicationSeatIndex ?: return@launch
                    clearApplication()
                    val isSeatTaken = seatIndex >= 0 && LiveSeatStore.create(liveID).liveSeatState.seatList.value.any {
                        it.index == seatIndex && it.userInfo.userID.isNotEmpty() && it.userInfo.userID != selfUserID
                    }
                    LiveToast.show(
                        voiceLoungeAppContext,
                        vlString(
                            if (isSeatTaken) R.string.livekit_voicelounge_comic_seat_taken_reapply
                            else R.string.livekit_player_coguest_error_rejected,
                        ),
                    )
                }
            }
        }

        override fun onGuestApplicationNoResponse(reason: NoResponseReason) {
            activeScope.launch {
                LiveToast.show(
                    voiceLoungeAppContext,
                    vlString(
                        if (reason == NoResponseReason.ALREADY_SEATED) R.string.livekit_player_coguest_error_already_seated
                        else R.string.livekit_player_coguest_error_timeout,
                    ),
                )
                clearApplication()
            }
        }

        override fun onKickedOffSeat(seatIndex: Int, hostUser: LiveUserInfo) {
            activeScope.launch {
                if (currentSessionScope !== activeScope) return@launch
                isAcceptingInvitation = false
                invitationAcceptanceGeneration++
                DeviceStore.shared().closeLocalMicrophone()
                clearApplication()
                LiveToast.show(voiceLoungeAppContext, vlString(R.string.livekit_voicelounge_comic_kicked_off))
            }
        }

        override fun onHostInvitationReceived(hostUser: LiveUserInfo) {
            activeScope.launch {
                if (isOnSeat) return@launch
                audienceReceivedInvitationHostID = hostUser.userID
                invitationEvents.send(InvitationEvent.Received)
            }
        }

        override fun onHostInvitationCancelled(hostUser: LiveUserInfo) {
            activeScope.launch {
                if (audienceReceivedInvitationHostID != hostUser.userID) return@launch
                audienceReceivedInvitationHostID = null
                invitationEvents.send(InvitationEvent.Cancelled)
            }
        }
    }

    // MARK: Host
    fun isHostActionInFlight(userID: String): Boolean = userID in hostActionInFlightUserIDs

    fun isSeatInviting(seatIndex: Int): Boolean = scope != null && CoGuestStore.create(
        liveID
    ).coGuestState.invitees.value.any { hostSentInvitationSeats[it.userID] == seatIndex }

    fun inviteToSeat(userID: String, seatIndex: Int) {
        if (scope == null || role != VoiceLoungeRole.HOST) return
        if (CoGuestStore.create(liveID).coGuestState.invitees.value.any { it.userID == userID }) return
        runHostAction(userID, didFinish = { code, _ ->
            if (code != null) hostSentInvitationSeats.remove(userID)
        }) { store, completion ->
            autoCancelAttemptedUserIDs.remove(userID)
            hostSentInvitationSeats[userID] = seatIndex
            store.inviteToSeat(userID, seatIndex, INVITE_TIMEOUT_SECONDS, "", completion)
        }
    }

    fun cancelInvitation(userID: String, automatic: Boolean = false) {
        if (userID in cancelledInviteesStillListed) return
        runHostAction(userID, showError = !automatic, didFinish = { code, desc ->
            if (code == null) {
                hostSentInvitationSeats.remove(userID)
                autoCancelAttemptedUserIDs.remove(userID)
                if (CoGuestStore.create(liveID).coGuestState.invitees.value.any { it.userID == userID }) {
                    cancelledInviteesStillListed.add(userID)
                }
            } else if (automatic) {
                logger.warn("auto cancel invitation failed: code=$code, message=$desc")
            }
        }) { store, completion ->
            if (automatic) autoCancelAttemptedUserIDs.add(userID)
            store.cancelInvitation(userID, completion)
        }
    }

    fun acceptApplication(userID: String) {
        runHostAction(userID, didFinish = { code, _ ->
            if (code == ERROR_SEAT_OCCUPIED) CoGuestStore.create(liveID).rejectApplication(userID, null)
        }) { store, completion ->
            store.acceptApplication(userID, completion)
        }
    }

    fun rejectApplication(userID: String) {
        runHostAction(userID) { store, completion -> store.rejectApplication(userID, completion) }
    }

    private fun runHostAction(
        userID: String,
        showError: Boolean = true,
        didFinish: ((Int?, String) -> Unit)? = null,
        action: (CoGuestStore, CompletionHandler) -> Unit,
    ) {
        val activeScope = scope ?: return
        if (role != VoiceLoungeRole.HOST || userID.isEmpty() || !hostActionInFlightUserIDs.add(userID)) return
        fun finish(code: Int?, desc: String) {
            if (!activeScope.isActive) return
            hostActionInFlightUserIDs.remove(userID)
            didFinish?.invoke(code, desc)
            if (showError && code != null) LiveToast.show(voiceLoungeAppContext, VoiceLoungeErrorText.coGuest(code))
            cancelInvitationsForOccupiedSeats()
            changes.send()
        }
        action(CoGuestStore.create(liveID), object : CompletionHandler {
            override fun onSuccess() = finish(null, "")
            override fun onFailure(code: Int, desc: String) = finish(code, desc)
        })
        changes.send()
    }

    private fun cancelInvitationsForOccupiedSeats() {
        if (hostSentInvitationSeats.isEmpty()) return
        val seats = LiveSeatStore.create(liveID).liveSeatState.seatList.value
        for (invitee in CoGuestStore.create(liveID).coGuestState.invitees.value) {
            val userID = invitee.userID
            if (userID in hostActionInFlightUserIDs || userID in autoCancelAttemptedUserIDs) continue
            val index = hostSentInvitationSeats[userID] ?: continue
            if (index < 0) continue
            if (seats.any { it.index == index && it.userInfo.userID.isNotEmpty() && it.userInfo.userID != userID }) {
                cancelInvitation(userID, automatic = true)
            }
        }
    }

    private fun hostListener(activeScope: CoroutineScope) = object : HostListener() {
        override fun onHostInvitationResponded(isAccept: Boolean, guestUser: LiveUserInfo) {
            if (isAccept) return
            activeScope.launch {
                LiveToast.show(
                    voiceLoungeAppContext,
                    vlString(R.string.livekit_voicelounge_comic_invite_rejected, displayName(guestUser))
                )
            }
        }

        override fun onHostInvitationNoResponse(guestUser: LiveUserInfo, reason: NoResponseReason) {
            activeScope.launch {
                LiveToast.show(
                    voiceLoungeAppContext,
                    vlString(R.string.livekit_voicelounge_comic_invite_timeout, displayName(guestUser))
                )
            }
        }
    }

    // MARK: Microphone
    fun openMicrophone() {
        val activeScope = scope ?: return
        activeScope.launch {
            if (currentSessionScope !== activeScope) return@launch
            val granted =
                LiveDevicePermission.requestMicrophonePermission(voiceLoungeAppContext, showSettingTips = true)
            if (granted && isActive && currentSessionScope === activeScope) {
                DeviceStore.shared().openLocalMicrophone(null)
            }
        }
    }

    fun requestOpenMicrophone(userID: String) {
        if (scope == null || role != VoiceLoungeRole.HOST || userID.isEmpty()) return
        val payload = JSONObject().put("user", userID).toString()
        BarrageStore.create(liveID).sendCustomMessage(MIC_OPEN_BUSINESS_ID, payload, null)
    }

    private fun handleMicOpenRequest(barrage: Barrage) {
        if (!isOnSeat) return
        val json = parse(barrage.data) ?: return
        if (json.optString("user") == selfUserID) onMicOpenRequested?.invoke()
    }

    // MARK: Voice Avatar

    fun updateSelfVoiceFace(key: String?) {
        if (selfFaceKey == key && !shouldSendSelfVoiceAvatar) return
        selfFaceKey = key
        shouldSendSelfVoiceAvatar = true
        val userID = selfUserID
        if (userID.isNotEmpty()) updateVoiceFace(userID, key)
        sendSelfVoiceFace()
    }

    private fun sendSelfVoiceFace() {
        val activeScope = scope ?: return
        val userID = selfUserID
        if (!shouldSendSelfVoiceAvatar || userID.isEmpty()) return
        shouldSendSelfVoiceAvatar = false
        val key = selfFaceKey
        val payload = JSONObject().put("u", userID).put("k", key.orEmpty()).put("i", VoiceFace.aiIndex(key)).toString()
        BarrageStore.create(liveID).sendCustomMessage(VOICE_FACE_BUSINESS_ID, payload, object : CompletionHandler {
            override fun onSuccess() = Unit
            override fun onFailure(code: Int, desc: String) {
                logger.warn("send voice face failed: code=$code desc=$desc")
                if (activeScope.isActive && selfFaceKey == key) shouldSendSelfVoiceAvatar = true
            }
        })
    }

    private fun handleVoiceFace(barrage: Barrage) {
        val json = parse(barrage.data) ?: return
        val user = json.optString("u").ifEmpty { barrage.sender.userID }
        if (user.isEmpty()) return
        if (user == selfUserID) return
        val key: String? = if (json.has("k")) {
            json.optString("k").ifEmpty { null }
        } else {
            VoiceFace.fromAiIndex(json.optInt("i", -1))
        }
        updateVoiceFace(user, key)
    }

    private fun updateVoiceFace(userID: String, key: String?) {
        val before = voiceAvatarKeysByUserID
        voiceAvatarKeysByUserID = if (key == null) before - userID else before + (userID to key)
        if (voiceAvatarKeysByUserID != before) changes.send()
    }

    private fun handleVoiceFaceRequest(barrage: Barrage) {
        if (barrage.sender.userID == selfUserID || selfFaceKey == null) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastFaceReplyAt < VOICE_FACE_REPLY_THROTTLE_MS) return
        lastFaceReplyAt = now
        shouldSendSelfVoiceAvatar = true
        sendSelfVoiceFace()
    }

    // MARK: Custom Messages
    private fun handleCustomMessage(barrage: Barrage) {
        when {
            role == VoiceLoungeRole.AUDIENCE && barrage.businessID == MIC_OPEN_BUSINESS_ID -> handleMicOpenRequest(
                barrage
            )

            barrage.businessID == VOICE_FACE_BUSINESS_ID -> handleVoiceFace(barrage)
            barrage.businessID == VOICE_FACE_REQUEST_BUSINESS_ID -> handleVoiceFaceRequest(barrage)
        }
    }

    private fun parse(data: String): JSONObject? = runCatching { JSONObject(data) }.getOrNull()

    companion object {
        const val VOICE_FACE_BUSINESS_ID = "vl_voice_face"
        const val VOICE_FACE_REQUEST_BUSINESS_ID = "vl_voice_face_req"

        private var currentSessionScope: CoroutineScope? = null
        private const val MIC_OPEN_BUSINESS_ID = "vl_mic_open"
        private const val VOICE_FACE_SYNC_DELAY_MS = 1_000L
        private const val VOICE_FACE_REPLY_THROTTLE_MS = 1_500L
        private const val APPLY_TIMEOUT_SECONDS = 60
        private const val INVITE_TIMEOUT_SECONDS = 30
        private const val AUTO_SEAT_INDEX = -1
        private const val ERROR_SEAT_OCCUPIED = 100_210

        private fun displayName(user: LiveUserInfo): String = user.userName.ifEmpty { user.userID }
    }
}

internal object VoiceLoungeErrorText {
    fun coGuest(code: Int): String = vlString(keys[code] ?: R.string.livekit_player_coguest_error_operation_failed)

    fun coGuestApply(code: Int): String = vlString(keys[code] ?: R.string.livekit_player_coguest_error_apply_failed)

    private val keys: Map<Int, Int> = mapOf(
        100_004 to R.string.livekit_player_coguest_error_room_not_exist,
        100_005 to R.string.livekit_player_coguest_error_not_room_member,
        100_200 to R.string.livekit_player_coguest_error_seat_locked,
        100_202 to R.string.livekit_player_coguest_error_already_requesting,
        100_203 to R.string.livekit_player_coguest_error_already_on_seat,
        100_205 to R.string.livekit_player_coguest_error_seat_full,
        100_210 to R.string.livekit_player_coguest_error_seat_occupied,
        100_211 to R.string.livekit_player_coguest_error_not_supported,
    )
}
