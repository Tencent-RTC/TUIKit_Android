package io.trtc.tuikit.chat.uikit.components.room

import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.chat.uikit.components.messageinput.data.MessageInputMenuAction
import io.trtc.tuikit.chat.uikit.components.messageinput.data.MessageInputMenuActionContext
import io.trtc.tuikit.chat.uikit.components.messagelist.config.ChatMessageListConfig

internal object ChatRoomIntegration {
    private var quickMeetingActionProvider: ((MessageInputMenuActionContext) -> MessageInputMenuAction?)? = null
    private var messageRenderConfig: ChatMessageListConfig? = null

    public fun register(
        renderConfig: ChatMessageListConfig,
        quickMeetingAction: (MessageInputMenuActionContext) -> MessageInputMenuAction?,
    ) {
        messageRenderConfig = renderConfig
        quickMeetingActionProvider = quickMeetingAction
    }

    internal fun quickMeetingAction(context: MessageInputMenuActionContext): MessageInputMenuAction? {
        val userID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
        if (!context.conversationID.startsWith("group_") || context.conversationID.length <= 6) {
            if (quickMeetingDirectPeerID(context.conversationID, userID) == null) return null
        }
        ChatRoomModule.ensureRegistered(context.androidContext)
        return quickMeetingActionProvider?.invoke(context)
    }

    internal fun defaultMessageRenderRules() = messageRenderConfig?.customRenderRules.orEmpty()
}
