package io.trtc.tuikit.chat.uikit.components.room

import android.app.Activity
import android.os.SystemClock
import com.google.gson.JsonParser
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.login.LoginStatus
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.room.GetRoomInfoCompletionHandler
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantListener
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantStatus
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantStore
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import io.trtc.tuikit.atomicxcore.api.room.RoomUser
import io.trtc.tuikit.atomicxcore.impl.common.DataReport
import io.trtc.tuikit.atomicxcore.impl.common.InteractionMetrics
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.ConversationIDUtil
import io.trtc.tuikit.chat.uikit.components.room.ChatMeetingCoordinator.ChatMeetingSession
import io.trtc.tuikit.chat.uikit.components.widgets.ChatAlertDialog
import io.trtc.tuikit.chat.uikit.components.widgets.cancelButton
import io.trtc.tuikit.chat.uikit.components.widgets.confirmButton
import java.lang.ref.WeakReference
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal fun ChatMeetingCoordinator.startFromChat(conversationID: String, activity: Activity) {
    val groupID = ConversationIDUtil.groupIdOrNull(conversationID)
    val user = LoginStore.shared.loginState.loginUserInfo.value
    if (groupID == null && quickMeetingDirectPeerID(conversationID, user?.userID.orEmpty()) == null) return
    if (!canEnter() || user == null || activity.isFinishing || activity.isDestroyed) return
    val creatorName = user.nickname?.takeIf { it.isNotBlank() } ?: user.userID
    if (groupID == null) {
        beginMeeting(conversationID, user.userID, creatorName, activity)
        return
    }
    val request = UUID.randomUUID().toString()
    entryRequestID = request
    val generation = accountGeneration
    readAttributes(groupID, listOf("inner_attr_kit_info")) { attributes ->
        if (accountGeneration != generation || entryRequestID != request) return@readAttributes
        entryRequestID = null
        if (attributes == null) { toast(R.string.demo_meeting_query_failed); return@readAttributes }
        val busy = runCatching {
            val json = JsonParser.parseString(attributes["inner_attr_kit_info"].orEmpty()).asJsonObject
            json["business_type"]?.asString == "callkit" && !json["call_id"]?.asString.isNullOrEmpty()
        }.getOrDefault(false)
        if (busy) { toast(R.string.demo_meeting_busy); return@readAttributes }
        if (activity.isFinishing || activity.isDestroyed || !canEnter()) return@readAttributes
        beginMeeting(conversationID, user.userID, creatorName, activity)
    }
}

private fun ChatMeetingCoordinator.beginMeeting(conversationID: String, creatorID: String, creatorName: String, activity: Activity) {
    val message = ChatMeetingMessage.create(conversationID, creatorID, creatorName, activity)
    val current = ChatMeetingSession(message, true).also { it.source = WeakReference(activity) }
    session = current
    knownMeetings[message.meetingID] = message
    snapshots[message.meetingID] = ChatMeetingSnapshot(status = ChatMeetingStatus.STARTING, busy = true)
    notifyMeetingChanged()
    DataReport.reportInteractionMetrics(InteractionMetrics.CHAT_INVOKE_ROOM)
    publishMeetingInvitation(current)
}

internal fun ChatMeetingCoordinator.publishMeetingInvitation(current: ChatMeetingSession) {
    if (session !== current || current.sending || current.announced) return
    if (current.announcementAttempted) current.message = current.message.refreshedInvitation()
    current.announcementAttempted = true
    current.sending = true
    current.invitationFailure = null
    announcementFailureDialog?.dismiss()
    announcementFailureDialog = null
    knownMeetings[current.message.meetingID] = current.message
    snapshots[current.message.meetingID] = snapshot(current.message).copy(status = ChatMeetingStatus.STARTING, busy = true)
    notifyMeetingChanged()
    val generation = accountGeneration
    sendMeetingMessage(current.message, current.message.conversationID) { failure ->
        if (!isCurrentSession(current, generation)) return@sendMeetingMessage
        current.sending = false
        current.invitationFailure = failure
        if (failure == null) {
            current.announced = true
            launchHost(current)
        } else {
            snapshots[current.message.meetingID] = snapshot(current.message).copy(status = ChatMeetingStatus.UNAVAILABLE, busy = false)
            notifyMeetingChanged()
            showAnnouncementFailure()
        }
    }
}

