package io.trtc.tuikit.chat.uikit.components.room

import android.os.SystemClock
import com.tencent.imsdk.v2.V2TIMCallback
import com.tencent.imsdk.v2.V2TIMManager
import com.tencent.imsdk.v2.V2TIMValueCallback
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.room.GetRoomInfoCompletionHandler
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.room.ChatMeetingCoordinator.ChatMeetingSession
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class ChatMeetingGroupStateSync internal constructor() {
    private val receivedGroupStates = mutableMapOf<String, ChatMeetingGroupState>()
    internal val pendingGroupStates = mutableMapOf<String, ChatMeetingGroupState>()
    internal val publishedGroupStates = mutableMapOf<String, ChatMeetingGroupState>()
    internal val lastGroupPublish = mutableMapOf<String, Long>()
    private val groupPublishRequests = mutableMapOf<String, String>()
    internal val groupWriteByteLimits = mutableMapOf<String, Int>()
    internal var publishJob: Job? = null

    internal fun reset() {
        receivedGroupStates.clear()
        pendingGroupStates.clear()
        publishedGroupStates.clear()
        lastGroupPublish.clear()
        groupPublishRequests.clear()
        groupWriteByteLimits.clear()
        publishJob?.cancel()
        publishJob = null
    }

    internal fun lastReceivedState(meetingID: String): ChatMeetingGroupState? = receivedGroupStates[meetingID]

    internal fun rememberRemoteState(state: ChatMeetingGroupState): Boolean {
        val previous = receivedGroupStates[state.meetingID]
        if (previous != null && previous.updatedAt > state.updatedAt && !state.ended) return false
        receivedGroupStates[state.meetingID] = state
        return true
    }

    internal fun forgetRemoteState(meetingID: String) {
        receivedGroupStates.remove(meetingID)
        publishedGroupStates.remove(meetingID)
    }

    internal fun hasInFlightWrite(groupID: String): Boolean = groupID in groupPublishRequests

    internal fun beginWrite(groupID: String, requestID: String) {
        groupPublishRequests[groupID] = requestID
    }

    internal fun isCurrentWrite(groupID: String, requestID: String): Boolean = groupPublishRequests[groupID] == requestID

    internal fun clearWrite(groupID: String) {
        groupPublishRequests.remove(groupID)
    }
}

internal fun ChatMeetingCoordinator.refreshGroupState(message: ChatMeetingMessage, generation: Long) {
    if (!message.hasGroupContext) return
    readAttributes(groupID(message), listOf(ChatMeetingGroupState.ATTRIBUTE_KEY)) { attributes ->
        if (generation != accountGeneration || attributes == null) return@readAttributes
        val states = ChatMeetingGroupState.decodeStates(attributes[ChatMeetingGroupState.ATTRIBUTE_KEY])
        states[message.meetingID]?.let { applyGroupState(it, message) }
    }
}

internal fun ChatMeetingCoordinator.applyGroupState(state: ChatMeetingGroupState, message: ChatMeetingMessage) {
    if (state.meetingID != message.meetingID || state.roomID != message.roomID || !groupStateSync.rememberRemoteState(state)) return
    if (state.ended) {
        val current = session?.takeIf { it.message.meetingID == message.meetingID }
        if (current?.joined == true && RoomStore.shared().state.currentRoom.value?.roomID == message.roomID) {
            confirmRemoteEnd(current)
        } else {
            markEnded(message)
            current?.let { finishSession(it, true) }
        }
    } else if (message.meetingID !in ended) {
        val value = snapshot(message)
        val departedUserID = if (rosterSync.hasLeft(message.meetingID)) {
            LoginStore.shared.loginState.loginUserInfo.value?.userID
        } else null
        snapshots[message.meetingID] = value.copy(
            participantCount = if (!value.joined && value.status == ChatMeetingStatus.RUNNING && value.participantCount == null)
                recentGroupParticipantCount(message) else value.participantCount,
            participants = if (value.joined) value.participants else selectOutsideMeetingRoster(
                value.participants, state.rosterParticipants, maxOf(state.participantCount, value.participantCount ?: 0),
                departedUserID, complete = false,
            ),
        )
        notifyMeetingChanged()
    }
}

