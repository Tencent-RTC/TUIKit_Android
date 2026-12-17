package com.trtc.uikit.roomkit.core.impl

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.core.RoomKitContact
import com.trtc.uikit.roomkit.core.RoomKitCreateOptions
import com.trtc.uikit.roomkit.core.RoomKitCredentials
import com.trtc.uikit.roomkit.core.RoomKitEvent
import com.trtc.uikit.roomkit.core.RoomKitExitReason
import com.trtc.uikit.roomkit.core.RoomKitExitedPayload
import com.trtc.uikit.roomkit.core.RoomKitInterceptorAction
import com.trtc.uikit.roomkit.core.RoomKitInterceptorHandler
import com.trtc.uikit.roomkit.core.RoomKitJoinOptions
import com.trtc.uikit.roomkit.core.RoomKitManager
import com.trtc.uikit.roomkit.core.RoomKitScheduleOptions
import com.trtc.uikit.roomkit.core.RoomKitShareLink
import com.trtc.uikit.roomkit.core.RoomKitUIConfig
import com.trtc.uikit.roomkit.inroom.views.MeetingActivity
import com.trtc.uikit.roomkit.preroom.schedule.RoomScheduleActivity
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.ai.AITranscriberStore
import io.trtc.tuikit.atomicxcore.api.login.LoginListener
import io.trtc.tuikit.atomicxcore.api.login.LoginStatus
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.login.UserProfile
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class RoomKitManagerImpl private constructor(
    private val appContext: Context,
    private val credentials: RoomKitCredentials,
) : RoomKitManager() {

    private val roomEventFlow = MutableSharedFlow<RoomKitEvent>(extraBufferCapacity = EVENT_BUFFER_SIZE)
    val contactList = MutableStateFlow<List<RoomKitContact>?>(null)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val interceptors = mutableMapOf<RoomKitInterceptorAction, RoomKitInterceptorHandler>()
    private var uiConfig: RoomKitUIConfig? = null
    private var meetingActivity: MeetingActivity? = null
    private var currentRoomID: String? = null
    private var isSelfInfoUpdated = false

    private val loginListener = object : LoginListener() {
        override fun onKickedOffline() {
            onLoginExit(RoomKitExitReason.KICKED_OFFLINE)
        }

        override fun onLoginExpired() {
            onLoginExit(RoomKitExitReason.USER_SIG_EXPIRED)
        }
    }

    init {
        LoginStore.shared.addLoginListener(loginListener)
    }

    override val roomEventPublisher: SharedFlow<RoomKitEvent>
        get() = roomEventFlow

    override suspend fun createAndJoin(roomID: String, options: RoomKitCreateOptions) {
        login()
        meetingActivity?.finish()
        appContext.startActivity(Intent(appContext, MeetingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(MeetingActivity.EXTRA_ROOM_ID, roomID)
            putExtra(MeetingActivity.EXTRA_ROOM_NAME, options.roomName ?: roomID)
            putExtra(MeetingActivity.EXTRA_IS_CREATE, true)
            putExtra(MeetingActivity.EXTRA_PASSWORD, options.password)
            putExtra(MeetingActivity.EXTRA_IS_ALL_MICROPHONE_DISABLED, options.isAllMicrophoneDisabled)
            putExtra(MeetingActivity.EXTRA_IS_ALL_CAMERA_DISABLED, options.isAllCameraDisabled)
            putExtra(MeetingActivity.EXTRA_IS_ALL_SCREEN_SHARE_DISABLED, options.isAllScreenShareDisabled)
            putExtra(MeetingActivity.EXTRA_IS_ALL_MESSAGE_DISABLED, options.isAllMessageDisabled)
            putExtra(MeetingActivity.EXTRA_AUTO_ENABLE_MICROPHONE, options.autoOpenMicrophone)
            putExtra(MeetingActivity.EXTRA_AUTO_ENABLE_CAMERA, options.autoOpenCamera)
        })
    }

    override suspend fun join(roomID: String, options: RoomKitJoinOptions) {
        login()
        meetingActivity?.finish()
        appContext.startActivity(Intent(appContext, MeetingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(MeetingActivity.EXTRA_ROOM_ID, roomID)
            putExtra(MeetingActivity.EXTRA_PASSWORD, options.password)
            putExtra(MeetingActivity.EXTRA_AUTO_ENABLE_MICROPHONE, options.autoOpenMicrophone)
            putExtra(MeetingActivity.EXTRA_AUTO_ENABLE_CAMERA, options.autoOpenCamera)
        })
    }

    override suspend fun schedule(roomID: String, options: RoomKitScheduleOptions) {
        login()
        appContext.startActivity(Intent(appContext, RoomScheduleActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(RoomScheduleActivity.EXTRA_ROOM_ID, roomID)
            putExtra(RoomScheduleActivity.EXTRA_DEFAULT_ROOM_NAME, options.defaultRoomName)
        })
    }

    override suspend fun leave() {
        exitRoom(RoomKitExitReason.ROOM_LEAVE, RoomStore.shared()::leaveRoom)
    }

    override suspend fun end() {
        exitRoom(RoomKitExitReason.ROOM_DISMISS, RoomStore.shared()::endRoom)
    }

    override fun setUIConfig(options: RoomKitUIConfig) {
        uiConfig = options
        mainHandler.post { applyUIConfig(options) }
    }

    override fun setContactList(contactList: List<RoomKitContact>) {
        this.contactList.value = contactList
    }

    override fun onWill(action: RoomKitInterceptorAction, handler: RoomKitInterceptorHandler): () -> Unit {
        interceptors[action] = handler
        return { interceptors.remove(action, handler) }
    }

    internal suspend fun isIntercepted(action: RoomKitInterceptorAction): Boolean =
        interceptors[action]?.let { !it() } ?: false

    internal fun attachMeeting(activity: MeetingActivity, roomID: String) {
        meetingActivity = activity
        currentRoomID = roomID
    }

    internal fun detachMeeting(activity: MeetingActivity) {
        if (meetingActivity === activity) {
            meetingActivity = null
            currentRoomID = null
        }
    }

    internal fun onMeetingExited(roomID: String, reason: RoomKitExitReason) {
        roomEventFlow.tryEmit(RoomKitEvent.OnRoomExited(RoomKitExitedPayload(roomID, reason)))
    }

    internal fun shareLinkFor(roomID: String): String? = when (val link = uiConfig?.shareLink) {
        is RoomKitShareLink.Url -> link.value
        is RoomKitShareLink.Builder -> link.build(roomID)
        null -> null
    }

    private suspend fun login() {
        val loginState = LoginStore.shared.loginState
        val isLoggedIn = loginState.loginStatus.value == LoginStatus.LOGINED &&
                loginState.loginUserInfo.value?.userID == credentials.userID
        if (isLoggedIn) {
            updateSelfInfo()
            return
        }
        suspendCancellableCoroutine { continuation ->
            LoginStore.shared.login(
                appContext, credentials.sdkAppID, credentials.userID, credentials.userSig,
                object : CompletionHandler {
                    override fun onSuccess() {
                        continuation.resume(Unit)
                    }

                    override fun onFailure(code: Int, desc: String) {
                        continuation.resumeWithException(IllegalStateException("RoomKit login failed: $code $desc"))
                    }
                }
            )
        }
        updateSelfInfo()
    }

    private suspend fun updateSelfInfo() {
        if (isSelfInfoUpdated) return
        if (credentials.userName == null && credentials.avatarUrl == null) return
        val selfInfo = LoginStore.shared.loginState.loginUserInfo.value
        val isNicknameMatched = selfInfo?.nickname == credentials.userName
        val isAvatarMatched = selfInfo?.avatarURL == credentials.avatarUrl
        if (isNicknameMatched && isAvatarMatched) {
            isSelfInfoUpdated = true
            return
        }
        val isUpdated = suspendCancellableCoroutine { continuation ->
            LoginStore.shared.setSelfInfo(
                UserProfile(
                    userID = credentials.userID,
                    nickname = credentials.userName,
                    avatarURL = credentials.avatarUrl,
                ),
                object : CompletionHandler {
                    override fun onSuccess() {
                        continuation.resume(true)
                    }

                    override fun onFailure(code: Int, desc: String) {
                        continuation.resume(false)
                    }
                },
            )
        }
        isSelfInfoUpdated = isUpdated
    }

    private suspend fun exitRoom(reason: RoomKitExitReason, exit: (CompletionHandler?) -> Unit) {
        val roomID = currentRoomID ?: return
        AITranscriberStore.create(roomID).stopTranscription()
        val isExited = suspendCancellableCoroutine<Boolean> { continuation ->
            exit(object : CompletionHandler {
                override fun onSuccess() {
                    continuation.resume(true)
                }

                override fun onFailure(code: Int, desc: String) {
                    continuation.resume(false)
                }
            })
        }
        meetingActivity?.finish()
        if (isExited) onMeetingExited(roomID, reason)
    }

    private fun onLoginExit(reason: RoomKitExitReason) {
        currentRoomID?.let {
            meetingActivity?.finish()
            onMeetingExited(it, reason)
        }
    }

    private fun applyUIConfig(options: RoomKitUIConfig) {
        options.theme?.let { RoomTheme.setMode(it) }
        val language = options.language ?: return
        if (language.value == AppCompatDelegate.getApplicationLocales().toLanguageTags()) return
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.value))
    }

    private fun release() {
        LoginStore.shared.removeLoginListener(loginListener)
        RoomStore.shared().leaveRoom(null)
        LoginStore.shared.logout()
        meetingActivity?.finish()
        meetingActivity = null
        currentRoomID = null
        interceptors.clear()
        uiConfig = null
        contactList.value = null
    }

    companion object {
        private const val EVENT_BUFFER_SIZE = 16

        @Volatile
        internal var instance: RoomKitManagerImpl? = null
            private set

        internal fun getInstance(context: Context, credentials: RoomKitCredentials): RoomKitManagerImpl {
            return instance ?: synchronized(this) {
                instance ?: RoomKitManagerImpl(context.applicationContext, credentials).also { instance = it }
            }
        }

        internal fun destroyInstance() {
            synchronized(this) {
                instance?.release()
                instance = null
            }
        }
    }
}