internal fun ChatMeetingCoordinator.launchHost(current: ChatMeetingSession) {
    if (session !== current || current.launching || current.host?.get() != null) return
    val activity = foregroundActivity?.get() ?: current.source?.get()
    if (activity == null || activity.isFinishing || activity.isDestroyed) {
        snapshots[current.message.meetingID] = snapshot(current.message).copy(status = ChatMeetingStatus.UNAVAILABLE, busy = false)
        notifyMeetingChanged()
        return
    }
    current.launching = true
    ChatMeetingActivity.start(activity, current.message, current.createsRoom)
}

internal fun ChatMeetingCoordinator.showAnnouncementFailure() {
    val current = session ?: return
    val failure = current.invitationFailure ?: return
    val activity = foregroundActivity?.get() ?: return
    if (current.sending || current.announced || announcementFailureDialog?.isShowing() == true || activity.isFinishing || activity.isDestroyed) return
    val description = activity.getString(R.string.demo_meeting_invitation_failed) + " (${failure.code})" +
        failure.description.takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()
    announcementFailureDialog = ChatAlertDialog(activity).apply {
        init {
            content = description
            confirmButton(activity.getString(R.string.demo_meeting_retry)) { _ ->
                if (session === current) publishMeetingInvitation(current)
            }
            cancelButton(activity.getString(R.string.demo_meeting_cancel)) { _ ->
                if (session === current && current.host?.get() == null) { markEnded(current.message); closeSessionUI(current); session = null; notifyMeetingChanged() }
            }
        }
        show()
    }
}

internal fun ChatMeetingCoordinator.attachHost(host: ChatMeetingActivity, message: ChatMeetingMessage) {
    val current = session?.takeIf { it.message.meetingID == message.meetingID } ?: return
    current.host = WeakReference(host)
    current.launching = false
    if (current.subscriptions != null) return
    val subscriptions = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    current.subscriptions = subscriptions
    val participantStore = RoomParticipantStore.create(message.roomID)
    observeParticipantEvents(current, participantStore)
    observeRoomMembership(current, participantStore, subscriptions)
    observePendingParticipants(current, participantStore, subscriptions)
    if (message.hasGroupContext) scheduleGroupHeartbeat(current, participantStore, subscriptions)
    observeMeetingMedia(current, subscriptions)
}

internal fun ChatMeetingCoordinator.hasActiveMembership(message: ChatMeetingMessage): Boolean =
    RoomStore.shared().state.currentRoom.value?.roomID == message.roomID &&
        RoomParticipantStore.create(message.roomID).state.localParticipant.value?.roomStatus == RoomParticipantStatus.IN_ROOM

private fun ChatMeetingCoordinator.observeMeetingMedia(current: ChatMeetingSession, subscriptions: CoroutineScope) {
    val device = DeviceStore.shared().deviceState
    subscriptions.launch {
        combine(device.microphoneStatus, device.cameraStatus) { _, _ -> Unit }.collect {
            if (session === current && current.joined) {
                val visible = current.host?.get()?.isStarted == true || foregroundActivity?.get() != null
                ChatMeetingForegroundService.update(app, current, visible)
            }
        }
    }
}

private fun ChatMeetingCoordinator.observeParticipantEvents(current: ChatMeetingSession, participantStore: RoomParticipantStore) {
    val message = current.message
    current.stopParticipantEvents?.invoke()
    val listener = object : RoomParticipantListener() {
        public override fun onParticipantJoined(participant: RoomUser) = dispatch {
            if (session !== current || !current.joined) return@dispatch
            recordAttendance(message, listOf(participant.userID))
            current.observedInRoomIDs.add(participant.userID)
            current.inactiveParticipants = current.inactiveParticipants.filterNot { it.id == participant.userID }
            current.callingParticipants = current.callingParticipants.filterNot { it.id == participant.userID }
            notifyMeetingChanged()
        }

        public override fun onParticipantLeft(participant: RoomUser) = dispatch {
            if (session !== current || !current.joined || !current.observedInRoomIDs.remove(participant.userID)) return@dispatch
            rememberInactive(listOf(ChatMeetingPerson(participant.userID, participant.userName, participant.avatarURL)), current)
            notifyMeetingChanged()
        }
    }
    participantStore.addRoomParticipantListener(listener)
    current.stopParticipantEvents = { participantStore.removeRoomParticipantListener(listener) }
}