private fun ChatMeetingCoordinator.confirmRemoteEnd(current: ChatMeetingSession) {
    if (current.releasing || session !== current) return
    val generation = accountGeneration
    RoomStore.shared().getRoomInfo(current.message.roomID, object : GetRoomInfoCompletionHandler {
        public override fun onSuccess(roomInfo: RoomInfo) = dispatch {
            if (isCurrentSession(current, generation) && roomInfo.participantCount > 0) {
                groupStateSync.forgetRemoteState(current.message.meetingID)
                updateSnapshotFromRoom(current.message, roomInfo)
            }
        }
        public override fun onFailure(code: Int, desc: String) = dispatch {
            if (!isCurrentSession(current, generation) || code != 100004) return@dispatch
            current.endedConfirmed = true
            current.releasing = true
            RoomStore.shared().leaveRoom(object : CompletionHandler {
                public override fun onSuccess() = dispatch {
                    if (isCurrentSession(current, generation)) { current.releasing = false; finishSession(current, true) }
                }
                public override fun onFailure(code: Int, desc: String) = dispatch {
                    if (!isCurrentSession(current, generation)) return@dispatch
                    current.releasing = false
                    if (RoomStore.shared().state.currentRoom.value?.roomID != current.message.roomID) finishSession(current, true)
                    else toast(R.string.demo_meeting_still_in_meeting)
                }
            })
        }
    })
}

internal fun ChatMeetingCoordinator.queueGroupState(message: ChatMeetingMessage, didEnd: Boolean = false) {
    if (!message.hasGroupContext) return
    val value = snapshot(message)
    if (!didEnd && (!value.joined || (value.participantCount ?: 0) <= 0)) return
    val state = buildGroupStateSnapshot(message, value, didEnd)
    if (groupStateSync.publishedGroupStates[message.meetingID] == state && !groupStateSync.hasInFlightWrite(groupID(message)) &&
        SystemClock.elapsedRealtime() - (groupStateSync.lastGroupPublish[message.meetingID] ?: -ChatMeetingCoordinator.GROUP_HEARTBEAT_INTERVAL_MS) < ChatMeetingCoordinator.GROUP_HEARTBEAT_INTERVAL_MS) return
    if (!state.isValid) return
    groupStateSync.pendingGroupStates[message.meetingID] = state
    if (groupStateSync.publishJob?.isActive == true) return
    val generation = accountGeneration
    groupStateSync.publishJob = coordinatorScope.launch {
        delay(500)
        if (generation != accountGeneration) return@launch
        groupStateSync.pendingGroupStates.keys.toList().forEach { knownMeetings[it]?.let { message -> publishGroupState(message, generation) } }
    }
}

internal fun buildGroupStateSnapshot(message: ChatMeetingMessage, value: ChatMeetingSnapshot, didEnd: Boolean): ChatMeetingGroupState {
    val count = if (didEnd) 0 else value.participantCount ?: 0
    val roster = value.participants.asSequence().filter { it.id.isNotEmpty() && it.id.toByteArray().size <= 256 }
        .distinctBy { it.id }.take(minOf(count, ChatMeetingGroupState.MAX_ROSTER_SIZE)).toList()
    val previewSize = ChatMeetingGroupState.LEGACY_PREVIEW_SIZE
    val people = roster.take(previewSize).map {
        val name = it.displayName().take(32).takeIf { name -> name.toByteArray().size <= 128 }.orEmpty()
        ChatMeetingPerson(it.id, name)
    }
    val additionalIDs = roster.drop(previewSize).map { it.id }.takeIf { it.isNotEmpty() }
    return ChatMeetingGroupState(1, message.meetingID, message.roomID, count, people, didEnd, 0.0, additionalIDs)
}

private fun ChatMeetingCoordinator.publishGroupState(message: ChatMeetingMessage, generation: Long, attempts: Int = 3) {
    if (generation != accountGeneration) return
    val state = groupStateSync.pendingGroupStates[message.meetingID] ?: return
    val group = groupID(message)
    if (groupStateSync.hasInFlightWrite(group)) return
    if (!state.ended && !snapshot(message).joined) { groupStateSync.pendingGroupStates.remove(message.meetingID); return }
    val request = UUID.randomUUID().toString()
    groupStateSync.beginWrite(group, request)
    fun finish(success: Boolean, written: Boolean) =
        finishGroupPublish(message, state, group, request, generation, attempts, success, written)
    coordinatorScope.launch {
        delay(ChatMeetingCoordinator.ROOM_QUERY_TIMEOUT_MS)
        finish(false, false)
    }
    readAttributes(group, listOf(ChatMeetingGroupState.ATTRIBUTE_KEY)) { attributes ->
        writeGroupState(state, message, group, request, generation, attributes, ::finish)
    }
}

