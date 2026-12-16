package io.trtc.tuikit.chat.uikit.components.room

import android.content.Context
import android.os.SystemClock
import com.tencent.imsdk.v2.V2TIMManager
import com.tencent.imsdk.v2.V2TIMMessage
import com.tencent.imsdk.v2.V2TIMValueCallback
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.message.MessageInputStore
import io.trtc.tuikit.atomicxcore.api.message.OfflinePushInfo
import io.trtc.tuikit.atomicxcore.api.message.SendMessageOption
import io.trtc.tuikit.atomicxcore.api.message.SendMessagePayload
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.room.ChatMeetingCoordinator.ChatMeetingSendFailure
import io.trtc.tuikit.chat.uikit.components.common.MessageOfflinePushInfoFactory
import java.util.UUID
import kotlinx.coroutines.flow.map

internal fun ChatMeetingCoordinator.decodeAttendanceNotice(raw: V2TIMMessage): ChatMeetingMessage? {
    if (raw.groupID.isNullOrEmpty()) return null
    val data = raw.customElem?.data ?: return null
    return ChatMeetingMessage.decode(data.toString(Charsets.UTF_8))?.takeIf {
        it.businessID == ChatMeetingMessage.ENDED_ID && !it.attendeeIDs.isNullOrEmpty()
    }
}

internal fun ChatMeetingCoordinator.applyAttendanceNotice(notice: ChatMeetingMessage, raw: V2TIMMessage, message: ChatMeetingMessage): Boolean {
    if (!message.hasGroupContext || accountKey.isEmpty() || raw.groupID != groupID(message) || notice.conversationID != message.conversationID ||
        notice.meetingID != message.meetingID || notice.roomID != message.roomID || notice.creatorID != message.creatorID) return false
    val key = attendanceKey(message)
    val sender = raw.sender?.takeIf { it.isNotEmpty() } ?: return false
    if (sender != message.creatorID && sender != attendancePublishers[key]) return false
    recordAttendance(message, notice.attendeeIDs.orEmpty())
    syncedAttendance.add(key)
    if (message.meetingID in ended) notifyMeetingChanged()
    return true
}

internal fun ChatMeetingCoordinator.refreshAttendance(message: ChatMeetingMessage) {
    if (!message.hasGroupContext) return
    val key = attendanceKey(message)
    val now = SystemClock.elapsedRealtime()
    if (key in syncedAttendance || attendanceRequests[key]?.let { now - it < 60_000L } == true) return
    attendanceRequests[key] = now
    val generation = accountGeneration
    val group = groupID(message)

    fun loadPage(cursor: V2TIMMessage?, remaining: Int) {
        V2TIMManager.getMessageManager().getGroupHistoryMessageList(group, 20, cursor,
            object : V2TIMValueCallback<List<V2TIMMessage>> {
                public override fun onSuccess(value: List<V2TIMMessage>?) = dispatch {
                    if (generation != accountGeneration || attendanceRequests[key] != now) return@dispatch
                    val page = value.orEmpty()
                    for (item in page) {
                        if (item.status != V2TIMMessage.V2TIM_MSG_STATUS_SEND_SUCC) continue
                        val notice = decodeAttendanceNotice(item) ?: continue
                        if (applyAttendanceNotice(notice, item, message)) return@dispatch
                    }
                    val next = page.lastOrNull() ?: return@dispatch
                    if (remaining > 1 && next.msgID != cursor?.msgID && next.timestamp + 300 >= message.createdAt) {
                        loadPage(next, remaining - 1)
                    }
                }

                public override fun onError(code: Int, desc: String?) = Unit
            })
    }
    loadPage(null, 10)
}

internal fun ChatMeetingCoordinator.attendanceKey(message: ChatMeetingMessage) = "${message.conversationID}/${message.meetingID}"

private fun ChatMeetingCoordinator.attendanceStorageKey(key: String) = "attendance_$accountKey/$key"

private fun ChatMeetingCoordinator.attendeeIDs(message: ChatMeetingMessage): List<String> {
    val key = attendanceKey(message)
    attendance[key]?.let { return it }
    if (accountKey.isEmpty() || !message.hasGroupContext) return emptyList()
    return attendance.getOrPut(key) {
        app.getSharedPreferences("demo_meeting", Context.MODE_PRIVATE)
            .getStringSet(attendanceStorageKey(key), emptySet()).orEmpty().toList()
    }
}

