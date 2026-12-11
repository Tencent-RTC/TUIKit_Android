package com.trtc.uikit.livekit.voicelounge.living.coguest

import androidx.annotation.StringRes
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.log.LiveKitLog
import com.trtc.uikit.livekit.common.theme.LiveDevicePermission
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeEvents
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeMain
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeSignal
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeRole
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
import io.trtc.tuikit.atomicxcore.api.live.SeatUserInfo
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONObject

internal class VoiceLoungeCoGuestStore {
    enum class GuestStatus {
        IDLE, APPLYING, ON_SEAT,
    }

    sealed class InvitationEvent {
        data class Received(val user: LiveUserInfo) : InvitationEvent()
        object Cancelled : InvitationEvent()
    }

    var onToast: ((String) -> Unit)? = null
    var onMicOpenRequested: (() -> Unit)? = null

    val invitationEvents = VoiceLoungeEvents<InvitationEvent>()
    val changes = VoiceLoungeSignal()

    var guestStatus = GuestStatus.IDLE
        private set(value) {
            if (field == value) return
            field = value
            changes.send()
        }
    var pendingUserIDs: Set<String> = emptySet()
        private set

    private val invitedSeats = mutableMapOf<String, Int>()
    private val attemptedAutoCancellations = mutableSetOf<String>()
    private val cancelledInviteesAwaitingState = mutableSetOf<String>()

    private var store: CoGuestStore? = null
    private var seatStore: LiveSeatStore? = null
    private var barrageStore: BarrageStore? = null
    private var scope: CoroutineScope? = null
    private var liveID = ""
    private var role = VoiceLoungeRole.AUDIENCE
    private var pendingInviter: LiveUserInfo? = null
    var appliedSeatIndex = AUTO_SEAT_INDEX
        private set
    private val logger = LiveKitLog.getVoiceRoomLogger("VoiceLoungeCoGuestStore")

    private val selfUserID: String get() = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()

    val hasPendingInvitation: Boolean
        get() = role == VoiceLoungeRole.AUDIENCE && guestStatus != GuestStatus.ON_SEAT && pendingInviter != null

    fun promptPendingInvitation(): Boolean {
        if (!hasPendingInvitation) return false
        val inviter = pendingInviter ?: return false
        invitationEvents.send(InvitationEvent.Received(inviter))
        return true
    }

    fun isSeatInviting(seatIndex: Int): Boolean =
        store?.coGuestState?.invitees?.value.orEmpty().any { invitedSeats[it.userID] == seatIndex }

    private val guestListener = object : GuestListener() {
        override fun onGuestApplicationResponded(isAccept: Boolean, hostUser: LiveUserInfo) {
            VoiceLoungeMain.post {
                if (isAccept) {
                    openMicrophone()
                } else {
                    guestStatus = GuestStatus.IDLE
                    val seatIndex = appliedSeatIndex
                    val isSeatTaken = seatIndex >= 0 && LiveSeatStore.create(liveID).liveSeatState.seatList.value.any {
                        it.index == seatIndex && it.userInfo.userID.isNotEmpty() && it.userInfo.userID != selfUserID
                    }
                    toast(
                        if (isSeatTaken) {
                            R.string.livekit_voicelounge_comic_seat_taken_reapply
                        } else {
                            R.string.livekit_player_coguest_error_rejected
                        },
                    )
                }
            }
        }

        override fun onGuestApplicationNoResponse(reason: NoResponseReason) {
            VoiceLoungeMain.post {
                toast(
                    if (reason == NoResponseReason.ALREADY_SEATED) {
                        R.string.livekit_player_coguest_error_already_seated
                    } else {
                        R.string.livekit_player_coguest_error_timeout
                    },
                )
                if (guestStatus == GuestStatus.APPLYING) guestStatus = GuestStatus.IDLE
            }
        }

        override fun onKickedOffSeat(seatIndex: Int, hostUser: LiveUserInfo) {
            VoiceLoungeMain.post {
                DeviceStore.shared().closeLocalMicrophone()
                guestStatus = GuestStatus.IDLE
                toast(R.string.livekit_voicelounge_comic_kicked_off)
            }
        }

        override fun onHostInvitationReceived(hostUser: LiveUserInfo) {
            VoiceLoungeMain.post {
                if (guestStatus == GuestStatus.ON_SEAT) return@post
                pendingInviter = hostUser
                invitationEvents.send(InvitationEvent.Received(hostUser))
            }
        }

        override fun onHostInvitationCancelled(hostUser: LiveUserInfo) {
            VoiceLoungeMain.post {
                clearPendingInvitation()
                invitationEvents.send(InvitationEvent.Cancelled)
            }
        }
    }

