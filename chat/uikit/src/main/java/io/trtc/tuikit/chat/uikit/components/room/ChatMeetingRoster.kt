package io.trtc.tuikit.chat.uikit.components.room

import io.trtc.tuikit.atomicxcore.api.ListResultCompletionHandler
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipant
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantStatus
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantStore
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

internal class ChatMeetingRosterSync {
    private val departedMeetings = mutableSetOf<String>()
    private val requests = mutableMapOf<String, Job>()

    internal fun reset() {
        departedMeetings.clear()
        val inFlight = requests.values.toList()
        requests.clear()
        inFlight.forEach { it.cancel() }
    }

    internal fun markLeft(meetingID: String) { departedMeetings.add(meetingID) }
    internal fun stopTrackingDeparture(meetingID: String) {
        departedMeetings.remove(meetingID)
        requests.remove(meetingID)?.cancel()
    }
    internal fun hasLeft(meetingID: String): Boolean = meetingID in departedMeetings
    internal fun isLoading(meetingID: String): Boolean = requests[meetingID]?.isActive == true
    internal fun track(meetingID: String, job: Job) { requests[meetingID] = job }
    internal fun untrack(meetingID: String, job: Job?) {
        if (requests[meetingID] === job) requests.remove(meetingID)
    }
}

internal fun selectOutsideMeetingRoster(
    previous: List<ChatMeetingPerson>, incoming: List<ChatMeetingPerson>, count: Int, departedUserID: String?,
    complete: Boolean,
): List<ChatMeetingPerson> {
    val retained = previous.filterNot { it.id == departedUserID }
    val byID = retained.associateBy { it.id }
    val fresh = ChatMeetingPerson.ordered(incoming.filterNot { it.id == departedUserID }.map { person ->
        val previousPerson = byID[person.id]
        person.copy(name = person.name.ifBlank { previousPerson?.name.orEmpty() },
            avatar = person.avatar.ifBlank { previousPerson?.avatar.orEmpty() })
    }, retained)
    return if (!complete && fresh.size < count && fresh.size < retained.size) retained else fresh
}

internal fun ChatMeetingCoordinator.applyRosterAfterLeaving(message: ChatMeetingMessage) {
    rosterSync.markLeft(message.meetingID)
    val localID = LoginStore.shared.loginState.loginUserInfo.value?.userID
    val current = snapshot(message)
    val cached = groupStateSync.lastReceivedState(message.meetingID)?.takeIf { !it.ended && it.roomID == message.roomID }
    val retained = current.participants.filterNot { it.id == localID }
    val participants = cached?.takeIf { it.rosterParticipants.count { person -> person.id != localID } > retained.size }
        ?.let { selectOutsideMeetingRoster(retained, it.rosterParticipants, it.participantCount, localID, complete = false) }
        ?: retained
    snapshots[message.meetingID] = current.copy(participants = participants)
}

internal fun ChatMeetingCoordinator.refreshOutsideMeetingRoster(message: ChatMeetingMessage, generation: Long, count: Int) {
    val id = message.meetingID
    if (count <= 0 || !canApplyOutsideRoster(message, generation) || rosterSync.isLoading(id)) return
    val job = coordinatorScope.launch(start = CoroutineStart.LAZY) {
        try {
            val store = RoomParticipantStore.create(message.roomID)
            val localID = LoginStore.shared.loginState.loginUserInfo.value?.userID
            val participants = withTimeoutOrNull(ChatMeetingCoordinator.ROOM_QUERY_TIMEOUT_MS) {
                readMeetingRoster(count, localID) { cursor -> store.fetchRosterPage(cursor) }
            } ?: return@launch
            if (!canApplyOutsideRoster(message, generation)) return@launch
            val value = snapshot(message)
            val expected = value.participantCount?.takeIf { it > 0 } ?: count
            val displayed = selectOutsideMeetingRoster(value.participants, participants, expected, localID,
                complete = participants.size >= expected)
            if (displayed != value.participants) {
                snapshots[id] = value.copy(participants = displayed)
                notifyMeetingChanged()
            }
        } finally {
            rosterSync.untrack(id, coroutineContext[Job])
        }
    }
    rosterSync.track(id, job)
    job.start()
}

private fun ChatMeetingCoordinator.canApplyOutsideRoster(message: ChatMeetingMessage, generation: Long): Boolean =
    generation == accountGeneration && rosterSync.hasLeft(message.meetingID) && message.meetingID !in ended &&
        session?.message?.roomID != message.roomID && RoomStore.shared().state.currentRoom.value?.roomID != message.roomID

internal data class MeetingRosterPage(internal val people: List<ChatMeetingPerson>, internal val cursor: String)

internal suspend fun readMeetingRoster(
    count: Int, departedUserID: String?, fetchPage: suspend (String?) -> MeetingRosterPage?,
): List<ChatMeetingPerson>? {
    val people = linkedMapOf<String, ChatMeetingPerson>()
    val cursors = mutableSetOf<String>()
    var cursor: String? = null
    repeat(10) {
        val page = fetchPage(cursor) ?: return null
        page.people.filter { it.id.isNotEmpty() && it.id != departedUserID }.forEach { people[it.id] = it }
        if (page.cursor.isEmpty() || people.size >= count) return people.values.toList()
        if (!cursors.add(page.cursor)) return null
        cursor = page.cursor
    }
    return null
}

private suspend fun RoomParticipantStore.fetchRosterPage(cursor: String?): MeetingRosterPage? =
    suspendCancellableCoroutine { continuation ->
        getParticipantList(cursor, object : ListResultCompletionHandler<RoomParticipant> {
            override fun onSuccess(result: List<RoomParticipant>, cursor: String) {
                val people = result.filter { it.roomStatus == RoomParticipantStatus.IN_ROOM }
                    .map { ChatMeetingPerson(it.userID, it.userName, it.avatarURL) }
                if (continuation.isActive) continuation.resume(MeetingRosterPage(people, cursor))
            }
            override fun onFailure(code: Int, desc: String) {
                if (continuation.isActive) continuation.resume(null)
            }
        })
    }
