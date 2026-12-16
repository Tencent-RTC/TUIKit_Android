package io.trtc.tuikit.chat.uikit.components.room

import android.app.Activity
import android.os.SystemClock
import com.tencent.imsdk.v2.V2TIMManager
import com.tencent.imsdk.v2.V2TIMUserFullInfo
import com.tencent.imsdk.v2.V2TIMValueCallback
import io.trtc.tuikit.atomicxcore.api.ListResultCompletionHandler
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.room.CallUserToRoomCompletionHandler
import io.trtc.tuikit.atomicxcore.api.room.RoomCall
import io.trtc.tuikit.atomicxcore.api.room.RoomCallResult
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipant
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantStatus
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantStore
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.room.ChatMeetingCoordinator.ChatMeetingSession
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class ChatMeetingProfileLookup internal constructor() {
    internal val profileCache = mutableMapOf<String, ChatMeetingPerson>()
    internal val profileFetchedAt = mutableMapOf<String, Long>()
    internal val profileRequests = mutableMapOf<String, String>()
    internal val profileRetryAfter = mutableMapOf<String, Long>()

    internal fun reset() {
        profileCache.clear()
        profileFetchedAt.clear()
        profileRequests.clear()
        profileRetryAfter.clear()
    }
}

internal fun ChatMeetingCoordinator.handleOutgoingCallFinished(roomID: String, call: RoomCall) {
    val current = session?.takeIf { it.joined && it.message.roomID == roomID } ?: return
    if (call.caller.userID != LoginStore.shared.loginState.loginUserInfo.value?.userID) return
    if (current.outgoingInvitations.remove(call.callee.userID) != null) notifyMeetingChanged()
}

internal fun ChatMeetingCoordinator.handleUnansweredCall(roomID: String, call: RoomCall) {
    val current = session?.takeIf { it.joined && it.message.roomID == roomID } ?: return
    if (call.caller.userID != LoginStore.shared.loginState.loginUserInfo.value?.userID) return
    current.outgoingInvitations.remove(call.callee.userID)
    current.callingParticipants = current.callingParticipants.filterNot { it.id == call.callee.userID }
    if (call.callee.userID !in current.participantIDs) {
        rememberInactive(listOf(ChatMeetingPerson(call.callee.userID, call.callee.userName, call.callee.avatarURL)), current)
    }
    notifyMeetingChanged()
}

internal fun ChatMeetingCoordinator.displayPeople(people: List<ChatMeetingPerson>): List<ChatMeetingPerson> {
    if (accountKey.isNotEmpty()) {
        val now = SystemClock.elapsedRealtime()
        val missing = people.map { it.id }.distinct().filter { id ->
            id.isNotEmpty() && id !in profileLookup.profileRequests && now >= (profileLookup.profileRetryAfter[id] ?: 0L) &&
                (profileLookup.profileFetchedAt[id]?.let { now - it >= ChatMeetingCoordinator.PROFILE_CACHE_LIFETIME_MS } ?: true)
        }
        missing.chunked(100).forEach { ids ->
            val request = UUID.randomUUID().toString()
            val generation = accountGeneration
            ids.forEach { profileLookup.profileRequests[it] = request }
            coordinatorScope.launch {
                delay(ChatMeetingCoordinator.ROOM_QUERY_TIMEOUT_MS)
                completeProfiles(null, ids, request, generation)
            }
            V2TIMManager.getInstance().getUsersInfo(ids, object : V2TIMValueCallback<List<V2TIMUserFullInfo>?> {
                public override fun onSuccess(profiles: List<V2TIMUserFullInfo>?) = dispatch {
                    completeProfiles(profiles, ids, request, generation)
                }
                public override fun onError(code: Int, desc: String?) = dispatch {
                    completeProfiles(null, ids, request, generation)
                }
            })
        }
    }
    return people.map { person ->
        val profile = profileLookup.profileCache[person.id]
        person.copy(name = profile?.name?.takeIf { it.isNotBlank() } ?: person.name,
            avatar = profile?.avatar?.takeIf { it.isNotBlank() } ?: person.avatar)
    }
}