    private val hostListener = object : HostListener() {
        override fun onHostInvitationResponded(isAccept: Boolean, guestUser: LiveUserInfo) {
            VoiceLoungeMain.post {
                if (!isAccept) {
                    onToast?.invoke(
                        vlString(R.string.livekit_voicelounge_comic_invite_rejected, displayName(guestUser))
                    )
                }
            }
        }

        override fun onHostInvitationNoResponse(guestUser: LiveUserInfo, reason: NoResponseReason) {
            VoiceLoungeMain.post {
                onToast?.invoke(vlString(R.string.livekit_voicelounge_comic_invite_timeout, displayName(guestUser)))
            }
        }
    }

    fun activate(liveID: String, role: VoiceLoungeRole) {
        if (liveID.isEmpty()) return
        if (this.liveID == liveID && store != null) return
        deactivate()
        this.liveID = liveID
        this.role = role
        val store = CoGuestStore.create(liveID)
        this.store = store
        val barrageStore = BarrageStore.create(liveID)
        this.barrageStore = barrageStore
        val activeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = activeScope
        val state = store.coGuestState
        when (role) {
            VoiceLoungeRole.AUDIENCE -> {
                store.addGuestListener(guestListener)
                activeScope.launch { state.connected.collect(::applyConnected) }
            }

            VoiceLoungeRole.HOST -> {
                store.addHostListener(hostListener)
                val seatStore = LiveSeatStore.create(liveID)
                this.seatStore = seatStore
                val occupiedSeats = seatStore.liveSeatState.seatList.map { seats ->
                    seats.filter { it.userInfo.userID.isNotEmpty() }.associate { it.index to it.userInfo.userID }
                }.distinctUntilChanged()
                activeScope.launch {
                    combine(state.invitees, state.applicants, occupiedSeats) { _, _, _ -> Unit }.collect {
                        if (cancelledInviteesAwaitingState.isNotEmpty()) {
                            cancelledInviteesAwaitingState.retainAll(state.invitees.value.map { it.userID }.toSet())
                        }
                        cancelInvitationsForOccupiedSeats()
                        notifyApplicants()
                    }
                }
            }
        }
        activeScope.launch {
            barrageStore.customMessageEvent.collect { event ->
                if (event is CustomMessageEvent.CustomMessageReceived) handleCustomMessage(event.barrage)
            }
        }
    }

    fun deactivate() {
        if (role == VoiceLoungeRole.AUDIENCE) {
            when (guestStatus) {
                GuestStatus.APPLYING -> store?.cancelApplication(null)
                GuestStatus.ON_SEAT -> store?.disconnect(null)
                GuestStatus.IDLE -> Unit
            }
            pendingInviter?.let { store?.rejectInvitation(it.userID, null) }
        }
        if (role == VoiceLoungeRole.AUDIENCE && guestStatus == GuestStatus.ON_SEAT) {
            DeviceStore.shared().closeLocalMicrophone()
        }
        store?.removeGuestListener(guestListener)
        store?.removeHostListener(hostListener)
        scope?.cancel()
        scope = null
        store = null
        seatStore = null
        barrageStore = null
        liveID = ""
        pendingUserIDs = emptySet()
        invitedSeats.clear()
        attemptedAutoCancellations.clear()
        cancelledInviteesAwaitingState.clear()
        appliedSeatIndex = AUTO_SEAT_INDEX
        clearPendingInvitation()
        guestStatus = GuestStatus.IDLE
        changes.send()
    }

    fun apply(seatIndex: Int) {
        if (store == null || role != VoiceLoungeRole.AUDIENCE || guestStatus != GuestStatus.IDLE) return
        if (promptPendingInvitation()) return
        scope?.launch {
            if (LiveDevicePermission.requestMicrophonePermission(voiceLoungeAppContext, showSettingTips = true)) {
                applyForSeat(seatIndex)
            }
        }
    }

    private fun applyForSeat(seatIndex: Int) {
        if (store == null || role != VoiceLoungeRole.AUDIENCE || guestStatus != GuestStatus.IDLE) return
        guestStatus = GuestStatus.APPLYING
        requestSeat(seatIndex)
    }

