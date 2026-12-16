package io.trtc.tuikit.chat.uikit.components.room

import android.app.Activity
import android.os.SystemClock
import com.tencent.imsdk.v2.V2TIMManager
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.call.CallParticipantStatus
import io.trtc.tuikit.atomicxcore.api.call.CallStore
import io.trtc.tuikit.atomicxcore.api.login.LoginStatus
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.room.CallRejectionReason
import io.trtc.tuikit.atomicxcore.api.room.RoomCall
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.room.ChatMeetingCoordinator.ChatMeetingLiveInvitation
import io.trtc.tuikit.chat.uikit.components.room.ChatMeetingCoordinator.ChatMeetingOfflineInvitation
import io.trtc.tuikit.chat.uikit.components.room.ChatMeetingCoordinator.ChatMeetingSession
import java.util.UUID
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val INVALID_INVITATION_REQUEST = -2311

internal fun ChatMeetingCoordinator.receiveInvitation(room: RoomInfo, call: RoomCall, payload: String) {
    synchronizeAccount()
    val loginStore = LoginStore.shared
    val appID = loginStore.sdkAppID
    val calleeID = call.callee.userID
    val callerID = call.caller.userID
    if (loginStore.loginState.loginStatus.value != LoginStatus.LOGINED || appID <= 0 || calleeID.isEmpty() ||
        callerID.isEmpty() || callerID == calleeID) return
    val wireMessage = ChatMeetingMessage.decode(payload)?.takeIf {
        it.businessID == ChatMeetingMessage.INVITATION_ID && it.roomID == room.roomID
    }
    val roomOnlyWire = wireMessage == null && ChatMeetingDirectCall.matches(payload, room.roomID)
    if (wireMessage == null && !roomOnlyWire) return
    val message = if (wireMessage?.hasGroupContext == true) wireMessage else {
        val loginUserID = loginStore.loginState.loginUserInfo.value?.userID.orEmpty()
        if (!ChatMeetingDirectCall.isForAccount(callerID, calleeID, loginUserID, V2TIMManager.getInstance().loginUser.orEmpty())) return
        if (wireMessage != null) {
            ChatMeetingDirectCall.quickInvitation(wireMessage, callerID, calleeID, room.roomOwner.userID) ?: return
        } else {
            ChatMeetingDirectCall.localMeeting(room.roomID, room.roomName, room.roomOwner.userName, room.participantCount,
                app.getString(R.string.demo_meeting_meeting))
        }
    }
    val incoming = ChatMeetingLiveInvitation(message, room, call.caller, "$appID:$calleeID",
        SystemClock.elapsedRealtime() + ChatMeetingCoordinator.INVITATION_TIMEOUT_SECONDS * 1000L, roomOnlyWire)
    if (accountKey.isEmpty()) {
        deferredInvitation = incoming
        mainHandler.postDelayed({ if (deferredInvitation === incoming) deferredInvitation = null }, ChatMeetingCoordinator.INVITATION_TIMEOUT_SECONDS * 1000L)
    } else if (incoming.accountKey == accountKey) {
        deferredInvitation = null
        activateIncomingInvitation(incoming)
    }
}

private fun ChatMeetingCoordinator.isAlreadyInRoom(roomID: String): Boolean = alreadyInMeetingRoom(
    roomID, session?.takeIf { it.joined }?.message?.roomID,
    if (accountKey.isNotEmpty()) RoomStore.shared().state.currentRoom.value?.roomID else null,
)

internal fun alreadyInMeetingRoom(roomID: String, joinedSessionRoomID: String?, sdkRoomID: String?): Boolean =
    roomID.isNotEmpty() && (roomID == joinedSessionRoomID || roomID == sdkRoomID)