private fun ChatMeetingCoordinator.observeRoomMembership(current: ChatMeetingSession, participantStore: RoomParticipantStore,
                                                    subscriptions: CoroutineScope) {
    val message = current.message
    subscriptions.launch {
        combine(RoomStore.shared().state.currentRoom, participantStore.state.localParticipant,
            participantStore.state.participantList) { room, local, people -> Triple(room, local, people) }
            .collect { (room, local, people) ->
                if (session !== current) return@collect
                if (room?.roomID == message.roomID && local?.roomStatus == RoomParticipantStatus.IN_ROOM) {
                    val firstJoin = !current.joined
                    current.joined = true
                    if (firstJoin) {
                        current.joinedAt = SystemClock.elapsedRealtime()
                        rosterSync.stopTrackingDeparture(message.meetingID)
                    }
                    current.lastOwnerID = room.roomOwner.userID
                    val inRoom = people.filter { it.roomStatus == RoomParticipantStatus.IN_ROOM }
                    current.participantIDs = inRoom.map { it.userID }.toSet() + local.userID
                    current.outgoingInvitations.keys.removeAll(current.participantIDs)
                    current.observedInRoomIDs.addAll(current.participantIDs)
                    recordAttendance(message, listOf(local.userID) + inRoom.map { it.userID })
                    current.inactiveParticipants = current.inactiveParticipants.filterNot { it.id in current.participantIDs }
                    val incoming = inRoom.map { ChatMeetingPerson(it.userID, it.userName, it.avatarURL) }
                    val old = snapshot(message)
                    val ordered = ChatMeetingPerson.ordered(incoming.ifEmpty {
                        listOf(ChatMeetingPerson(local.userID, local.userName, local.avatarURL))
                    }, old.participants)
                    current.lastParticipantCount = maxOf(room.participantCount, current.participantIDs.size, 1)
                    snapshots[message.meetingID] = old.copy(status = ChatMeetingStatus.RUNNING, busy = false,
                        participantCount = current.lastParticipantCount, participants = ordered)
                    notifyMeetingChanged()
                    queueGroupState(message)
                    if (firstJoin) {
                        inviteDirectPeer(current)
                        val host = current.host?.get()
                        if (host != null) {
                            when {
                                current.createsRoom -> minimize(host)
                                host.hasWindowFocus() -> onMeetingHostVisible(host)
                                foregroundActivity?.get() != null -> foregroundActivity?.get()?.let(::onChatActivityResumed)
                                !host.isStarted -> onMeetingHostStopped(host)
                            }
                        }
                    }
                } else if (current.joined && room?.roomID != message.roomID) {
                    finishSession(current, false)
                }
            }
    }
}

private fun ChatMeetingCoordinator.observePendingParticipants(current: ChatMeetingSession, participantStore: RoomParticipantStore,
                                                    subscriptions: CoroutineScope) {
    subscriptions.launch {
        participantStore.state.pendingParticipantList.collect { participants ->
            if (session !== current) return@collect
            val calling = participants.filter { it.roomStatus == RoomParticipantStatus.IN_CALLING }
                .map { ChatMeetingPerson(it.userID, it.userName, it.avatarURL) }
            val ordered = ChatMeetingPerson.ordered(calling, current.callingParticipants)
            val callingIDs = ordered.mapTo(mutableSetOf()) { it.id }
            current.outgoingInvitations.keys.removeAll(callingIDs)
            val previousInactive = current.inactiveParticipants
            current.inactiveParticipants = previousInactive.filterNot { it.id in callingIDs }
            rememberInactive(participants.filter {
                it.roomStatus == RoomParticipantStatus.CALL_REJECTED || it.roomStatus == RoomParticipantStatus.CALL_TIMEOUT
            }.map { ChatMeetingPerson(it.userID, it.userName, it.avatarURL) }, current)
            if (current.callingParticipants != ordered || current.inactiveParticipants != previousInactive) {
                current.callingParticipants = ordered
                notifyMeetingChanged()
            }
        }
    }
}

