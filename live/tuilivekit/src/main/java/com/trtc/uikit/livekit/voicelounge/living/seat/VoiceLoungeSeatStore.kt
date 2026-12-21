package com.trtc.uikit.livekit.voicelounge.living.seat

import androidx.annotation.ColorInt
import com.trtc.uikit.livekit.common.log.LiveKitLog
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeCallbackList
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeRole
import com.trtc.uikit.livekit.voicelounge.living.coguest.VoiceLoungeCoGuestStore
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeSeatLayout
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeSettings
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeSkin
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.live.LiveAudienceStore
import io.trtc.tuikit.atomicxcore.api.live.LiveSeatStore
import io.trtc.tuikit.atomicxcore.api.live.MoveSeatPolicy
import io.trtc.tuikit.atomicxcore.api.live.Role
import io.trtc.tuikit.atomicxcore.api.live.SeatInfo
import io.trtc.tuikit.atomicxcore.api.live.SeatUserInfo
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal class VoiceLoungeSeatStore(
    val liveID: String,
    val role: VoiceLoungeRole,
    val coGuest: VoiceLoungeCoGuestStore,
    val settings: VoiceLoungeSettings,
) {
    val layout: VoiceLoungeSeatLayout get() = settings.seatLayout
    val skin: VoiceLoungeSkin get() = settings.skin
    val seats: List<VoiceLoungeSeat> get() = displayedSeats
    val hasNoFreeGuestSeat: Boolean
        get() = seats.none { !it.isHostSeat && it.state == VoiceLoungeSeat.State.EMPTY }
    val isSelfMicOff: Boolean
        get() {
            if (sessionScope == null || DeviceStore.shared().deviceState.microphoneStatus.value != DeviceStatus.ON) {
                return true
            }
            return findSelfSeatUser(LiveSeatStore.create(liveID).liveSeatState.seatList.value)?.isMicOff ?: true
        }

    var isHostMicOff = false
        set(value) {
            if (field == value) return
            field = value
            refresh()
        }

    val changes = VoiceLoungeCallbackList()
    val selfSeat: VoiceLoungeSeat?
        get() = seats.firstOrNull {
            it.state == VoiceLoungeSeat.State.OCCUPIED && it.userID.isNotEmpty() && it.userID == selfUserID
        }

    private var displayedSeats = VoiceLoungeSeatTemplate.seats(VoiceLoungeSeatLayout.ONE_V8, "", "")
    private var remoteUserVolume: Map<String, Int> = emptyMap()
    private var localMicInputVolume = 0
    private var adminUserIDs: Set<String> = emptySet()
    private var sessionScope: CoroutineScope? = null
    private var audienceScope: CoroutineScope? = null
    private val logger = LiveKitLog.getVoiceRoomLogger("VoiceLoungeSeatStore")
    private val selfUserID: String get() = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
    private val settingsSubscription = settings.changes.subscribe { refresh(force = true) }

    fun activate() {
        if (sessionScope != null) return
        val state = LiveSeatStore.create(liveID).liveSeatState
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        sessionScope = scope
        scope.launch {
            combine(state.seatList, state.speakingUsers) { _, volumes -> volumes }.collect { volumes ->
                remoteUserVolume = volumes
                refresh()
            }
        }
        val device = DeviceStore.shared().deviceState
        scope.launch {
            combine(device.microphoneStatus, device.currentMicVolume) { status, volume ->
                val isOn = status == DeviceStatus.ON
                isOn to if (isOn) volume else 0
            }.distinctUntilChanged().collect { (_, volume) ->
                localMicInputVolume = volume
                refresh()
            }
        }
    }

    fun activateAudienceList() {
        if (audienceScope != null) return
        val store = LiveAudienceStore.create(liveID)
        val state = store.liveAudienceState
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        audienceScope = scope
        scope.launch {
            combine(state.audienceList, state.adminList) { _, admins -> admins }.collect { admins ->
                adminUserIDs = admins.map { it.userID }.filter { it.isNotEmpty() }.toSet()
                refresh()
            }
        }
        store.fetchAudienceList(null)
    }

    fun deactivate() {
        sessionScope?.cancel()
        sessionScope = null
        audienceScope?.cancel()
        audienceScope = null
        remoteUserVolume = emptyMap()
        localMicInputVolume = 0
        adminUserIDs = emptySet()
        isHostMicOff = false
        refresh()
    }

    fun release() {
        deactivate()
        settingsSubscription.close()
    }

    fun moveCandidates(targetIndex: Int): List<SeatInfo> {
        if (role != VoiceLoungeRole.HOST || sessionScope == null) return emptyList()
        val hostID = selfUserID.ifEmpty { return emptyList() }
        val guestIndices =
            seats.filterNot { it.isHostSeat || it.index == layout.headlinerSeatIndex }.map { it.index }.toSet()
        return seatMoveCandidates(
            LiveSeatStore.create(liveID).liveSeatState.seatList.value, targetIndex, guestIndices, hostID,
        )
    }

    fun moveUserToSeat(userID: String, sourceIndex: Int, targetIndex: Int, completion: CompletionHandler): Boolean {
        if (moveCandidates(targetIndex).none { it.index == sourceIndex && it.userInfo.userID == userID }) return false
        LiveSeatStore.create(liveID).moveUserToSeat(userID, targetIndex, MoveSeatPolicy.ABORT_WHEN_OCCUPIED, completion)
        return true
    }

    fun handleSelfMicButtonClick(): Boolean {
        if (sessionScope == null) return true
        val store = LiveSeatStore.create(liveID)
        val user = findSelfSeatUser(store.liveSeatState.seatList.value) ?: return true
        if (user.microphoneStatus == DeviceStatus.ON) {
            store.muteMicrophone()
            return true
        }
        if (!user.allowOpenMicrophone) return false
        openSelfMicrophone()
        return true
    }

    fun openSelfMicrophone() {
        if (sessionScope == null) return
        LiveSeatStore.create(liveID).unmuteMicrophone(object : CompletionHandler {
            override fun onSuccess() = Unit
            override fun onFailure(code: Int, desc: String) {
                logger.error("unmute self failed: code=$code, message=$desc")
            }
        })
        if (DeviceStore.shared().deviceState.microphoneStatus.value != DeviceStatus.ON) coGuest.openMicrophone()
    }

    private fun findSelfSeatUser(seatList: List<SeatInfo>): SeatUserInfo? {
        val userID = selfUserID
        if (userID.isEmpty()) return null
        return seatList.firstOrNull { it.userInfo.userID == userID }?.userInfo
    }

    private fun refresh(force: Boolean = false) {
        val base = VoiceLoungeSeatTemplate.seats(layout, settings.hostName, settings.hostAvatarURL)
        val seatList =
            if (sessionScope == null) emptyList() else LiveSeatStore.create(liveID).liveSeatState.seatList.value
        val next = displaySeats(base, seatList).toMutableList()
        if (role == VoiceLoungeRole.HOST) {
            val index = next.indexOfFirst { it.isHostSeat }
            if (index >= 0) next[index] = next[index].copy(isMuted = isHostMicOff)
        }
        val accent = skin.mid
        for (i in next.indices) next[i] = next[i].copy(accentColor = accent)
        if (!force && next == displayedSeats) return
        displayedSeats = next
        changes.send()
    }

    private fun displaySeats(base: List<VoiceLoungeSeat>, seatList: List<SeatInfo>): List<VoiceLoungeSeat> =
        base.map { seat ->
            var result = seat
            val sdk = seatList.firstOrNull { it.index == seat.index }
            if (sdk != null) {
                val info = sdk.userInfo
                if (info.userID.isNotEmpty()) {
                    val name = if (info.userID == settings.hostUserID) settings.hostName else ""
                    result = result.copy(
                        state = VoiceLoungeSeat.State.OCCUPIED,
                        userID = info.userID,
                        name = name.ifEmpty { info.userName.ifEmpty { info.userID } },
                        avatarURL = info.avatarURL,
                        isMuted = if (info.userID == selfUserID) isSelfMicOff else info.isMicOff,
                        userRole = info.role,
                        isInAdminList = info.userID in adminUserIDs,
                    )
                } else if (sdk.isLocked) {
                    result = result.copy(state = VoiceLoungeSeat.State.LOCKED)
                }
            }
            if (result.isHostSeat && result.userID.isEmpty()) {
                result = result.copy(userID = settings.hostUserID)
            }
            result.copy(isSpeaking = result.state == VoiceLoungeSeat.State.OCCUPIED && isSpeaking(result.userID))
        }

    private fun isSpeaking(userID: String): Boolean {
        if (userID.isEmpty()) return false
        if (userID == selfUserID) return localMicInputVolume > SPEAKING_VOLUME_THRESHOLD
        return (remoteUserVolume[userID] ?: 0) > SPEAKING_VOLUME_THRESHOLD
    }

    companion object {
        private const val SPEAKING_VOLUME_THRESHOLD = 5
    }
}