    private fun requestSeat(seatIndex: Int) {
        val store = store ?: return
        appliedSeatIndex = seatIndex
        store.applyForSeat(seatIndex, APPLY_TIMEOUT_SECONDS, "{\"mediaType\":\"audio\"}", object : CompletionHandler {
            override fun onSuccess() = Unit

            override fun onFailure(code: Int, desc: String) {
                VoiceLoungeMain.post {
                    logger.error("applyForSeat failed: code=$code, message=$desc")
                    if (guestStatus != GuestStatus.APPLYING) return@post
                    if (seatIndex >= 0 && (code == ERROR_SEAT_OCCUPIED || code == ERROR_SEAT_LOCKED)) {
                        requestSeat(AUTO_SEAT_INDEX)
                    } else {
                        guestStatus = GuestStatus.IDLE
                        onToast?.invoke(VoiceLoungeErrorText.coGuestApply(code))
                    }
                }
            }
        })
    }

    fun switchApplication(seatIndex: Int) {
        val store = store ?: return
        if (role != VoiceLoungeRole.AUDIENCE || guestStatus != GuestStatus.APPLYING) return
        store.cancelApplication(object : CompletionHandler {
            override fun onSuccess() {
                VoiceLoungeMain.post {
                    if (guestStatus != GuestStatus.APPLYING) return@post
                    requestSeat(seatIndex)
                }
            }

            override fun onFailure(code: Int, desc: String) {
                VoiceLoungeMain.post {
                    logger.error("switchApplication cancel failed: code=$code, message=$desc")
                    if (guestStatus == GuestStatus.APPLYING) toast(R.string.livekit_voicelounge_comic_switch_failed)
                }
            }
        })
    }

    fun cancelApplication() {
        val store = store ?: return
        if (role != VoiceLoungeRole.AUDIENCE || guestStatus != GuestStatus.APPLYING) return
        store.cancelApplication(null)
        guestStatus = GuestStatus.IDLE
    }

    fun leaveSeat() {
        val store = store ?: return
        if (role != VoiceLoungeRole.AUDIENCE || guestStatus != GuestStatus.ON_SEAT) return
        store.disconnect(object : CompletionHandler {
            override fun onSuccess() {
                VoiceLoungeMain.post {
                    guestStatus = GuestStatus.IDLE
                    DeviceStore.shared().closeLocalMicrophone()
                }
            }

            override fun onFailure(code: Int, desc: String) {
                VoiceLoungeMain.post { onToast?.invoke(VoiceLoungeErrorText.coGuest(code)) }
            }
        })
    }

    fun acceptInvitation() {
        val store = store ?: return
        val inviterID = pendingInviter?.userID ?: return
        if (role != VoiceLoungeRole.AUDIENCE) return
        clearPendingInvitation()
        if (guestStatus == GuestStatus.APPLYING) {
            store.cancelApplication(null)
            guestStatus = GuestStatus.IDLE
        }
        store.acceptInvitation(inviterID, object : CompletionHandler {
            override fun onSuccess() {
                VoiceLoungeMain.post { openMicrophone() }
            }

            override fun onFailure(code: Int, desc: String) {
                VoiceLoungeMain.post { onToast?.invoke(VoiceLoungeErrorText.coGuest(code)) }
            }
        })
    }

    fun rejectInvitation() {
        val store = store ?: return
        val inviterID = pendingInviter?.userID ?: return
        if (role != VoiceLoungeRole.AUDIENCE) return
        clearPendingInvitation()
        store.rejectInvitation(inviterID, null)
    }

    private fun clearPendingInvitation() {
        pendingInviter = null
    }

    fun invite(userID: String, seatIndex: Int) {
        if (store?.coGuestState?.invitees?.value.orEmpty().any { it.userID == userID }) return
        perform(userID, didFinish = { code, _ ->
            if (code != null) removeInvitationTracking(userID)
        }) { store, completion ->
            attemptedAutoCancellations.remove(userID)
            invitedSeats[userID] = seatIndex
            store.inviteToSeat(userID, seatIndex, INVITE_TIMEOUT_SECONDS, "", completion)
        }
    }

    fun cancelInvitation(userID: String) = cancelInvitation(userID, automatic = false)

    private fun cancelInvitation(userID: String, automatic: Boolean) {
        if (userID in cancelledInviteesAwaitingState) return
        perform(userID, showError = !automatic, didFinish = { code, desc ->
            if (code == null) {
                removeInvitationTracking(userID)
                if (store?.coGuestState?.invitees?.value.orEmpty().any { it.userID == userID }) {
                    cancelledInviteesAwaitingState.add(userID)
                }
            } else if (automatic) {
                logger.warn("auto cancel invitation failed: code=$code, message=$desc")
            }
        }) { store, completion ->
            if (automatic) attemptedAutoCancellations.add(userID)
            store.cancelInvitation(userID, completion)
        }
    }

