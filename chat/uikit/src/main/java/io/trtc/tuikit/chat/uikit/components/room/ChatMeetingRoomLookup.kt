package io.trtc.tuikit.chat.uikit.components.room

import android.app.Activity
import android.os.SystemClock
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.room.GetRoomInfoCompletionHandler
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.room.ChatMeetingCoordinator.ChatMeetingSession
import java.lang.ref.WeakReference
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun ChatMeetingCoordinator.join(message: ChatMeetingMessage, activity: Activity) {
    synchronizeAccount()
    if (hasMeetingContextConflict(message)) { toast(R.string.demo_meeting_invalid); return }
    session?.takeIf { it.message.meetingID == message.meetingID }?.let { current ->
        if (current.joined) {
            restore(activity)
        } else if (!current.sending && current.host?.get() == null) {
            if (current.announced) launchHost(current) else publishMeetingInvitation(current)
        }
        return
    }
    if (snapshot(message).status == ChatMeetingStatus.ENDED) { toast(R.string.demo_meeting_ended); return }
    if (!canEnter()) return
    val request = UUID.randomUUID().toString()
    val generation = accountGeneration
    entryRequestID = request
    beginRoomQuery(message, request, generation)
    knownMeetings[message.meetingID] = message
    snapshots[message.meetingID] = snapshot(message).copy(busy = true)
    notifyMeetingChanged()
    queryRoomForJoin(message, WeakReference(activity), request, generation, retry = 0)
}

private fun ChatMeetingCoordinator.queryRoomForJoin(
    message: ChatMeetingMessage, source: WeakReference<Activity>, request: String, generation: Long, retry: Int,
) {
    fun isCurrentRequest(): Boolean = entryRequestID == request && accountGeneration == generation &&
        roomQueries[message.meetingID] == request
    fun foregroundHost(): Activity? = source.get()?.takeIf {
        !it.isFinishing && !it.isDestroyed && foregroundActivity?.get() === it
    }
    if (!isCurrentRequest()) return
    if (foregroundHost() == null || message.meetingID in ended) {
        finishCardJoin(message, request, generation)
        return
    }
    RoomStore.shared().getRoomInfo(message.roomID, object : GetRoomInfoCompletionHandler {
        public override fun onSuccess(roomInfo: RoomInfo) = dispatch {
            synchronizeAccount()
            if (!isCurrentRequest()) return@dispatch
            finishCardJoin(message, request, generation)
            if (foregroundHost() == null || message.meetingID in ended) return@dispatch
            updateSnapshotFromRoom(message, roomInfo)
            if (!isJoinableRoom(message, roomInfo)) {
                toast(R.string.demo_meeting_query_failed)
                return@dispatch
            }
            if (!canEnter()) return@dispatch
            val current = ChatMeetingSession(message, false).also { it.source = source }
            session = current
            snapshots[message.meetingID] = snapshot(message).copy(status = ChatMeetingStatus.RUNNING, busy = true)
            notifyMeetingChanged()
            launchHost(current)
        }
        public override fun onFailure(code: Int, desc: String) = dispatch {
            synchronizeAccount()
            if (!isCurrentRequest()) return@dispatch
            if (foregroundHost() == null || message.meetingID in ended) {
                finishCardJoin(message, request, generation)
                return@dispatch
            }
            val age = System.currentTimeMillis() / 1000.0 - message.createdAt
            val delayMs = cardJoinRetryDelayMs(code, age, retry)
            if (delayMs != null) {
                coordinatorScope.launch {
                    delay(delayMs)
                    synchronizeAccount()
                    queryRoomForJoin(message, source, request, generation, retry + 1)
                }
                return@dispatch
            }
            finishCardJoin(message, request, generation)
            markQueryUnavailable(message)
            toast(R.string.demo_meeting_query_failed)
        }
    })
}

internal fun cardJoinRetryDelayMs(code: Int, age: Double, retry: Int): Long? {
    if (code != 100004 || age !in -5.0..<30.0) return null
    return when (retry) {
        0 -> 500L
        1 -> 1500L
        else -> null
    }
}

private fun ChatMeetingCoordinator.finishCardJoin(message: ChatMeetingMessage, request: String, generation: Long) {
    if (entryRequestID != request || !finishRoomQuery(message, request, generation)) return
    entryRequestID = null
    snapshots[message.meetingID] = snapshot(message).copy(busy = false)
    notifyMeetingChanged()
}

internal fun ChatMeetingCoordinator.cancelCardJoinIfPending(message: ChatMeetingMessage) {
    val request = entryRequestID ?: return
    finishCardJoin(message, request, accountGeneration)
}

private fun ChatMeetingCoordinator.markQueryUnavailable(message: ChatMeetingMessage) {
    val value = snapshot(message)
    if (value.joined || message.meetingID in ended) return
    snapshots[message.meetingID] = value.copy(status = ChatMeetingStatus.UNAVAILABLE, participantCount = null, busy = false)
    notifyMeetingChanged()
}

private fun ChatMeetingCoordinator.handleMissingRoom(message: ChatMeetingMessage, remaining: Int, missingCount: Int) {
    if (message.meetingID in ended || snapshot(message).joined) return
    if (missingCount >= 3 && System.currentTimeMillis() / 1000.0 - message.createdAt >= 30) {
        markEnded(message)
        return
    }
    markQueryUnavailable(message)
    retryRoomQuery(message, remaining, missingCount)
}

private fun ChatMeetingCoordinator.beginRoomQuery(message: ChatMeetingMessage, request: String, generation: Long) {
    roomQueries[message.meetingID] = request
    coordinatorScope.launch {
        delay(ChatMeetingCoordinator.ROOM_QUERY_TIMEOUT_MS)
        if (!finishRoomQuery(message, request, generation)) return@launch
        val joining = entryRequestID == request
        if (joining) entryRequestID = null
        markQueryUnavailable(message)
        if (joining && message.meetingID !in ended) toast(R.string.demo_meeting_query_failed)
    }
}

