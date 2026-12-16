package com.trtc.uikit.livekit.voicelounge.living.seat

import androidx.annotation.ColorInt
import com.trtc.uikit.livekit.common.log.LiveKitLog
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeBag
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeSignal
import com.trtc.uikit.livekit.voicelounge.addTo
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

    var seats: List<VoiceLoungeSeat> = VoiceLoungeSeatTemplate.seats(VoiceLoungeSeatLayout.ONE_V8, "", "")
        private set
    var isHostMicOff = false
        set(value) {
            if (field == value) return
            field = value
            refresh()
        }

    val changes = VoiceLoungeSignal()
    val cancelApplicationPrompts = VoiceLoungeSignal()
    val leavePrompts = VoiceLoungeSignal()

    private var speakingUsers: Map<String, Int> = emptyMap()
    private var localMicVolume = 0
    private var adminUserIDs: Set<String> = emptySet()
    private var isStaleCleanupEnabled = false
    private var hasCleanedStaleSeats = false
    private var hasCleanedStaleAdmins = false

    private var seatStore: LiveSeatStore? = null
    private var audienceStore: LiveAudienceStore? = null
    private var sessionScope: CoroutineScope? = null
    private var audienceScope: CoroutineScope? = null
    private val bindings = VoiceLoungeBag()
    private val logger = LiveKitLog.getVoiceRoomLogger("VoiceLoungeSeatStore")

    init {
        settings.changes.subscribe { refresh(force = true) }.addTo(bindings)
    }

    fun activate() {
        if (seatStore != null) return
        val store = LiveSeatStore.create(liveID)
        seatStore = store
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        sessionScope = scope
        val state = store.liveSeatState
        scope.launch {
            combine(
                state.seatList, state.speakingUsers
            ) { list, speaking -> list to speaking }.collect { (_, speaking) -> applySeatState(speaking) }
        }
        val device = DeviceStore.shared().deviceState
        scope.launch {
            combine(device.microphoneStatus, device.currentMicVolume) { status, volume ->
                val isOn = status == DeviceStatus.ON
                isOn to if (isOn) volume else 0
            }.distinctUntilChanged().collect { (_, volume) ->
                localMicVolume = volume
                refresh()
            }
        }
    }

    fun activateAudienceList() {
        if (audienceStore != null) return
        val store = LiveAudienceStore.create(liveID)
        audienceStore = store
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        audienceScope = scope
        val state = store.liveAudienceState
        scope.launch {
            combine(
                state.audienceList, state.adminList
            ) { audiences, admins -> audiences to admins }.collect { (_, admins) ->
                adminUserIDs = admins.map { it.userID }.filter { it.isNotEmpty() }.toSet()
                cleanStaleAdminsIfNeeded()
                refresh()
            }
        }
        store.fetchAudienceList(null)
    }

    fun enableStaleCleanup() {
        if (role != VoiceLoungeRole.HOST) return
        isStaleCleanupEnabled = true
        cleanStaleSeatsIfNeeded()
        cleanStaleAdminsIfNeeded()
    }

    fun deactivate() {
        sessionScope?.cancel()
        sessionScope = null
        audienceScope?.cancel()
        audienceScope = null
        seatStore = null
        audienceStore = null
        speakingUsers = emptyMap()
        localMicVolume = 0
        adminUserIDs = emptySet()
        isStaleCleanupEnabled = false
        hasCleanedStaleSeats = false
        hasCleanedStaleAdmins = false
        isHostMicOff = false
        refresh()
    }

    fun release() {
        deactivate()
        bindings.clear()
    }

    fun promptCancelApplication() = cancelApplicationPrompts.send()

    fun promptLeave() = leavePrompts.send()

    val hasNoFreeGuestSeat: Boolean
        get() = seats.none { it.role != VoiceLoungeSeat.Role.HOST && it.state == VoiceLoungeSeat.State.EMPTY }

    val isSelfMicOff: Boolean
        get() {
            if (DeviceStore.shared().deviceState.microphoneStatus.value != DeviceStatus.ON) return true
            return selfSeatUser?.isMicOff ?: true
        }

    fun toggleSelfMicrophone(): Boolean {
        val user = selfSeatUser ?: return true
        val store = seatStore ?: return true
        if (user.microphoneStatus == DeviceStatus.ON) {
            store.muteMicrophone()
            return true
        }
        if (!user.allowOpenMicrophone) return false
        unmuteSelfMicrophone()
        return true
    }

    fun unmuteSelfMicrophone() {
        val store = seatStore ?: return
        store.unmuteMicrophone(object : CompletionHandler {
            override fun onSuccess() = Unit
            override fun onFailure(code: Int, desc: String) {
                logger.error("unmute self failed: code=$code, message=$desc")
            }
        })
        if (DeviceStore.shared().deviceState.microphoneStatus.value != DeviceStatus.ON) coGuest.openMicrophone()
    }

    private val selfUserID: String get() = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()

    private val selfSeatUser: SeatUserInfo?
        get() {
            val id = selfUserID
            if (id.isEmpty()) return null
            val seatList = seatStore?.liveSeatState?.seatList?.value.orEmpty()
            return seatList.firstOrNull { it.userInfo.userID == id }?.userInfo
        }

    private fun applySeatState(speakingUsers: Map<String, Int>) {
        this.speakingUsers = speakingUsers
        if (role == VoiceLoungeRole.HOST) cleanStaleSeatsIfNeeded()
        refresh()
    }

    private fun cleanStaleSeatsIfNeeded() {
        val seatStore = seatStore ?: return
        if (role != VoiceLoungeRole.HOST || !isStaleCleanupEnabled || hasCleanedStaleSeats) return
        hasCleanedStaleSeats = true
        val selfID = selfUserID
        val stale =
            seatStore.liveSeatState.seatList.value.map { it.userInfo.userID }.filter { it.isNotEmpty() && it != selfID }
        if (stale.isEmpty()) return
        logger.info("clean stale seats on start: $stale")
        stale.forEach { seatStore.kickUserOutOfSeat(it, null) }
    }

    private fun cleanStaleAdminsIfNeeded() {
        val audienceStore = audienceStore ?: return
        if (role != VoiceLoungeRole.HOST || !isStaleCleanupEnabled || hasCleanedStaleAdmins) return
        hasCleanedStaleAdmins = true
        val selfID = selfUserID
        val stale = adminUserIDs.filter { it != selfID }
        if (stale.isEmpty()) return
        logger.info("clean stale admins on start: $stale")
        stale.forEach { audienceStore.revokeAdministrator(it, null) }
    }

    private fun refresh(force: Boolean = false) {
        val base = VoiceLoungeSeatTemplate.seats(layout, settings.hostName, settings.hostAvatarURL)
        val next = overlaySeats(base, seatStore?.liveSeatState?.seatList?.value.orEmpty()).toMutableList()
        if (role == VoiceLoungeRole.HOST) {
            val index = next.indexOfFirst { it.role == VoiceLoungeSeat.Role.HOST }
            if (index >= 0) next[index] = next[index].copy(isMuted = isHostMicOff)
        }
        val accent = skin.mid
        for (i in next.indices) next[i] = next[i].copy(accentColor = accent)
        if (!force && next == seats) return
        seats = next
        changes.send()
    }

    private fun overlaySeats(base: List<VoiceLoungeSeat>, seatList: List<SeatInfo>): List<VoiceLoungeSeat> =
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
                        isAdmin = isAdministrator(info),
                    )
                } else if (sdk.isLocked) {
                    result = result.copy(state = VoiceLoungeSeat.State.LOCKED)
                }
            }
            if (result.role == VoiceLoungeSeat.Role.HOST && result.userID.isEmpty()) {
                result = result.copy(userID = settings.hostUserID)
            }
            result.copy(isSpeaking = result.state == VoiceLoungeSeat.State.OCCUPIED && isSpeaking(result.userID))
        }

    private fun isAdministrator(info: SeatUserInfo): Boolean = info.userID in adminUserIDs || info.role == Role.ADMIN

    private fun isSpeaking(userID: String): Boolean {
        if (userID.isEmpty()) return false
        if (userID == selfUserID) return localMicVolume > SPEAKING_VOLUME_THRESHOLD
        return (speakingUsers[userID] ?: 0) > SPEAKING_VOLUME_THRESHOLD
    }

    companion object {
        private const val SPEAKING_VOLUME_THRESHOLD = 5
    }
}