private fun ChatMeetingCoordinator.completeProfiles(profiles: List<V2TIMUserFullInfo>?, ids: List<String>, request: String, generation: Long) {
    if (generation != accountGeneration) return
    val now = SystemClock.elapsedRealtime()
    val users = profiles.orEmpty().associateBy { it.userID }
    var updated = false
    ids.filter { profileLookup.profileRequests[it] == request }.forEach { id ->
        profileLookup.profileRequests.remove(id)
        val profile = users[id]
        if (profile != null) {
            val person = ChatMeetingPerson(id, profile.nickName.orEmpty(), profile.faceUrl.orEmpty())
            if (profileLookup.profileCache[id] != person) updated = true
            profileLookup.profileCache[id] = person
            profileLookup.profileFetchedAt[id] = now
            profileLookup.profileRetryAfter.remove(id)
        } else {
            profileLookup.profileRetryAfter[id] = now + ChatMeetingCoordinator.PROFILE_RETRY_DELAY_MS
        }
    }
    if (updated) notifyMeetingChanged()
}

internal fun ChatMeetingCoordinator.callingPeople(message: ChatMeetingMessage): List<ChatMeetingPerson> {
    val current = session?.takeIf { it.joined && it.message.meetingID == message.meetingID } ?: return emptyList()
    if (message.meetingID in ended) return emptyList()
    return current.callingParticipants.filterNot { it.id in current.participantIDs }
}

internal fun ChatMeetingCoordinator.inactivePeople(message: ChatMeetingMessage): List<ChatMeetingPerson> {
    val current = session?.takeIf { it.joined && it.message.meetingID == message.meetingID } ?: return emptyList()
    if (message.meetingID in ended) return emptyList()
    val callingIDs = current.callingParticipants.mapTo(mutableSetOf()) { it.id }
    return current.inactiveParticipants.filterNot { it.id in current.participantIDs || it.id in callingIDs }
}

internal fun ChatMeetingCoordinator.rememberInactive(people: List<ChatMeetingPerson>, current: ChatMeetingSession) {
    current.inactiveParticipants = ChatMeetingPerson.ordered(current.inactiveParticipants + people, current.inactiveParticipants)
}

internal fun ChatMeetingCoordinator.getExcluded(message: ChatMeetingMessage): Set<String> = buildSet {
    LoginStore.shared.loginState.loginUserInfo.value?.userID?.let { add(it) }
    session?.takeIf { it.message.roomID == message.roomID && it.joined }?.let { current ->
        addAll(current.participantIDs)
        current.callingParticipants.forEach { add(it.id) }
        addAll(current.outgoingInvitations.keys)
        val state = RoomParticipantStore.create(message.roomID).state
        state.participantList.value.filter { it.roomStatus == RoomParticipantStatus.IN_ROOM }.forEach { add(it.userID) }
        state.pendingParticipantList.value.filter { it.roomStatus == RoomParticipantStatus.IN_CALLING }.forEach { add(it.userID) }
    }
}

private fun ChatMeetingCoordinator.releaseInvitations(current: ChatMeetingSession, request: UUID, ids: List<String>) {
    var removed = false
    for (id in ids) {
        if (current.outgoingInvitations[id] == request) {
            current.outgoingInvitations.remove(id)
            removed = true
        }
    }
    if (removed) notifyMeetingChanged()
}

private fun ChatMeetingCoordinator.trackInvitations(current: ChatMeetingSession, generation: Long, targets: List<String>): UUID {
    val request = UUID.randomUUID()
    targets.forEach { current.outgoingInvitations[it] = request }
    notifyMeetingChanged()
    coordinatorScope.launch {
        delay(ChatMeetingCoordinator.INVITATION_TIMEOUT_SECONDS * 1000L)
        if (isCurrentSession(current, generation)) releaseInvitations(current, request, targets)
    }
    return request
}

internal fun meetingInvitationTargets(ids: List<String>, excluded: Set<String>): List<String> =
    ids.asSequence().filter { it.isNotBlank() && it !in excluded }.distinct().take(20).toList()

internal fun ChatMeetingCoordinator.inviteDirectPeer(current: ChatMeetingSession) {
    val message = current.message
    if (session !== current || !current.createsRoom || !current.announced || current.directInvitationAttempted ||
        !hasActiveMembership(message)) return
    val userID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
    val target = quickMeetingDirectPeerID(message.conversationID, userID) ?: return
    if (message.creatorID != userID) return
    current.directInvitationAttempted = true
    val generation = accountGeneration
    val targets = listOf(target)
    val request = trackInvitations(current, generation, targets)
    fun fail() {
        if (!isCurrentSession(current, generation)) return
        releaseInvitations(current, request, targets)
        toast(R.string.demo_meeting_invitation_failed)
    }
    RoomStore.shared().callUserToRoom(message.roomID, targets, ChatMeetingCoordinator.INVITATION_TIMEOUT_SECONDS,
        message.encoded(), object : CallUserToRoomCompletionHandler {
            public override fun onSuccess(result: Map<String, RoomCallResult>) = dispatch {
                if (result[target] == null) fail()
            }

            public override fun onFailure(code: Int, desc: String) = dispatch { fail() }
        })
}