private fun ChatMeetingCoordinator.scheduleGroupHeartbeat(current: ChatMeetingSession, participantStore: RoomParticipantStore,
                                                    subscriptions: CoroutineScope) {
    val message = current.message
    subscriptions.launch {
        while (true) {
            delay(ChatMeetingCoordinator.GROUP_HEARTBEAT_INTERVAL_MS)
            val room = RoomStore.shared().state.currentRoom.value
            val local = participantStore.state.localParticipant.value
            if (session === current && current.joined && message.meetingID !in ended && room?.roomID == message.roomID &&
                local?.roomStatus == RoomParticipantStatus.IN_ROOM) {
                val userID = LoginStore.shared.loginState.loginUserInfo.value?.userID
                val canPublish = if (room.roomOwner.userID.isEmpty()) current.createsRoom && message.creatorID == userID
                    else room.roomOwner.userID == userID
                if (canPublish) updateSnapshotFromRoom(message, room)
            }
        }
    }
}

internal fun ChatMeetingCoordinator.onHostClose(host: ChatMeetingActivity): Boolean {
    val current = session?.takeIf { it.host?.get() === host } ?: return true
    val room = RoomStore.shared().state.currentRoom.value
    val local = RoomParticipantStore.create(current.message.roomID).state.localParticipant.value
    if (room?.roomID == current.message.roomID && local?.roomStatus == RoomParticipantStatus.IN_ROOM) {
        if (!current.joined) {
            current.joined = true
            current.joinedAt = SystemClock.elapsedRealtime()
        }
        current.lastOwnerID = room.roomOwner.userID
        updateSnapshotFromRoom(current.message, room)
        snapshots[current.message.meetingID] = snapshot(current.message).copy(busy = false)
        minimize(host)
        toast(R.string.demo_meeting_still_in_meeting)
        return false
    }
    if (current.createsRoom && !current.joined) {
        current.endedConfirmed = true
        toast(R.string.demo_meeting_start_failed)
        finishSession(current, true)
    } else finishSession(current, current.endedConfirmed)
    return true
}

internal fun ChatMeetingCoordinator.onMeetingViewUnavailable(host: ChatMeetingActivity) {
    val current = session?.takeIf { it.host?.get() === host } ?: return
    if (current.joined && hasActiveMembership(current.message)) {
        host.forceClose()
        toast(R.string.demo_meeting_query_failed)
        return
    }
    if (current.createsRoom) {
        onHostClose(host)
    } else {
        toast(R.string.demo_meeting_query_failed)
        recoverLostHost(current)
        host.forceClose()
    }
}

internal fun ChatMeetingCoordinator.onHostDestroyed(host: ChatMeetingActivity, changingConfigurations: Boolean) {
    val current = session?.takeIf { it.host?.get() === host } ?: return
    current.host = null
    current.launching = false
    if (current.joined && hasActiveMembership(current.message)) {
        if (!changingConfigurations) {
            current.minimized = true
            updateMeetingFloating(current, foregroundActivity?.get())
            notifyMeetingChanged()
        }
        return
    }
    recoverLostHost(current)
}

private fun ChatMeetingCoordinator.recoverLostHost(current: ChatMeetingSession) {
    if (session !== current || current.releasing) return
    if (RoomStore.shared().state.currentRoom.value?.roomID != current.message.roomID) {
        finishSession(current, current.endedConfirmed)
        return
    }
    current.releasing = true
    val generation = accountGeneration
    RoomStore.shared().leaveRoom(object : CompletionHandler {
        public override fun onSuccess() = dispatch {
            if (!isCurrentSession(current, generation)) return@dispatch
            current.releasing = false
            finishSession(current, current.endedConfirmed)
        }
        public override fun onFailure(code: Int, desc: String) = dispatch {
            if (!isCurrentSession(current, generation)) return@dispatch
            current.releasing = false
            if (hasActiveMembership(current.message)) {
                current.joined = true
                if (current.joinedAt == 0L) current.joinedAt = SystemClock.elapsedRealtime()
                current.minimized = true
                updateMeetingFloating(current, foregroundActivity?.get())
            }
            toast(R.string.demo_meeting_still_in_meeting)
            notifyMeetingChanged()
        }
    })
}