internal data class VoiceLoungeSeat(
    val index: Int,
    val role: Role = Role.GUEST,
    val state: State = State.EMPTY,
    val name: String = "",
    val avatarURL: String = "",
    val userID: String = "",
    val isSpeaking: Boolean = false,
    val isMuted: Boolean = false,
    val isAdmin: Boolean = false,
    @ColorInt val accentColor: Int? = null,
) {
    enum class Role {
        HOST, FEATURED_HOST, GUEST,
    }

    enum class State {
        EMPTY, OCCUPIED, LOCKED,
    }
}

internal object VoiceLoungeSeatTemplate {
    fun seats(layout: VoiceLoungeSeatLayout, hostName: String, hostAvatarURL: String): List<VoiceLoungeSeat> {
        val hostState = if (hostName.isEmpty()) VoiceLoungeSeat.State.EMPTY else VoiceLoungeSeat.State.OCCUPIED
        val host = VoiceLoungeSeat(0, VoiceLoungeSeat.Role.HOST, hostState, hostName, hostAvatarURL)
        return when (layout) {
            VoiceLoungeSeatLayout.ONE_V8, VoiceLoungeSeatLayout.ONE_V8X -> listOf(host) + (1..8).map {
                VoiceLoungeSeat(
                    it
                )
            }

            VoiceLoungeSeatLayout.TWO_V8 -> listOf(
                host, VoiceLoungeSeat(1, VoiceLoungeSeat.Role.FEATURED_HOST)
            ) + (2..9).map { VoiceLoungeSeat(it) }

            VoiceLoungeSeatLayout.DUO -> listOf(host, VoiceLoungeSeat(1))
        }
    }

    fun oneV8(hostName: String, hostAvatarURL: String): List<VoiceLoungeSeat> =
        seats(VoiceLoungeSeatLayout.ONE_V8, hostName, hostAvatarURL)
}

internal val SeatUserInfo.isMicOff: Boolean
    get() = microphoneStatus != DeviceStatus.ON || !allowOpenMicrophone
