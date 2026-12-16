package io.trtc.tuikit.chat.uikit.components.room

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.tencent.imsdk.v2.V2TIMAdvancedMsgListener
import com.tencent.imsdk.v2.V2TIMGroupListener
import com.tencent.imsdk.v2.V2TIMManager
import com.tencent.imsdk.v2.V2TIMMessage
import io.trtc.tuikit.atomicxcore.api.call.CallListener
import io.trtc.tuikit.atomicxcore.api.call.CallMediaType
import io.trtc.tuikit.atomicxcore.api.call.CallStore
import io.trtc.tuikit.atomicxcore.api.conversation.ConversationType
import io.trtc.tuikit.atomicxcore.api.login.LoginStatus
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.message.CustomMessagePayload
import io.trtc.tuikit.atomicxcore.api.message.MessageInfo
import io.trtc.tuikit.atomicxcore.api.message.MessageInputStore
import io.trtc.tuikit.atomicxcore.api.room.CallRejectionReason
import io.trtc.tuikit.atomicxcore.api.room.RoomCall
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomListener
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import io.trtc.tuikit.atomicxcore.api.room.RoomUser
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.AtomicCallEventPublisher
import io.trtc.tuikit.chat.uikit.components.messagelist.utils.MessageListMessageSummaryRegistry
import io.trtc.tuikit.chat.uikit.components.widgets.ChatAlertDialog
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal object ChatMeetingCoordinator {
    internal data class ChatMeetingSendFailure internal constructor(internal val code: Int, internal val description: String)

    internal class ChatMeetingSession internal constructor(
        internal var message: ChatMeetingMessage,
        internal val createsRoom: Boolean,
        internal val attachesToJoinedRoom: Boolean = false,
    ) {
        internal var joined = false
        internal var joinedAt = 0L
        internal var sending = false
        internal var announced = !createsRoom
        internal var announcementAttempted = false
        internal var directInvitationAttempted = false
        internal var invitationFailure: ChatMeetingSendFailure? = null
        internal var endedConfirmed = false
        internal var lastParticipantCount: Int? = null
        internal var lastOwnerID = ""
        internal var host: WeakReference<ChatMeetingActivity>? = null
        internal var source: WeakReference<Activity>? = null
        internal var subscriptions: CoroutineScope? = null
        internal var floating: ChatMeetingFloatingView? = null
        internal var systemOverlay: ChatMeetingOverlay? = null
        internal var floatingPosition = ChatMeetingFloatingView.Position()
        internal var backgroundMediaTypes = 0
        internal var participantIDs: Set<String> = emptySet()
        internal var callingParticipants: List<ChatMeetingPerson> = emptyList()
        internal val outgoingInvitations = mutableMapOf<String, UUID>()
        internal var inactiveParticipants: List<ChatMeetingPerson> = emptyList()
        internal val observedInRoomIDs = mutableSetOf<String>()
        internal var stopParticipantEvents: (() -> Unit)? = null
        internal var minimized = false
        internal var launching = false
        internal var releasing = false
    }

    internal lateinit var app: Application
        private set

    internal val isRegistered: Boolean get() = registered
    internal val mainHandler = Handler(Looper.getMainLooper())
    internal const val TOAST_DURATION_MS = 1_500L
    internal var meetingToast: Toast? = null
    internal val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _changes = MutableStateFlow(0L)
    internal val changes: StateFlow<Long> = _changes
    internal var accountGeneration = 0L
        private set
    internal val sessionMessage: ChatMeetingMessage? get() = session?.message
    internal val createsRoom: Boolean get() = session?.createsRoom == true
    internal val attachesToJoinedRoom: Boolean get() = session?.attachesToJoinedRoom == true

    internal class ChatMeetingLiveInvitation internal constructor(
        internal val message: ChatMeetingMessage,
        internal val room: RoomInfo,
        internal val caller: RoomUser,
        internal val accountKey: String,
        internal val expiresAt: Long,
        internal val roomOnlyWire: Boolean,
    ) {
        internal var dialog: ChatMeetingIncomingDialog? = null
    }

    internal class ChatMeetingOfflineInvitation internal constructor(
        internal val payload: ChatMeetingPushInvitation,
        internal val targetUserID: String,
        internal val expiresAt: Long,
    ) {
        internal var dialog: ChatMeetingIncomingDialog? = null
        internal var responding = false
    }

    internal const val INVITATION_TIMEOUT_SECONDS = 45
    internal var pushInvitation: ChatMeetingOfflineInvitation? = null
    internal var deferredInvitation: ChatMeetingLiveInvitation? = null
    internal var incomingInvitation: ChatMeetingLiveInvitation? = null
    internal var session: ChatMeetingSession? = null
    internal var accountKey = ""
        private set
    internal var entryRequestID: String? = null
    private var registered = false
    private var roomListenerRegistered = false
    internal val profileLookup = ChatMeetingProfileLookup()
    internal val groupStateSync = ChatMeetingGroupStateSync()
    internal val rosterSync = ChatMeetingRosterSync()
    internal var foregroundActivity: WeakReference<Activity>? = null
        private set
    internal var announcementFailureDialog: ChatAlertDialog? = null
    internal var isInvitePickerOpen = false
    internal val snapshots = mutableMapOf<String, ChatMeetingSnapshot>()
    internal val attendance = mutableMapOf<String, List<String>>()
    internal val attendanceRequests = mutableMapOf<String, Long>()
    internal val syncedAttendance = mutableSetOf<String>()
    internal val attendancePublishers = mutableMapOf<String, String>()
    internal val knownMeetings = mutableMapOf<String, ChatMeetingMessage>()
    internal val ended = mutableSetOf<String>()
    internal val publishedEndNotices = mutableSetOf<String>()
    internal val sendingStores = mutableMapOf<String, MessageInputStore>()
    internal val roomQueries = mutableMapOf<String, String>()
    internal const val ROOM_QUERY_TIMEOUT_MS = 10000L
    internal val lastRoomRefreshAt = mutableMapOf<String, Long>()
    internal const val GROUP_HEARTBEAT_INTERVAL_MS = 10000L
    internal const val PROFILE_CACHE_LIFETIME_MS = 300000L
    internal const val PROFILE_RETRY_DELAY_MS = 30000L

    private val roomListener = object : RoomListener() {
        public override fun onCallReceived(roomInfo: RoomInfo, call: RoomCall, extensionInfo: String) = dispatch {
            receiveInvitation(roomInfo, call, extensionInfo)
        }

        public override fun onCallCancelled(roomInfo: RoomInfo, call: RoomCall) = dispatch {
            dismissIncomingRoom(roomInfo.roomID, call.caller.userID)
            handleOutgoingCallFinished(roomInfo.roomID, call)
        }

        public override fun onCallAccepted(roomInfo: RoomInfo, call: RoomCall) = dispatch {
            handleOutgoingCallFinished(roomInfo.roomID, call)
        }

        public override fun onCallTimeout(roomInfo: RoomInfo, call: RoomCall) = dispatch {
            dismissIncomingRoom(roomInfo.roomID, call.caller.userID)
            handleUnansweredCall(roomInfo.roomID, call)
        }

        public override fun onCallRejected(roomInfo: RoomInfo, call: RoomCall, reason: CallRejectionReason) = dispatch {
            handleUnansweredCall(roomInfo.roomID, call)
        }

        public override fun onCallHandledByOtherDevice(roomInfo: RoomInfo, isAccepted: Boolean) = dispatch {
            dismissIncomingRoom(roomInfo.roomID)
        }

        public override fun onCallRevokedByAdmin(roomInfo: RoomInfo, call: RoomCall, operator: RoomUser) = dispatch {
            dismissIncomingRoom(roomInfo.roomID, call.caller.userID)
            handleOutgoingCallFinished(roomInfo.roomID, call)
        }

        public override fun onRoomEnded(roomInfo: RoomInfo) = dispatch {
            dismissIncomingRoom(roomInfo.roomID)
            val current = session?.takeIf { it.message.roomID == roomInfo.roomID }
            if (current != null) {
                current.endedConfirmed = true
                finishSession(current, true)
                if (current.announced && current.message.directPeerID != null) notifyEnd(current.message)
            } else {
                knownMeetings.values.firstOrNull { it.roomID == roomInfo.roomID }?.let { message ->
                    markEnded(message)
                    if (message.directPeerID != null) notifyEnd(message)
                }
            }
        }
    }

    private val callListener = object : CallListener() {
        public override fun onCallReceived(callId: String, mediaType: CallMediaType, userData: String) = dispatch {
            if (session != null || incomingInvitation != null) CallStore.shared.reject(null)
        }
    }

    private val meetingMessageListener = object : V2TIMAdvancedMsgListener() {
        public override fun onRecvNewMessage(msg: V2TIMMessage?) {
            val raw = msg ?: return
            if (!raw.groupID.isNullOrEmpty()) {
                val notice = decodeAttendanceNotice(raw) ?: return
                dispatch {
                    synchronizeAccount()
                    val message = knownMeetings[notice.meetingID] ?: return@dispatch
                    applyAttendanceNotice(notice, raw, message)
                }
                return
            }
            if (raw.status != V2TIMMessage.V2TIM_MSG_STATUS_SEND_SUCC) return
            val peerID = raw.userID.orEmpty()
            val senderID = raw.sender.orEmpty()
            val isSelf = raw.isSelf
            val localUserID = V2TIMManager.getInstance().loginUser.orEmpty()
            val payload = raw.customElem?.data?.toString(Charsets.UTF_8) ?: return
            val decoded = ChatMeetingMessage.decode(payload) ?: return
            val isEnd = decoded.businessID == ChatMeetingMessage.ENDED_ID
            val meeting = (if (isEnd) decoded.localDirectIMEndNotice(senderID, peerID, isSelf, localUserID)
                else decoded.localDirectIMInvitation(senderID, peerID, isSelf, localUserID)) ?: return
            val appID = LoginStore.shared.sdkAppID
            dispatch {
                synchronizeAccount()
                if (accountKey != "$appID:$localUserID" || hasMeetingContextConflict(meeting)) return@dispatch
                if (!isEnd) {
                    knownMeetings[meeting.meetingID] = meeting
                    return@dispatch
                }
                val known = knownMeetings[meeting.meetingID] ?: return@dispatch
                if (known.directPeerID == null || known.roomID != meeting.roomID || meeting.meetingID in ended) return@dispatch
                val current = session?.takeIf { it.message.meetingID == known.meetingID }
                if (current != null) finishSession(current, true) else markEnded(known)
            }
        }
    }

    internal fun register(application: Application) {
        if (registered) return
        registered = true
        app = application
        registerMeetingMessages()
        observeGroupAttributes()
        observeCallAndLogin()
        observeActivities(application)
    }

    private fun registerMeetingMessages() {
        V2TIMManager.getMessageManager().addAdvancedMsgListener(meetingMessageListener)
        MessageListMessageSummaryRegistry.setCustomMessageSummary(ChatMeetingMessage.INVITATION_ID,
            summaryProvider = { context -> decodeMeetingCard(context.message, context.conversationID)?.title })
        MessageListMessageSummaryRegistry.setCustomMessageSummary(ChatMeetingMessage.ENDED_ID,
            summaryProvider = { context ->
                ChatMeetingMessage.decode((context.message.messagePayload as? CustomMessagePayload)?.customData)?.let {
                    context.context.getString(R.string.demo_meeting_ended_format, it.title)
                }
            })
    }

    private fun observeGroupAttributes() {
        V2TIMManager.getInstance().addGroupListener(object : V2TIMGroupListener() {
            public override fun onGroupAttributeChanged(groupID: String?, groupAttributeMap: MutableMap<String?, String>?) {
                val generation = accountGeneration
                val states = ChatMeetingGroupState.decodeStates(groupAttributeMap?.get(ChatMeetingGroupState.ATTRIBUTE_KEY))
                dispatch {
                    if (generation != accountGeneration || accountKey.isEmpty()) return@dispatch
                    knownMeetings.values.filter { groupID(it) == groupID }.forEach { message ->
                        states[message.meetingID]?.let { applyGroupState(it, message) }
                    }
                }
            }
        })
    }

    private fun observeCallAndLogin() {
        CallStore.shared.addListener(callListener)
        AtomicCallEventPublisher.canStartCall = {
            synchronizeAccount()
            val allowed = session == null && incomingInvitation == null && entryRequestID == null &&
                (LoginStore.shared.loginState.loginStatus.value != LoginStatus.LOGINED ||
                    RoomStore.shared().state.currentRoom.value == null)
            if (!allowed) toast(R.string.demo_meeting_busy)
            allowed
        }
        coordinatorScope.launch {
            combine(LoginStore.shared.loginState.loginStatus, LoginStore.shared.loginState.loginUserInfo) { _, _ -> Unit }
                .collect {
                    synchronizeAccount()
                    if (accountKey.isNotEmpty() && !roomListenerRegistered) {
                        RoomStore.shared().addRoomListener(roomListener)
                        roomListenerRegistered = true
                    }
                    resumeIncomingInvitation()
                }
        }
    }

    private val chatPages = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val resumedActivities = WeakHashMap<Activity, Boolean>()

    internal fun onChatPageVisibilityChanged(page: View) {
        if (!registered) return
        if (page.isAttachedToWindow) chatPages.add(page) else chatPages.remove(page)
        val activity = getActivity(page.context) ?: return
        if (invitationActivity() == null) dismissInvitationDialogs(activity)
        updateForegroundChat(activity)
    }

    internal fun invitationActivity(): Activity? = foregroundActivity?.get()?.takeIf { activity ->
        isResumed(activity) && chatPages.any { getActivity(it.context) === activity && it.isVisibleChatPage() }
    }

    private fun isResumed(activity: Activity): Boolean {
        if (activity.isFinishing || activity.isDestroyed) return false
        return resumedActivities[activity] ?: (
            (activity as? LifecycleOwner)?.lifecycle?.currentState == Lifecycle.State.RESUMED || activity.hasWindowFocus()
        )
    }

    private fun updateForegroundChat(activity: Activity) {
        val hostsChat = chatPages.any { it.isAttachedToWindow && getActivity(it.context) === activity }
        if (!isResumed(activity) || (!hostsChat && activity !is ChatMeetingInviteActivity)) {
            clearForegroundChat(activity)
            return
        }
        val changed = foregroundActivity?.get() !== activity
        foregroundActivity = WeakReference(activity)
        synchronizeAccount()
        if (changed) {
            onChatActivityResumed(activity)
            session?.takeIf { it.announced && !it.joined && !it.launching && it.host?.get() == null && !it.releasing }
                ?.let { launchHost(it) }
            showAnnouncementFailure()
        }
        resumeIncomingInvitation()
    }

    private fun clearForegroundChat(activity: Activity) {
        if (foregroundActivity?.get() === activity) foregroundActivity = null
        dismissInvitationDialogs(activity)
    }

    private fun dismissInvitationDialogs(activity: Activity) {
        incomingInvitation?.takeIf { it.dialog?.host === activity }?.let {
            it.dialog?.dismiss()
            it.dialog = null
        }
        pushInvitation?.takeIf { it.dialog?.host === activity }?.let {
            it.dialog?.dismiss()
            it.dialog = null
        }
    }

    private fun observeActivities(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            public override fun onActivityResumed(activity: Activity) {
                resumedActivities[activity] = true
                isInvitePickerOpen = activity is ChatMeetingInviteActivity
                if (activity is ChatMeetingActivity) return
                updateForegroundChat(activity)
            }
            public override fun onActivityPaused(activity: Activity) {
                resumedActivities[activity] = false
                clearForegroundChat(activity)
            }
            public override fun onActivityDestroyed(activity: Activity) {
                resumedActivities.remove(activity)
                val floating = session?.floating
                if (getActivity(floating?.context) === activity) {
                    session?.floatingPosition = floating?.getPosition() ?: ChatMeetingFloatingView.Position()
                    (floating?.parent as? ViewGroup)?.removeView(floating)
                    session?.floating = null
                }
            }
            public override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            public override fun onActivityStarted(activity: Activity) = Unit
            public override fun onActivityStopped(activity: Activity) = Unit
            public override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        })
    }

    internal fun dispatch(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else mainHandler.post { action() }
    }
    internal fun notifyMeetingChanged() {
        _changes.value += 1
        updateIncomingDetails()
    }

    internal fun decodeMeetingCard(raw: MessageInfo, conversationID: String?): ChatMeetingMessage? {
        val meeting = ChatMeetingMessage.decode((raw.messagePayload as? CustomMessagePayload)?.customData)
            ?.takeIf { it.businessID == ChatMeetingMessage.INVITATION_ID } ?: return null
        if (meeting.hasGroupContext) return meeting
        if (raw.conversationType != ConversationType.C2C) return null
        val login = LoginStore.shared.loginState
        val localID = login.loginUserInfo.value?.userID.orEmpty()
        if (login.loginStatus.value != LoginStatus.LOGINED || V2TIMManager.getInstance().loginUser != localID) return null
        return meeting.localDirectIMInvitation(raw.from.userID, raw.to, raw.isSentBySelf, localID)
            ?.takeIf { conversationID.isNullOrEmpty() || it.conversationID == conversationID }
    }

    internal fun hasMeetingContextConflict(message: ChatMeetingMessage): Boolean =
        knownMeetings.values.any { message.conflictsWith(it) } ||
            session?.message?.let { message.conflictsWith(it) } == true ||
            incomingInvitation?.message?.let { message.conflictsWith(it) } == true ||
            deferredInvitation?.message?.let { message.conflictsWith(it) } == true

    internal fun groupID(message: ChatMeetingMessage) = message.conversationID.removePrefix("group_")
    internal fun isCurrentSession(current: ChatMeetingSession, generation: Long) = accountGeneration == generation && session === current

    internal fun synchronizeAccount() {
        if (!registered) return
        val login = LoginStore.shared.loginState
        val userID = login.loginUserInfo.value?.userID.orEmpty()
        val loggedIn = login.loginStatus.value == LoginStatus.LOGINED
        val next = if (loggedIn && userID.isNotEmpty()) "${LoginStore.shared.sdkAppID}:$userID" else ""
        if (!loggedIn) deferredInvitation = null
        if (next == accountKey) return
        val candidate = deferredInvitation?.takeIf { accountKey.isEmpty() && it.accountKey == next }
        val push = pushInvitation?.takeIf {
            accountKey.isEmpty() && next.isNotEmpty() && (it.targetUserID.isEmpty() || it.targetUserID == userID)
        }
        resetAccount(next)
        deferredInvitation = candidate
        pushInvitation = push
    }

    internal fun resetAccount(next: String = "") {
        accountGeneration++
        deferredInvitation = null
        accountKey = next
        entryRequestID = null
        clearIncomingInvitation()
        clearPushInvitation()
        announcementFailureDialog?.dismiss()
        announcementFailureDialog = null
        session?.let { closeSessionUI(it) }
        session = null
        groupStateSync.reset()
        rosterSync.reset()
        profileLookup.reset()
        knownMeetings.clear()
        snapshots.clear()
        attendance.clear()
        attendanceRequests.clear()
        syncedAttendance.clear()
        attendancePublishers.clear()
        roomQueries.clear()
        lastRoomRefreshAt.clear()
        publishedEndNotices.clear()
        sendingStores.clear()
        ended.clear()
        if (next.isNotEmpty()) ended.addAll(app.getSharedPreferences("demo_meeting", Context.MODE_PRIVATE).getStringSet("ended_$next", emptySet()).orEmpty())
        notifyMeetingChanged()
    }

    internal fun start(conversationID: String, activity: Activity) = startFromChat(conversationID, activity)

    internal fun openPushInvitation(payload: ChatMeetingPushInvitation, targetUserID: String) =
        openPushInvitationFromNotification(payload, targetUserID)

    internal fun prepareForLogout(completion: (Boolean) -> Unit) = prepareForLogoutIfNeeded(completion)
}