internal fun ChatMeetingCoordinator.canInvite(message: ChatMeetingMessage): Boolean = session?.let { current ->
    val active = current.message
    current.joined && !current.releasing && message.meetingID !in ended &&
        active.meetingID == message.meetingID && active.roomID == message.roomID &&
        active.conversationID == message.conversationID && active.creatorID == message.creatorID
} == true

internal fun ChatMeetingCoordinator.invite(message: ChatMeetingMessage, activity: Activity) {
    synchronizeAccount()
    if (!canInvite(message) || !hasActiveMembership(message) || isInvitePickerOpen || activity.isFinishing ||
        activity.isDestroyed || activity is ChatMeetingInviteActivity) return
    isInvitePickerOpen = true
    try {
        ChatMeetingInviteActivity.start(activity, message)
    } catch (_: android.content.ActivityNotFoundException) {
        isInvitePickerOpen = false
    }
}

internal fun ChatMeetingCoordinator.invitePeople(message: ChatMeetingMessage, ids: List<String>, completion: (Set<String>) -> Unit) {
    synchronizeAccount()
    val current = session?.takeIf { canInvite(message) && hasActiveMembership(message) }
        ?: run { completion(ids.toSet()); return }
    val payload = if (current.message.hasGroupContext) current.message.encoded() else ChatMeetingDirectCall.encode(message.roomID)
    if (payload == null) { completion(ids.toSet()); return }
    val generation = accountGeneration
    loadParticipants(current, null, emptySet(), emptySet()) { success ->
        if (!isCurrentSession(current, generation)) return@loadParticipants
        val targets = meetingInvitationTargets(ids, getExcluded(message))
        if (targets.isEmpty()) { completion(emptySet()); return@loadParticipants }
        if (!success || !canInvite(message) || !hasActiveMembership(message)) {
            completion(targets.toSet())
            return@loadParticipants
        }
        val request = trackInvitations(current, generation, targets)
        fun complete(failed: List<String>) {
            if (!isCurrentSession(current, generation)) return
            releaseInvitations(current, request, failed)
            completion(failed.toSet() - getExcluded(message))
        }
        RoomStore.shared().callUserToRoom(message.roomID, targets, ChatMeetingCoordinator.INVITATION_TIMEOUT_SECONDS,
            payload, object : CallUserToRoomCompletionHandler {
                public override fun onSuccess(result: Map<String, RoomCallResult>) = dispatch {
                    complete(targets.filterNot { result.containsKey(it) })
                }

                public override fun onFailure(code: Int, desc: String) = dispatch { complete(targets) }
            })
    }
}

private fun ChatMeetingCoordinator.loadParticipants(current: ChatMeetingSession, cursor: String?, visited: Set<String>, collected: Set<String>, completion: (Boolean) -> Unit) {
    val generation = accountGeneration
    RoomParticipantStore.create(current.message.roomID).getParticipantList(cursor, object : ListResultCompletionHandler<RoomParticipant> {
        public override fun onSuccess(result: List<RoomParticipant>, cursor: String) = dispatch {
            if (!isCurrentSession(current, generation)) return@dispatch
            val joinedIDs = result.filter { it.roomStatus == RoomParticipantStatus.IN_ROOM }.map { it.userID }
            recordAttendance(current.message, joinedIDs)
            val ids = collected + joinedIDs
            when {
                cursor.isEmpty() -> {
                    current.participantIDs = ids
                    current.outgoingInvitations.keys.removeAll(ids)
                    notifyMeetingChanged()
                    completion(true)
                }
                cursor in visited || visited.size >= 100 -> completion(false)
                else -> loadParticipants(current, cursor, visited + cursor, ids, completion)
            }
        }
        public override fun onFailure(code: Int, desc: String) = dispatch { if (isCurrentSession(current, generation)) completion(false) }
    })
}
