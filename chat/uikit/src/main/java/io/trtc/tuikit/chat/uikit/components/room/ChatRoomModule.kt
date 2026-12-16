package io.trtc.tuikit.chat.uikit.components.room

import android.app.Application
import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.ViewTreeObserver
import io.trtc.tuikit.atomicxcore.impl.common.ContextProvider
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.messageinput.data.MessageInputMenuAction
import io.trtc.tuikit.chat.uikit.components.messagelist.config.ChatMessageListConfig

public object ChatRoomModule {
    private var installed = false

    internal fun ensureRegistered(context: Context) {
        val application = context.applicationContext as? Application ?: return
        ChatMeetingCoordinator.dispatch { register(application) }
    }

    private fun register(application: Application) {
        if (installed) return
        installed = true
        ChatMeetingCoordinator.register(application)
        val renderConfig = ChatMessageListConfig()
            .setCustomMessageRenderer(ChatMeetingMessage.INVITATION_ID, ChatMeetingCardRenderer())
            .setCustomMessageCellRenderer(ChatMeetingMessage.ENDED_ID, ChatMeetingEndedRenderer())
        ChatRoomIntegration.register(renderConfig) { context ->
            val activity = ChatMeetingCoordinator.getActivity(context.androidContext)
            if (activity == null || !ChatRoomEventPublisher.hasSubscriber()) null else MessageInputMenuAction(
                ID = "demo.quickMeeting",
                title = activity.getString(R.string.demo_meeting_quick_start),
                iconResID = R.drawable.demo_meeting_bolt,
                onClick = {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        ChatMeetingStartSheet.show(activity) {
                            ChatMeetingCoordinator.start(context.conversationID, activity)
                        }
                    }
                },
            )
        }
    }

    public fun handleNotificationClick(ext: String, targetUserID: String = ""): Boolean {
        if (!ChatRoomEventPublisher.hasSubscriber()) return false
        val invitation = ChatMeetingPushInvitation.decode(ext) ?: return false
        val application = ContextProvider.getApplicationContext()?.applicationContext as? Application ?: return false
        ChatMeetingCoordinator.dispatch {
            register(application)
            ChatMeetingCoordinator.openPushInvitation(invitation, targetUserID)
        }
        return true
    }

    public fun resetAccount() {
        if (installed) ChatMeetingCoordinator.dispatch { ChatMeetingCoordinator.resetAccount() }
    }

    public fun prepareForLogout(completion: (Boolean) -> Unit) {
        if (installed) ChatMeetingCoordinator.prepareForLogout(completion) else completion(true)
    }
}

internal fun View.isVisibleChatPage(bounds: Rect = Rect()): Boolean =
    isAttachedToWindow && isShown && windowVisibility == View.VISIBLE && getGlobalVisibleRect(bounds)

internal class ChatRoomPageVisibility(private val page: View) : ViewTreeObserver.OnPreDrawListener {
    private val visibleBounds = Rect()
    private var observer: ViewTreeObserver? = null
    private var wasVisible: Boolean? = null
    private val notifyCoordinator = Runnable { ChatMeetingCoordinator.onChatPageVisibilityChanged(page) }

    internal fun onAttached() {
        if (!page.isAttachedToWindow || observer != null) return
        page.viewTreeObserver.let {
            observer = it
            it.addOnPreDrawListener(this)
        }
        onPageChanged()
    }

    internal fun onDetached() {
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
        observer = null
        wasVisible = null
        onPageChanged()
    }

    internal fun onWindowFocused() {
        if (observer != null) onPageChanged()
    }

    private fun onPageChanged() {
        ChatMeetingCoordinator.mainHandler.removeCallbacks(notifyCoordinator)
        ChatMeetingCoordinator.mainHandler.post(notifyCoordinator)
    }

    override fun onPreDraw(): Boolean {
        val visible = page.isVisibleChatPage(visibleBounds)
        if (wasVisible != visible) {
            wasVisible = visible
            onPageChanged()
        }
        return true
    }
}
