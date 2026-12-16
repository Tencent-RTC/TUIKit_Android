package io.trtc.tuikit.chat.uikit.components.room

import io.trtc.tuikit.atomicxcore.api.ListResultCompletionHandler
import io.trtc.tuikit.atomicxcore.api.room.RoomCall
import io.trtc.tuikit.atomicxcore.api.room.RoomCallStatus
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

private const val MAX_PENDING_CALL_PAGES = 10

internal enum class PendingMeetingInvitationResult { VALID, NOT_FOUND, QUERY_FAILED, INTERRUPTED }

internal data class PendingMeetingCallPage internal constructor(
    internal val calls: List<RoomCall>,
    internal val nextCursor: String,
)

internal suspend fun findPendingMeetingInvitation(
    userID: String,
    canContinue: () -> Boolean,
    fetchPage: suspend (String?) -> PendingMeetingCallPage?,
): PendingMeetingInvitationResult {
    if (userID.isEmpty()) return PendingMeetingInvitationResult.NOT_FOUND
    val seenCursors = mutableSetOf<String>()
    var cursor: String? = null
    repeat(MAX_PENDING_CALL_PAGES) {
        if (!canContinue()) return PendingMeetingInvitationResult.INTERRUPTED
        val page = fetchPage(cursor)
        if (!canContinue()) return PendingMeetingInvitationResult.INTERRUPTED
        if (page == null) return PendingMeetingInvitationResult.QUERY_FAILED
        if (page.calls.any { it.callee.userID == userID && it.status == RoomCallStatus.CALLING }) {
            return PendingMeetingInvitationResult.VALID
        }
        val next = page.nextCursor
        if (next.isEmpty()) return PendingMeetingInvitationResult.NOT_FOUND
        if (!seenCursors.add(next)) return PendingMeetingInvitationResult.QUERY_FAILED
        cursor = next
    }
    return PendingMeetingInvitationResult.QUERY_FAILED
}

internal suspend fun RoomStore.fetchPendingMeetingCalls(roomID: String, cursor: String?): PendingMeetingCallPage? =
    suspendCancellableCoroutine { continuation ->
        getPendingCalls(roomID, cursor, object : ListResultCompletionHandler<RoomCall> {
            override fun onSuccess(result: List<RoomCall>, cursor: String) {
                if (continuation.isActive) continuation.resume(PendingMeetingCallPage(result, cursor))
            }

            override fun onFailure(code: Int, desc: String) {
                if (continuation.isActive) continuation.resume(null)
            }
        })
    }