internal fun ChatMeetingCoordinator.openPushInvitationFromNotification(payload: ChatMeetingPushInvitation, targetUserID: String) = dispatch {
    synchronizeAccount()
    if (isAlreadyInRoom(payload.roomID) || incomingInvitation?.room?.roomID == payload.roomID ||
        pushInvitation?.responding == true) return@dispatch
    if (pushInvitation?.let { it.payload.roomID == payload.roomID && it.targetUserID == targetUserID } == true) return@dispatch
    clearPushInvitation()
    val invitation = ChatMeetingOfflineInvitation(payload, targetUserID, SystemClock.elapsedRealtime() + ChatMeetingCoordinator.INVITATION_TIMEOUT_SECONDS * 1000L)
    pushInvitation = invitation
    mainHandler.postDelayed({
        if (pushInvitation === invitation && !invitation.responding) clearPushInvitation()
    }, ChatMeetingCoordinator.INVITATION_TIMEOUT_SECONDS * 1000L)
    invitationActivity()?.let(::showPushInvitation)
}

internal fun ChatMeetingCoordinator.resumeIncomingInvitation() {
    val incoming = deferredInvitation
    val respondingRoomID = pushInvitation?.takeIf { it.responding }?.payload?.roomID
    if (accountKey.isNotEmpty() && incoming != null && incoming.room.roomID != respondingRoomID) {
        deferredInvitation = null
        activateIncomingInvitation(incoming)
    }
    invitationActivity()?.let { activity ->
        showIncomingInvitation(activity)
        showPushInvitation(activity)
    }
}

private fun ChatMeetingCoordinator.showPushInvitation(activity: Activity) {
    val invitation = pushInvitation ?: return
    val userID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
    if (accountKey.isEmpty() || userID.isEmpty() || activity.isFinishing || activity.isDestroyed ||
        incomingInvitation != null || entryRequestID != null) return
    if (isAlreadyInRoom(invitation.payload.roomID) || (invitation.targetUserID.isNotEmpty() && invitation.targetUserID != userID) ||
        invitation.expiresAt <= SystemClock.elapsedRealtime()) {
        clearPushInvitation()
        return
    }
    if (invitation.dialog?.isShowing == true) return
    val payload = invitation.payload
    val dialog = ChatMeetingIncomingDialog(
        activity, payload.title.ifBlank { activity.getString(R.string.demo_meeting_meeting) },
        onAccept = { respondToPushInvitation(invitation, accept = true) },
        onDecline = { respondToPushInvitation(invitation, accept = false) },
    )
    invitation.dialog = dialog
    dialog.show()
    dialog.setDetails("", payload.ownerName, payload.memberCount)
}

private fun ChatMeetingCoordinator.respondToPushInvitation(invitation: ChatMeetingOfflineInvitation, accept: Boolean) {
    if (pushInvitation !== invitation || entryRequestID != null) return
    if (isAlreadyInRoom(invitation.payload.roomID)) {
        clearPushInvitation()
        return
    }
    if (invitation.expiresAt <= SystemClock.elapsedRealtime()) {
        clearPushInvitation()
        toast(R.string.demo_meeting_invalid)
        return
    }
    if (accept && !canEnter()) return
    synchronizeAccount()
    val userID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
    if (pushInvitation !== invitation || accountKey.isEmpty() || userID.isEmpty() ||
        (invitation.targetUserID.isNotEmpty() && invitation.targetUserID != userID)) return
    val payload = invitation.payload
    val request = UUID.randomUUID().toString()
    val generation = accountGeneration
    val responseTimeout = ChatMeetingCoordinator.ROOM_QUERY_TIMEOUT_MS * 2
    val responseDeadline = SystemClock.elapsedRealtime() + responseTimeout
    entryRequestID = request
    invitation.responding = true
    invitation.dialog?.setResponding(true)
    val timeout = coordinatorScope.launch {
        delay(responseTimeout)
        if (accountGeneration != generation || entryRequestID != request) return@launch
        entryRequestID = null
        if (pushInvitation === invitation) {
            clearPushInvitation()
            toast(R.string.demo_meeting_query_failed)
            resumeIncomingInvitation()
        }
    }
    val roomStore = RoomStore.shared()
    val completion = object : CompletionHandler {
        public override fun onSuccess() = dispatch {
            timeout.cancel()
            completePushResponse(invitation, accept, request, generation)
        }

        public override fun onFailure(code: Int, desc: String) = dispatch {
            timeout.cancel()
            if (accept && code == INVALID_INVITATION_REQUEST) {
                recoverOfflineAcceptance(invitation, userID, request, generation, responseDeadline)
            } else {
                handlePushResponseFailure(invitation, accept, request, generation, code)
            }
        }
    }
    if (accept) {
        roomStore.acceptCall(payload.roomID, completion)
    } else {
        roomStore.rejectCall(payload.roomID, CallRejectionReason.REJECTED, completion)
    }
}

