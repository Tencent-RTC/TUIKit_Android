package com.trtc.uikit.roomkit.core

import android.content.Context
import com.trtc.uikit.roomkit.core.impl.RoomKitManagerImpl
import kotlinx.coroutines.flow.SharedFlow

data class RoomKitCredentials(
    val sdkAppID: Int,
    val userID: String,
    val userSig: String,
    val userName: String? = null,
    val avatarUrl: String? = null,
)

data class RoomKitCreateOptions(
    val password: String? = null,
    val roomName: String? = null,
    val autoOpenMicrophone: Boolean = false,
    val autoOpenCamera: Boolean = false,
    val isAllMicrophoneDisabled: Boolean = false,
    val isAllCameraDisabled: Boolean = false,
    val isAllScreenShareDisabled: Boolean = false,
    val isAllMessageDisabled: Boolean = false,
)

data class RoomKitJoinOptions(
    val password: String? = null,
    val autoOpenMicrophone: Boolean = false,
    val autoOpenCamera: Boolean = false,
)

data class RoomKitScheduleOptions(
    val defaultRoomName: String? = null,
)

enum class RoomKitExitReason(val value: String) {
    ROOM_LEAVE("roomLeave"),
    ROOM_DISMISS("roomDismiss"),
    KICKED_OUT("kickedOut"),
    KICKED_OFFLINE("kickedOffline"),
    USER_SIG_EXPIRED("userSigExpired"),
}

data class RoomKitExitedPayload(
    val roomID: String,
    val reason: RoomKitExitReason,
)

sealed class RoomKitEvent {
    data class OnRoomExited(val payload: RoomKitExitedPayload) : RoomKitEvent()
}

enum class RoomKitInterceptorAction(val value: String) {
    START_SCREEN_SHARE("startScreenShare"),
}

typealias RoomKitInterceptorHandler = suspend () -> Boolean

enum class RoomKitTheme(val value: String) {
    AUTO("auto"),
    LIGHT("light"),
    DARK("dark"),
}

data class RoomKitContact(
    val userID: String,
    val userName: String? = null,
    val avatarUrl: String? = null,
)

sealed class RoomKitShareLink {
    data class Url(val value: String) : RoomKitShareLink()

    class Builder(val build: (roomID: String) -> String) : RoomKitShareLink()
}

enum class RoomKitLanguage(val value: String) {
    ZH_CN("zh-CN"),
    EN_US("en-US"),
}

data class RoomKitUIConfig(
    val theme: RoomKitTheme? = null,
    val language: RoomKitLanguage? = null,
    val shareLink: RoomKitShareLink? = null,
)

@Suppress("UNUSED_PARAMETER")
open class RoomKitManager internal constructor() {

    open suspend fun createAndJoin(roomID: String, options: RoomKitCreateOptions): Unit =
        throw NotImplementedError(NOT_IMPLEMENTED)

    open suspend fun join(roomID: String, options: RoomKitJoinOptions): Unit =
        throw NotImplementedError(NOT_IMPLEMENTED)

    open suspend fun schedule(roomID: String, options: RoomKitScheduleOptions = RoomKitScheduleOptions()): Unit =
        throw NotImplementedError(NOT_IMPLEMENTED)

    open suspend fun leave(): Unit = throw NotImplementedError(NOT_IMPLEMENTED)

    open suspend fun end(): Unit = throw NotImplementedError(NOT_IMPLEMENTED)

    open fun setUIConfig(options: RoomKitUIConfig) {
        throw NotImplementedError(NOT_IMPLEMENTED)
    }

    open fun setContactList(contactList: List<RoomKitContact>) {
        throw NotImplementedError(NOT_IMPLEMENTED)
    }

    open val roomEventPublisher: SharedFlow<RoomKitEvent>
        get() = throw NotImplementedError(NOT_IMPLEMENTED)

    open fun onWill(action: RoomKitInterceptorAction, handler: RoomKitInterceptorHandler): () -> Unit =
        throw NotImplementedError(NOT_IMPLEMENTED)

    companion object {
        private const val NOT_IMPLEMENTED = "RoomKit API is not implemented"

        @JvmStatic
        fun getInstance(context: Context, credentials: RoomKitCredentials): RoomKitManager =
            RoomKitManagerImpl.getInstance(context, credentials)

        @JvmStatic
        fun destroyInstance(): Unit = RoomKitManagerImpl.destroyInstance()
    }
}