internal fun ChatMeetingCoordinator.closeSessionUI(current: ChatMeetingSession, animated: Boolean = false) {
    current.invitationFailure = null
    announcementFailureDialog?.dismiss()
    announcementFailureDialog = null
    current.subscriptions?.cancel()
    current.subscriptions = null
    current.stopParticipantEvents?.invoke()
    current.stopParticipantEvents = null
    hideMeetingFloating(current)
    ChatMeetingForegroundService.stop(app, current)
    val host = current.host?.get()
    current.host = null
    host?.forceClose(animated)
}

internal fun ChatMeetingCoordinator.finishSession(current: ChatMeetingSession, didEnd: Boolean) {
    if (session !== current) return
    val generation = accountGeneration
    session = null
    if (!didEnd && current.joined && current.message.meetingID !in ended) applyRosterAfterLeaving(current.message)
    closeSessionUI(current, animated = current.joined)
    notifyMeetingChanged()
    if (didEnd) {
        markEnded(current.message)
        val isOwner = current.lastOwnerID == LoginStore.shared.loginState.loginUserInfo.value?.userID
        if (current.announced && (isOwner || (current.createsRoom && !current.joined))) notifyEnd(current.message)
    } else {
        if (current.joined && current.message.hasGroupContext && current.message.meetingID !in ended) {
            refreshGroupState(current.message, generation)
        }
        confirmEnd(current, generation)
    }
}

private fun ChatMeetingCoordinator.confirmEnd(current: ChatMeetingSession, generation: Long, attempts: Int = 3) {
    if (generation != accountGeneration || current.message.meetingID in ended) return
    RoomStore.shared().getRoomInfo(current.message.roomID, object : GetRoomInfoCompletionHandler {
        public override fun onSuccess(roomInfo: RoomInfo) = dispatch {
            if (generation != accountGeneration || session?.message?.meetingID == current.message.meetingID) return@dispatch
            if (roomInfo.participantCount == 0 && current.lastParticipantCount == 1 &&
                (groupStateSync.lastReceivedState(current.message.meetingID)?.participantCount ?: 1) <= 1) {
                markEnded(current.message)
                if (current.announced) notifyEnd(current.message)
            } else {
                updateSnapshotFromRoom(current.message, roomInfo)
                if (roomInfo.roomID == current.message.roomID) {
                    refreshOutsideMeetingRoster(current.message, generation, roomInfo.participantCount)
                }
                if (attempts > 1) coordinatorScope.launch { delay(2000); confirmEnd(current, generation, attempts - 1) }
            }
        }
        public override fun onFailure(code: Int, desc: String) = dispatch {
            if (generation != accountGeneration || session?.message?.meetingID == current.message.meetingID) return@dispatch
            if (code == 100004) {
                markEnded(current.message)
                if (current.announced && (current.lastParticipantCount == 1 || current.lastOwnerID == LoginStore.shared.loginState.loginUserInfo.value?.userID)) notifyEnd(current.message)
            } else if (attempts > 1) coordinatorScope.launch { delay(2000); confirmEnd(current, generation, attempts - 1) }
        }
    })
}

internal fun ChatMeetingCoordinator.prepareForLogoutIfNeeded(completion: (Boolean) -> Unit) {
    synchronizeAccount()
    val current = session
    if (entryRequestID != null || (current != null && !current.joined)) { toast(R.string.demo_meeting_busy); completion(false); return }
    if (LoginStore.shared.loginState.loginStatus.value != LoginStatus.LOGINED) { completion(true); return }
    val roomStore = RoomStore.shared()
    if (roomStore.state.currentRoom.value == null) { completion(true); return }
    val generation = accountGeneration
    roomStore.leaveRoom(object : CompletionHandler {
        public override fun onSuccess() = dispatch {
            if (generation != accountGeneration) { completion(false); return@dispatch }
            current?.takeIf { session === it }?.let { finishSession(it, false) }
            completion(true)
        }
        public override fun onFailure(code: Int, desc: String) = dispatch { toast(R.string.demo_meeting_still_in_meeting); completion(false) }
    })
}