private fun ChatMeetingCoordinator.recoverOfflineAcceptance(
    invitation: ChatMeetingOfflineInvitation, userID: String, request: String, generation: Long, deadline: Long,
) {
    if (!isCurrentPushResponse(invitation, userID, request, generation)) return
    val now = SystemClock.elapsedRealtime()
    if (now >= invitation.expiresAt) {
        finishPushRecovery(R.string.demo_meeting_invalid)
        return
    }
    if (now >= deadline) {
        finishPushRecovery(R.string.demo_meeting_query_failed)
        return
    }
    if (retryLiveAcceptance(invitation)) return
    val roomID = invitation.payload.roomID
    val lookupDeadline = minOf(deadline, invitation.expiresAt)
    coordinatorScope.launch {
        val result = withTimeoutOrNull(lookupDeadline - SystemClock.elapsedRealtime()) {
            findPendingMeetingInvitation(userID, canContinue = {
                isCurrentPushResponse(invitation, userID, request, generation)
            }) { cursor -> RoomStore.shared().fetchPendingMeetingCalls(roomID, cursor) }
        }
        if (!isCurrentPushResponse(invitation, userID, request, generation)) return@launch
        val completedAt = SystemClock.elapsedRealtime()
        when {
            completedAt >= invitation.expiresAt -> finishPushRecovery(R.string.demo_meeting_invalid)
            completedAt >= deadline -> finishPushRecovery(R.string.demo_meeting_query_failed)
            retryLiveAcceptance(invitation) -> Unit
            result == PendingMeetingInvitationResult.VALID -> openVerifiedPushMeeting(invitation)
            result == PendingMeetingInvitationResult.NOT_FOUND -> finishPushRecovery(R.string.demo_meeting_invalid)
            else -> finishPushRecovery(R.string.demo_meeting_query_failed)
        }
    }
}

private fun ChatMeetingCoordinator.isCurrentPushResponse(
    invitation: ChatMeetingOfflineInvitation, userID: String, request: String, generation: Long,
): Boolean {
    synchronizeAccount()
    if (accountGeneration != generation || entryRequestID != request) return false
    if (pushInvitation !== invitation) {
        entryRequestID = null
        resumeIncomingInvitation()
        return false
    }
    val login = LoginStore.shared
    return login.loginState.loginStatus.value == LoginStatus.LOGINED &&
        login.loginState.loginUserInfo.value?.userID == userID && accountKey == "${login.sdkAppID}:$userID" &&
        (invitation.targetUserID.isEmpty() || invitation.targetUserID == userID)
}

private fun ChatMeetingCoordinator.retryLiveAcceptance(invitation: ChatMeetingOfflineInvitation): Boolean {
    val live = deferredInvitation?.takeIf {
        it.room.roomID == invitation.payload.roomID && it.accountKey == accountKey &&
            it.expiresAt > SystemClock.elapsedRealtime() && it.message.meetingID !in ended
    } ?: return false
    entryRequestID = null
    clearPushInvitation()
    resumeIncomingInvitation()
    if (incomingInvitation === live) acceptInvitation(live)
    return true
}

private fun ChatMeetingCoordinator.openVerifiedPushMeeting(invitation: ChatMeetingOfflineInvitation) {
    val roomID = invitation.payload.roomID
    val message = knownMeetings.values.firstOrNull { it.roomID == roomID && it.conversationID.isNotEmpty() }
        ?: invitation.payload.localMeeting(app.getString(R.string.demo_meeting_meeting))
    if (message.meetingID in ended) {
        finishPushRecovery(R.string.demo_meeting_ended)
        return
    }
    entryRequestID = null
    if (!canEnter()) {
        invitation.responding = false
        invitation.dialog?.setResponding(false)
        return
    }
    if (pushInvitation !== invitation) return
    val host = foregroundActivity?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
    if (host == null || !ChatRoomEventPublisher.hasSubscriber()) {
        finishPushRecovery(R.string.demo_meeting_query_failed)
        return
    }
    clearPushInvitation()
    openAcceptedMeeting(message, alreadyJoined = false)
}