private fun seatMoveCandidates(
    seats: List<SeatInfo>, targetIndex: Int, guestIndices: Set<Int>, hostID: String,
): List<SeatInfo> {
    val target = seats.firstOrNull { it.index == targetIndex } ?: return emptyList()
    if (targetIndex !in guestIndices || target.isLocked || target.userInfo.userID.isNotEmpty()) return emptyList()
    return seats.filter {
        it.index in guestIndices && it.userInfo.userID.isNotEmpty() && it.userInfo.userID != hostID
    }.sortedBy { it.index }
}

internal data class VoiceLoungeSeat(
    val index: Int,
    val state: State = State.EMPTY,
    val name: String = "",
    val avatarURL: String = "",
    val userID: String = "",
    val userRole: Role? = null,
    val isSpeaking: Boolean = false,
    val isMuted: Boolean = false,
    private val isInAdminList: Boolean = false,
    @ColorInt val accentColor: Int? = null,
) {
    val isHostSeat: Boolean get() = index == VoiceLoungeSeatTemplate.HOST_SEAT_INDEX
    val isAdmin: Boolean get() = userRole == Role.ADMIN || isInAdminList

    enum class State {
        EMPTY, OCCUPIED, LOCKED,
    }
}

internal val VoiceLoungeSeatLayout.headlinerSeatIndex: Int?
    get() = if (this == VoiceLoungeSeatLayout.TWO_V8) 1 else null

internal object VoiceLoungeSeatTemplate {
    const val HOST_SEAT_INDEX = 0

    fun seats(layout: VoiceLoungeSeatLayout, hostName: String, hostAvatarURL: String): List<VoiceLoungeSeat> {
        val hostState = if (hostName.isEmpty()) VoiceLoungeSeat.State.EMPTY else VoiceLoungeSeat.State.OCCUPIED
        val host = VoiceLoungeSeat(HOST_SEAT_INDEX, hostState, hostName, hostAvatarURL)
        val lastSeatIndex = when (layout) {
            VoiceLoungeSeatLayout.ONE_V8, VoiceLoungeSeatLayout.ONE_V8X -> 8
            VoiceLoungeSeatLayout.TWO_V8 -> 9
            VoiceLoungeSeatLayout.DUO -> 1
        }
        return listOf(host) + (HOST_SEAT_INDEX + 1..lastSeatIndex).map { VoiceLoungeSeat(it) }
    }
}

internal val SeatUserInfo.isMicOff: Boolean
    get() = microphoneStatus != DeviceStatus.ON || !allowOpenMicrophone