    private fun cancelInvitationsForOccupiedSeats() {
        val store = store ?: return
        val seatStore = seatStore ?: return
        if (invitedSeats.isEmpty()) return
        val occupied = seatStore.liveSeatState.seatList.value.filter { it.userInfo.userID.isNotEmpty() }
            .associate { it.index to it.userInfo.userID }
        for (invitee in store.coGuestState.invitees.value) {
            val userID = invitee.userID
            if (userID in pendingUserIDs || userID in attemptedAutoCancellations) continue
            val index = invitedSeats[userID] ?: continue
            if (index < 0) continue
            val occupant = occupied[index] ?: continue
            if (occupant != userID) cancelInvitation(userID, automatic = true)
        }
    }

    private fun removeInvitationTracking(userID: String) {
        invitedSeats.remove(userID)
        attemptedAutoCancellations.remove(userID)
    }

    fun accept(userID: String) {
        perform(userID) { store, completion ->
            store.acceptApplication(userID, object : CompletionHandler {
                override fun onSuccess() = completion.onSuccess()

                override fun onFailure(code: Int, desc: String) {
                    if (code == ERROR_SEAT_OCCUPIED) store.rejectApplication(userID, null)
                    completion.onFailure(code, desc)
                }
            })
        }
    }

    fun reject(userID: String) {
        perform(userID) { store, completion -> store.rejectApplication(userID, completion) }
    }

    private fun perform(
        userID: String,
        showError: Boolean = true,
        didFinish: ((Int?, String) -> Unit)? = null,
        action: (CoGuestStore, CompletionHandler) -> Unit,
    ) {
        val store = store ?: return
        val activeScope = scope ?: return
        if (role != VoiceLoungeRole.HOST || userID.isEmpty() || userID in pendingUserIDs) return
        pendingUserIDs = pendingUserIDs + userID
        fun finish(code: Int?, desc: String) {
            VoiceLoungeMain.post {
                if (scope !== activeScope) return@post
                pendingUserIDs = pendingUserIDs - userID
                didFinish?.invoke(code, desc)
                if (showError && code != null) onToast?.invoke(VoiceLoungeErrorText.coGuest(code))
                cancelInvitationsForOccupiedSeats()
                notifyApplicants()
            }
        }
        action(store, object : CompletionHandler {
            override fun onSuccess() = finish(null, "")
            override fun onFailure(code: Int, desc: String) = finish(code, desc)
        })
        notifyApplicants()
    }

    private fun applyConnected(connected: List<SeatUserInfo>) {
        val selfID = selfUserID
        if (selfID.isEmpty()) return
        if (connected.any { it.userID == selfID }) {
            guestStatus = GuestStatus.ON_SEAT
        } else if (guestStatus == GuestStatus.ON_SEAT) {
            guestStatus = GuestStatus.IDLE
        }
    }

    private fun notifyApplicants() = changes.send()

    fun requestOpenMicrophone(userID: String) {
        if (role != VoiceLoungeRole.HOST || userID.isEmpty()) return
        barrageStore?.sendCustomMessage(MIC_OPEN_BUSINESS_ID, JSONObject().put("user", userID).toString(), null)
    }

    private fun handleCustomMessage(barrage: Barrage) {
        if (role != VoiceLoungeRole.AUDIENCE || barrage.businessID != MIC_OPEN_BUSINESS_ID) return
        if (guestStatus != GuestStatus.ON_SEAT) return
        val json = parse(barrage.data) ?: return
        if (json.optString("user") == selfUserID) onMicOpenRequested?.invoke()
    }

    private fun parse(data: String): JSONObject? = runCatching { JSONObject(data) }.getOrNull()

    private fun toast(@StringRes id: Int) {
        onToast?.invoke(vlString(id))
    }

    fun openMicrophone() {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            if (LiveDevicePermission.requestMicrophonePermission(voiceLoungeAppContext, showSettingTips = true)) {
                DeviceStore.shared().openLocalMicrophone(null)
            }
        }
    }

    companion object {
        private const val MIC_OPEN_BUSINESS_ID = "vl_mic_open"
        private const val APPLY_TIMEOUT_SECONDS = 60
        private const val INVITE_TIMEOUT_SECONDS = 30
        private const val AUTO_SEAT_INDEX = -1
        private const val ERROR_SEAT_OCCUPIED = 100_210
        private const val ERROR_SEAT_LOCKED = 100_200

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