private fun ChatMeetingCoordinator.finishPushRecovery(messageRes: Int) {
    entryRequestID = null
    clearPushInvitation()
    toast(messageRes)
    resumeIncomingInvitation()
}

private fun ChatMeetingCoordinator.completePushResponse(invitation: ChatMeetingOfflineInvitation, accept: Boolean,
                                                        request: String, generation: Long) {
    val roomStore = RoomStore.shared()
    val roomID = invitation.payload.roomID
    if (accountGeneration != generation) return
    val joinedRoomID = roomStore.state.currentRoom.value?.roomID
    val alreadyJoined = joinedRoomID == roomID
    if (entryRequestID != request) {
        if (accept && alreadyJoined && entryRequestID == null && session == null) roomStore.leaveRoom(null)
        return
    }
    entryRequestID = null
    val stillPending = pushInvitation === invitation
    if (stillPending) clearPushInvitation()
    val liveInvitation = takeDeferredPushCall(roomID)
    if (!accept) return
    if (!stillPending) {
        if (alreadyJoined) roomStore.leaveRoom(null)
        return
    }
    if (joinedRoomID != null && !alreadyJoined) {
        toast(R.string.demo_meeting_busy)
        return
    }
    val message = liveInvitation?.takeIf {
        it.accountKey == accountKey && it.expiresAt > SystemClock.elapsedRealtime() && !hasMeetingContextConflict(it.message)
    }?.let(::resolveAcceptedInvitation) ?: knownMeetings.values.firstOrNull { it.roomID == roomID && it.conversationID.isNotEmpty() }
        ?: invitation.payload.localMeeting(app.getString(R.string.demo_meeting_meeting))
    if (message.meetingID in ended) {
        if (alreadyJoined) roomStore.leaveRoom(null)
        return
    }
    openAcceptedMeeting(message, alreadyJoined)
}

private fun ChatMeetingCoordinator.handlePushResponseFailure(invitation: ChatMeetingOfflineInvitation, accept: Boolean,
                                                             request: String, generation: Long, code: Int) {
    if (accountGeneration != generation || entryRequestID != request) return
    entryRequestID = null
    if (pushInvitation !== invitation) return
    clearPushInvitation()
    val liveInvitation = takeDeferredPushCall(invitation.payload.roomID)
    if (liveInvitation != null && accept) {
        activateIncomingInvitation(liveInvitation)
    } else if (accept) {
        toast(R.string.demo_meeting_query_failed)
    } else if (liveInvitation != null) {
        RoomStore.shared().rejectCall(invitation.payload.roomID, CallRejectionReason.REJECTED, null)
    } else if (code != INVALID_INVITATION_REQUEST) {
        toast(R.string.demo_meeting_query_failed)
    }
}

private fun ChatMeetingCoordinator.takeDeferredPushCall(roomID: String): ChatMeetingLiveInvitation? {
    val invitation = deferredInvitation?.takeIf { it.room.roomID == roomID } ?: return null
    deferredInvitation = null
    return invitation
}

