package io.trtc.tuikit.chat.demo

import android.app.Activity
import android.view.View
import androidx.core.content.ContextCompat
import com.trtc.uikit.roomkit.R as RoomResources
import com.trtc.uikit.roomkit.inroom.views.MeetingView
import io.trtc.tuikit.atomicx.common.util.NotifyParams
import io.trtc.tuikit.atomicx.common.util.TUIEventBus
import io.trtc.tuikit.atomicx.common.util.TUIObserver
import io.trtc.tuikit.atomicxcore.api.device.AudioRoute
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.room.CreateRoomOptions
import io.trtc.tuikit.chat.uikit.components.room.ChatRoomEventPublisher

internal object ChatRoomEventSubscriber {
    private var subscribed = false
    private val observer = object : TUIObserver() {
        public override fun onNotify(event: String, key: String?, params: NotifyParams?) {
            if (params != null) onOpenMeeting(params)
        }
    }

    private fun onOpenMeeting(params: NotifyParams) {
        val data = params.data ?: return
        val reply = params.callback ?: return
        val host = data[ChatRoomEventPublisher.HOST_KEY] as? Activity ?: return
        val roomID = (data[ChatRoomEventPublisher.ROOM_ID_KEY] as? String)?.takeIf { it.isNotEmpty() } ?: return
        val title = data[ChatRoomEventPublisher.TITLE_KEY] as? String ?: ""
        val restoring = data[ChatRoomEventPublisher.RESTORING_KEY] == true
        val roomBehavior = when (data[ChatRoomEventPublisher.BEHAVIOR_KEY]) {
            "createAndJoin" -> MeetingView.RoomBehavior.CreateAndJoinRoom(CreateRoomOptions(roomName = title))
            "join", "attachToJoinedRoom" -> MeetingView.RoomBehavior.Join
            else -> return
        }
        val createView: () -> View = { MeetingView(host) }
        val initialize: (View) -> Unit = { initializeMeeting(it as MeetingView, roomID, roomBehavior, restoring) }
        reply(mapOf(
            ChatRoomEventPublisher.BACKGROUND_COLOR_KEY to ContextCompat.getColor(host, RoomResources.color.roomkit_bg_surface),
            ChatRoomEventPublisher.CREATE_VIEW_KEY to createView,
            ChatRoomEventPublisher.INITIALIZE_VIEW_KEY to initialize,
        ))
    }

    internal fun ensureSubscribed() {
        if (subscribed) return
        TUIEventBus.shared.subscribe(ChatRoomEventPublisher.OPEN_MEETING_EVENT, null, observer)
        subscribed = true
    }

    @Suppress("DEPRECATION")
    private fun initializeMeeting(meeting: MeetingView, roomID: String, behavior: MeetingView.RoomBehavior, restoring: Boolean) {
        val useSpeaker = !restoring || DeviceStore.shared().deviceState.currentAudioRoute.value == AudioRoute.SPEAKERPHONE
        meeting.init(roomID, behavior, MeetingView.ConnectConfig(
            autoEnableMicrophone = !restoring, autoEnableCamera = false, autoEnableSpeaker = useSpeaker,
        ))
    }
}
