package com.trtc.uikit.roomkit.base.util

import io.trtc.tuikit.atomicxcore.api.room.GetRoomInfoCompletionHandler
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomStore

private const val ROOM_ID_ATTEMPTS = 5

fun generateRoomID(remainingAttempts: Int = ROOM_ID_ATTEMPTS, onReady: (String) -> Unit) {
    val roomID = (100_000..999_999).random().toString()
    RoomStore.shared().getRoomInfo(roomID, object : GetRoomInfoCompletionHandler {
        override fun onSuccess(roomInfo: RoomInfo) {
            if (remainingAttempts > 0) generateRoomID(remainingAttempts - 1, onReady) else onReady(roomID)
        }

        override fun onFailure(code: Int, desc: String) {
            onReady(roomID)
        }
    })
}