private fun ChatMeetingCoordinator.activateIncomingInvitation(invitation: ChatMeetingLiveInvitation) {
    val message = invitation.message
    val roomID = invitation.room.roomID
    if (invitation.accountKey != accountKey || invitation.expiresAt <= SystemClock.elapsedRealtime() ||
        message.meetingID in ended || hasMeetingContextConflict(message)) return
    if (!invitation.roomOnlyWire && message.directPeerID != null && message.creatorID == invitation.caller.userID) {
        recordAttendance(message, listOf(message.creatorID))
    }
    if (isAlreadyInRoom(roomID)) {
        if (entryRequestID == null) dismissIncomingRoom(roomID)
        if (!invitation.roomOnlyWire && session?.message?.let { it.roomID == roomID && it.conversationID.isEmpty() } == true) {
            knownMeetings[message.meetingID] = message
        }
        return
    }
    pushInvitation?.let { push ->
        if (push.payload.roomID == roomID && push.responding) {
            deferredInvitation = invitation
            if (!invitation.roomOnlyWire) knownMeetings[message.meetingID] = message
            return
        }
    }
    incomingInvitation?.takeIf { it.room.roomID == roomID }?.let {
        if (it.caller.userID == invitation.caller.userID || entryRequestID != null) return
        clearIncomingInvitation()
    }
    if (incomingInvitation != null || session != null || entryRequestID != null ||
        RoomStore.shared().state.currentRoom.value != null ||
        CallStore.shared.observerState.selfInfo.value.status != CallParticipantStatus.None) {
        RoomStore.shared().rejectCall(roomID, CallRejectionReason.IN_OTHER_ROOM, null)
        return
    }
    if (pushInvitation?.payload?.roomID == roomID) {
        clearPushInvitation()
    } else {
        pushInvitation?.let { push ->
            push.dialog?.dismiss()
            push.dialog = null
        }
    }
    incomingInvitation = invitation
    if (!invitation.roomOnlyWire) {
        knownMeetings[message.meetingID] = message
        refreshGroupState(message, accountGeneration)
    }
    invitationActivity()?.let(::showIncomingInvitation)
}

private fun ChatMeetingCoordinator.showIncomingInvitation(activity: Activity) {
    val incoming = incomingInvitation ?: return
    if (activity.isFinishing || activity.isDestroyed || entryRequestID != null) return
    if (isAlreadyInRoom(incoming.room.roomID) || incoming.expiresAt <= SystemClock.elapsedRealtime()) {
        clearIncomingInvitation()
        return
    }
    if (incoming.dialog?.isShowing == true) return
    val dialog = ChatMeetingIncomingDialog(activity, incoming.room.roomName.ifBlank { incoming.message.title },
        onAccept = { acceptInvitation(incoming) }, onDecline = {
            if (incomingInvitation === incoming && entryRequestID == null) {
                clearIncomingInvitation()
                if (!isAlreadyInRoom(incoming.room.roomID)) {
                    RoomStore.shared().rejectCall(incoming.room.roomID, CallRejectionReason.REJECTED, null)
                }
            }
        })
    incoming.dialog = dialog
    dialog.show()
    updateIncomingDetails()
}

internal fun ChatMeetingCoordinator.updateIncomingDetails() {
    val incoming = incomingInvitation ?: return
    val dialog = incoming.dialog ?: return
    val message = incoming.message
    val owner = incoming.room.roomOwner
    val ownerID = owner.userID.ifBlank { message.creatorID }
    val caller = incoming.caller
    val people = displayPeople(listOf(
        ChatMeetingPerson(caller.userID, caller.userName),
        ChatMeetingPerson(ownerID, owner.userName.ifBlank { if (ownerID == message.creatorID) message.creatorName else "" }),
    ))
    val count = incoming.room.participantCount.takeIf { it > 0 } ?: recentGroupParticipantCount(message) ?: 0
    dialog.setDetails(people[0].displayName(), people[1].displayName(), count)
}

private fun ChatMeetingCoordinator.acceptInvitation(incoming: ChatMeetingLiveInvitation) {
    if (incomingInvitation !== incoming || entryRequestID != null) return
    if (isAlreadyInRoom(incoming.room.roomID)) {
        clearIncomingInvitation()
        return
    }
    if (resolveAcceptedInvitation(incoming).meetingID in ended || !canEnter(accepting = incoming)) {
        if (incomingInvitation === incoming) {
            clearIncomingInvitation()
            RoomStore.shared().rejectCall(incoming.room.roomID, CallRejectionReason.IN_OTHER_ROOM, null)
        }
        return
    }
    val request = UUID.randomUUID().toString()
    val generation = accountGeneration
    entryRequestID = request
    incoming.dialog?.setResponding(true)
    val roomID = incoming.room.roomID
    val timeout = coordinatorScope.launch {
        delay(ChatMeetingCoordinator.ROOM_QUERY_TIMEOUT_MS * 2)
        if (accountGeneration != generation || entryRequestID != request) return@launch
        entryRequestID = null
        if (incomingInvitation === incoming) {
            clearIncomingInvitation()
            toast(R.string.demo_meeting_query_failed)
        }
    }
    RoomStore.shared().acceptCall(roomID, object : CompletionHandler {
        public override fun onSuccess() = dispatch {
            timeout.cancel()
            completeLiveAcceptance(incoming, request, generation)
        }

        public override fun onFailure(code: Int, desc: String) = dispatch {
            timeout.cancel()
            if (accountGeneration != generation || entryRequestID != request) return@dispatch
            entryRequestID = null
            if (incomingInvitation === incoming) {
                clearIncomingInvitation()
                toast(R.string.demo_meeting_query_failed)
            }
        }
    })
}