internal fun ChatMeetingCoordinator.recordAttendance(message: ChatMeetingMessage, ids: List<String>) {
    if (accountKey.isEmpty() || ids.isEmpty()) return
    val previous = attendeeIDs(message)
    val updated = (previous + ids.filter { it.isNotEmpty() }).distinct()
    if (updated == previous) return
    val key = attendanceKey(message)
    attendance[key] = updated
    if (message.hasGroupContext) {
        app.getSharedPreferences("demo_meeting", Context.MODE_PRIVATE).edit()
            .putStringSet(attendanceStorageKey(key), updated.toSet()).apply()
    }
}

internal fun ChatMeetingCoordinator.snapshot(message: ChatMeetingMessage): ChatMeetingSnapshot {
    val value = snapshots[message.meetingID] ?: ChatMeetingSnapshot()
    if (message.meetingID in ended) {
        val ids = attendeeIDs(message)
        return value.copy(status = ChatMeetingStatus.ENDED, joined = false,
            participants = ids.map { ChatMeetingPerson(it, if (it == message.creatorID) message.creatorName else "") },
            participantCount = ids.size.takeIf { it > 0 })
    }
    return value.copy(joined = session?.let { it.message.meetingID == message.meetingID && it.joined } == true)
}

internal fun ChatMeetingCoordinator.markEnded(message: ChatMeetingMessage) {
    dismissIncomingRoom(message.roomID)
    val firstEnd = ended.add(message.meetingID)
    cancelCardJoinIfPending(message)
    rosterSync.stopTrackingDeparture(message.meetingID)
    snapshots[message.meetingID] = snapshot(message).copy(status = ChatMeetingStatus.ENDED, busy = false)
    if (accountKey.isNotEmpty()) {
        app.getSharedPreferences("demo_meeting", Context.MODE_PRIVATE).edit().putStringSet("ended_$accountKey", ended.toSet()).apply()
        if (firstEnd && message.hasGroupContext) refreshAttendance(message)
    }
    notifyMeetingChanged()
}

internal fun ChatMeetingCoordinator.notifyEnd(message: ChatMeetingMessage) {
    if (message.hasGroupContext) {
        queueGroupState(message, true)
    } else if (message.directPeerID == null || LoginStore.shared.loginState.loginUserInfo.value?.userID != message.creatorID) {
        return
    }
    if (!publishedEndNotices.add(message.meetingID)) return
    val generation = accountGeneration
    val attendees = if (message.hasGroupContext) attendeeIDs(message) else emptyList()
    sendMeetingMessage(message.endNotice(attendees), message.conversationID) { failure ->
        if (generation == accountGeneration && failure != null) publishedEndNotices.remove(message.meetingID)
    }
}

internal fun ChatMeetingCoordinator.sendMeetingMessage(message: ChatMeetingMessage, conversationID: String, completion: (ChatMeetingSendFailure?) -> Unit) {
    val store = MessageInputStore.create(conversationID)
    val request = UUID.randomUUID().toString()
    sendingStores[request] = store
    val description = if (message.businessID == ChatMeetingMessage.ENDED_ID)
        app.getString(R.string.demo_meeting_ended_format, message.title) else message.title
    val push = conversationID.takeIf { it.startsWith("group_") }
        ?.removePrefix("group_")?.takeIf { it.isNotBlank() }?.let { groupID ->
            MessageOfflinePushInfoFactory.create(
                title = message.title, description = description, isGroup = true,
                senderId = groupID, senderNickName = message.title, faceUrl = null,
            )
        } ?: if (message.directPeerID != null && message.businessID == ChatMeetingMessage.ENDED_ID) {
            OfflinePushInfo(extensionInfo = mapOf("disablePush" to true))
        } else null
    store.sendMessage(SendMessagePayload.CustomSendMessagePayload(message.encoded(), description),
        SendMessageOption(needReadReceipt = false, onlineUserOnly = false, offlinePushInfo = push), object : CompletionHandler {
            public override fun onSuccess() = dispatch { sendingStores.remove(request); completion(null) }
            public override fun onFailure(code: Int, desc: String) = dispatch {
                sendingStores.remove(request)
                completion(ChatMeetingSendFailure(code, desc))
            }
        })
}