private fun ChatMeetingCoordinator.finishGroupPublish(message: ChatMeetingMessage, state: ChatMeetingGroupState,
                                                      group: String, request: String, generation: Long,
                                                      attempts: Int, success: Boolean, written: Boolean) {
    if (generation != accountGeneration || !groupStateSync.isCurrentWrite(group, request)) return
    groupStateSync.clearWrite(group)
    if (written) {
        groupStateSync.publishedGroupStates[message.meetingID] = state
        groupStateSync.lastGroupPublish[message.meetingID] = SystemClock.elapsedRealtime()
        if (groupStateSync.pendingGroupStates[message.meetingID] == state) groupStateSync.pendingGroupStates.remove(message.meetingID)
    }
    coordinatorScope.launch {
        delay(1000)
        if (generation != accountGeneration) return@launch
        groupStateSync.pendingGroupStates.keys.toList().forEach { id ->
            val other = knownMeetings[id] ?: return@forEach
            if (groupID(other) != group) return@forEach
            if (id != message.meetingID) publishGroupState(other, generation)
            else if (success || attempts > 1) publishGroupState(other, generation, if (success) 3 else attempts - 1)
        }
    }
}

private fun ChatMeetingCoordinator.writeGroupState(state: ChatMeetingGroupState, message: ChatMeetingMessage,
                                                   group: String, request: String, generation: Long,
                                                   attributes: Map<String?, String?>?, finish: (Boolean, Boolean) -> Unit) {
    if (generation != accountGeneration || !groupStateSync.isCurrentWrite(group, request)) return
    if (attributes == null) { finish(false, false); return }
    if (!state.ended && !snapshot(message).joined) {
        groupStateSync.pendingGroupStates.remove(message.meetingID)
        finish(true, false)
        return
    }
    val states = ChatMeetingGroupState.decodeStates(attributes[ChatMeetingGroupState.ATTRIBUTE_KEY]).toMutableMap()
    states[message.meetingID]?.takeIf { it.ended }?.let {
        groupStateSync.pendingGroupStates.remove(message.meetingID)
        applyGroupState(it, message)
        finish(true, false)
        return
    }
    states[message.meetingID] = state.copy(updatedAt = System.currentTimeMillis() / 1000.0)
    val byteLimit = groupStateSync.groupWriteByteLimits[group] ?: ChatMeetingGroupState.WRITE_BYTE_LIMIT
    val json = ChatMeetingGroupState.encodeStates(states, message.meetingID, byteLimit)
    if (json == null) { finish(false, false); return }
    val bytes = json.toByteArray(Charsets.UTF_8).size
    V2TIMManager.getGroupManager().setGroupAttributes(group, hashMapOf(ChatMeetingGroupState.ATTRIBUTE_KEY to json), object : V2TIMCallback {
        public override fun onSuccess() = dispatch { finish(true, true) }
        public override fun onError(code: Int, desc: String) = dispatch {
            if (generation != accountGeneration || !groupStateSync.isCurrentWrite(group, request)) return@dispatch
            val minimum = ChatMeetingGroupState.MINIMUM_WRITE_BYTE_LIMIT
            if (code == 10046 && byteLimit > minimum) {
                groupStateSync.groupWriteByteLimits[group] = maxOf(minimum, minOf(byteLimit, bytes) / 2)
            }
            finish(false, false)
        }
    })
}

internal fun ChatMeetingCoordinator.readAttributes(group: String, keys: List<String>, completion: (Map<String?, String?>?) -> Unit) {
    V2TIMManager.getGroupManager().getGroupAttributes(group, keys, object : V2TIMValueCallback<Map<String?, String?>?> {
        public override fun onSuccess(value: Map<String?, String?>?) = dispatch { completion(value ?: emptyMap()) }
        public override fun onError(code: Int, desc: String) = dispatch { completion(null) }
    })
}