private fun ChatMeetingCoordinator.completeLiveAcceptance(incoming: ChatMeetingLiveInvitation, request: String, generation: Long) {
    val roomID = incoming.room.roomID
    if (accountGeneration != generation) return
    if (entryRequestID != request) {
        if (entryRequestID == null && session == null && RoomStore.shared().state.currentRoom.value?.roomID == roomID) {
            RoomStore.shared().leaveRoom(null)
        }
        return
    }
    entryRequestID = null
    val stillPending = incomingInvitation === incoming
    if (stillPending) clearIncomingInvitation()
    val joinedRoomID = RoomStore.shared().state.currentRoom.value?.roomID
    val alreadyJoined = joinedRoomID == roomID
    val message = resolveAcceptedInvitation(incoming)
    if (!stillPending || message.meetingID in ended) {
        if (alreadyJoined) RoomStore.shared().leaveRoom(null)
        return
    }
    if (joinedRoomID != null && !alreadyJoined) {
        toast(R.string.demo_meeting_busy)
        return
    }
    openAcceptedMeeting(message, alreadyJoined)
}

private fun ChatMeetingCoordinator.resolveAcceptedInvitation(incoming: ChatMeetingLiveInvitation): ChatMeetingMessage {
    if (!incoming.roomOnlyWire) return incoming.message
    val known = knownMeetings.values.firstOrNull { it.roomID == incoming.room.roomID && it.directPeerID != null }
    return ChatMeetingDirectCall.resolveLocalMeeting(incoming.message, known)
}

private fun ChatMeetingCoordinator.openAcceptedMeeting(message: ChatMeetingMessage, alreadyJoined: Boolean) {
    val current = ChatMeetingSession(message, createsRoom = false, attachesToJoinedRoom = alreadyJoined)
    session = current
    snapshots[message.meetingID] = snapshot(message).copy(status = ChatMeetingStatus.RUNNING, busy = true)
    notifyMeetingChanged()
    if (foregroundActivity?.get() != null) launchHost(current)
}

internal fun ChatMeetingCoordinator.dismissIncomingRoom(roomID: String, callerID: String? = null) {
    if (callerID == null && pushInvitation?.payload?.roomID == roomID) clearPushInvitation()
    if (deferredInvitation?.let { it.room.roomID == roomID && (callerID == null || it.caller.userID == callerID) } == true) {
        deferredInvitation = null
    }
    val incoming = incomingInvitation ?: return
    if (incoming.room.roomID == roomID && (callerID == null || incoming.caller.userID == callerID)) clearIncomingInvitation()
}

internal fun ChatMeetingCoordinator.clearIncomingInvitation() {
    val incoming = incomingInvitation ?: return
    incomingInvitation = null
    incoming.dialog?.dismiss()
    incoming.dialog = null
}

internal fun ChatMeetingCoordinator.clearPushInvitation() {
    val invitation = pushInvitation ?: return
    pushInvitation = null
    invitation.dialog?.dismiss()
    invitation.dialog = null
}

internal fun ChatMeetingCoordinator.canEnter(accepting: ChatMeetingLiveInvitation? = null): Boolean {
    synchronizeAccount()
    when {
        LoginStore.shared.loginState.loginStatus.value != LoginStatus.LOGINED -> toast(R.string.demo_meeting_login_required)
        accountKey.isEmpty() -> toast(R.string.demo_meeting_login_info_loading)
        session != null || incomingInvitation !== accepting || entryRequestID != null ||
            RoomStore.shared().state.currentRoom.value != null ||
            CallStore.shared.observerState.selfInfo.value.status != CallParticipantStatus.None -> toast(R.string.demo_meeting_busy)
        else -> return true
    }
    return false
}