private fun ChatMeetingCoordinator.finishRoomQuery(message: ChatMeetingMessage, request: String, generation: Long): Boolean {
    if (generation != accountGeneration || roomQueries[message.meetingID] != request) return false
    roomQueries.remove(message.meetingID)
    lastRoomRefreshAt[message.meetingID] = SystemClock.elapsedRealtime()
    return true
}

private fun ChatMeetingCoordinator.retryRoomQuery(message: ChatMeetingMessage, remaining: Int, missingCount: Int = 0) {
    if (remaining <= 0) return
    val generation = accountGeneration
    val refreshedAt = lastRoomRefreshAt[message.meetingID]
    coordinatorScope.launch {
        delay(if (remaining == 2) 2000L else 4000L)
        if (generation != accountGeneration || lastRoomRefreshAt[message.meetingID] != refreshedAt ||
            message.meetingID in roomQueries || foregroundActivity?.get() == null) return@launch
        val value = snapshot(message)
        val shouldRetry = if (missingCount > 0) value.status == ChatMeetingStatus.UNAVAILABLE
            else value.status == ChatMeetingStatus.RUNNING && value.participantCount == null &&
                recentGroupParticipantCount(message) == null
        if (value.joined || !shouldRetry) return@launch
        refresh(message, force = true, countRetries = remaining - 1, missingCount = missingCount)
    }
}

internal fun ChatMeetingCoordinator.refresh(message: ChatMeetingMessage, force: Boolean = false) {
    refresh(message, force, countRetries = 2, missingCount = 0)
}

private fun ChatMeetingCoordinator.refresh(message: ChatMeetingMessage, force: Boolean, countRetries: Int, missingCount: Int) {
    synchronizeAccount()
    if (accountKey.isEmpty() || hasMeetingContextConflict(message)) return
    knownMeetings[message.meetingID] = message
    if (message.meetingID in ended) {
        refreshAttendance(message)
        return
    }
    if (message.meetingID in roomQueries) return
    if (session?.let { it.message.meetingID == message.meetingID && !it.joined } == true) return
    val now = SystemClock.elapsedRealtime()
    if (!force && now - (lastRoomRefreshAt[message.meetingID] ?: -20000) < 15000) return
    lastRoomRefreshAt[message.meetingID] = now
    val generation = accountGeneration
    val request = UUID.randomUUID().toString()
    beginRoomQuery(message, request, generation)
    refreshGroupState(message, generation)
    RoomStore.shared().getRoomInfo(message.roomID, object : GetRoomInfoCompletionHandler {
        public override fun onSuccess(roomInfo: RoomInfo) = dispatch {
            if (!finishRoomQuery(message, request, generation)) return@dispatch
            updateSnapshotFromRoom(message, roomInfo)
            if (roomInfo.roomID == message.roomID) refreshOutsideMeetingRoster(message, generation, roomInfo.participantCount)
            retryRoomQuery(message, countRetries)
        }
        public override fun onFailure(code: Int, desc: String) = dispatch {
            if (!finishRoomQuery(message, request, generation)) return@dispatch
            if (code == 100004) handleMissingRoom(message, countRetries, missingCount + 1)
            else markQueryUnavailable(message)
        }
    })
}

private fun ChatMeetingCoordinator.isJoinableRoom(message: ChatMeetingMessage, room: RoomInfo): Boolean =
    room.roomID == message.roomID

internal fun ChatMeetingCoordinator.recentGroupParticipantCount(message: ChatMeetingMessage): Int? {
    if (!message.hasGroupContext) return null
    val state = groupStateSync.lastReceivedState(message.meetingID)?.takeIf { it.isValid && !it.ended && it.roomID == message.roomID } ?: return null
    val age = System.currentTimeMillis() / 1000.0 - state.updatedAt
    return state.participantCount.takeIf { age >= -5 && age < 30 }
}

internal fun ChatMeetingCoordinator.updateSnapshotFromRoom(message: ChatMeetingMessage, room: RoomInfo) {
    if (message.meetingID in ended) return
    if (message.hasGroupContext && room.roomID == message.roomID && room.roomOwner.userID.isNotEmpty()) {
        attendancePublishers[attendanceKey(message)] = room.roomOwner.userID
    }
    val current = session?.takeIf { it.message.meetingID == message.meetingID && room.roomID == message.roomID }
    val value = snapshot(message)
    val canJoin = isJoinableRoom(message, room)
    val count = if (current != null) maxOf(room.participantCount, current.participantIDs.size, if (current.joined) 1 else 0)
        .takeIf { it > 0 } ?: value.participantCount
    else if (canJoin) room.participantCount.takeIf { it > 0 } ?: recentGroupParticipantCount(message) else null
    snapshots[message.meetingID] = value.copy(
        status = when {
            current?.createsRoom == true && !current.joined -> ChatMeetingStatus.STARTING
            current != null || canJoin -> ChatMeetingStatus.RUNNING
            else -> ChatMeetingStatus.UNAVAILABLE
        },
        participantCount = count,
        participants = if (current == null && !canJoin) emptyList() else value.participants.ifEmpty {
            val owner = room.roomOwner
            val departedUserID = if (rosterSync.hasLeft(message.meetingID)) LoginStore.shared.loginState.loginUserInfo.value?.userID else null
            if (owner.userID.isEmpty() || owner.userID == departedUserID) emptyList()
            else listOf(ChatMeetingPerson(owner.userID, owner.userName, owner.avatarURL))
        })
    notifyMeetingChanged()
    if (current?.joined == true) queueGroupState(message)
}
