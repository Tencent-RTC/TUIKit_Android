package com.trtc.uikit.livekit.common.barrage

import android.content.Context
import androidx.annotation.StringRes
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.log.LiveKitLog
import com.trtc.uikit.livekit.common.gift.LiveGiftBarrage
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.barrage.Barrage
import io.trtc.tuikit.atomicxcore.api.barrage.BarrageStore
import io.trtc.tuikit.atomicxcore.api.live.LiveAudienceStore
import io.trtc.tuikit.atomicxcore.api.live.Role
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.UUID

internal class BarrageUIStore(private val context: Context) {
    companion object {
        @StringRes
        fun sendErrorResource(code: Int): Int = when (code) {
            10017, -2381 -> R.string.livekit_comment_muted
            -2380 -> R.string.livekit_comment_all_muted
            10023, 10006, 7008, 9506, -2 -> R.string.livekit_comment_too_frequent
            7015, 80001 -> R.string.livekit_comment_content_rejected
            8001, 80002 -> R.string.livekit_comment_too_long
            6014, 6206, -1002 -> R.string.livekit_comment_login_expired
            6208 -> R.string.livekit_comment_login_elsewhere
            -2101 -> R.string.livekit_comment_not_joined
            10010 -> R.string.livekit_comment_room_unavailable
            10007 -> R.string.livekit_comment_no_permission
            9508, 9512 -> R.string.livekit_comment_network_error
            9510, in 9518..9521, in 9523..9525 -> R.string.livekit_comment_timeout
            10016 -> R.string.livekit_comment_send_rejected
            else -> R.string.livekit_comment_send_failed
        }
    }

    data class Comment(
        val id: String,
        val senderName: String,
        val text: String,
        val level: Int,
        val role: Role = Role.GENERAL_USER,
        val gift: LiveGiftBarrage? = null,
        val timestamp: Double,
    )

    data class State(val liveID: String = "", val comments: List<Comment> = emptyList())

    private val logger = LiveKitLog.getComponentLogger("BarrageUIStore")
    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()
    private val mutableSendErrors = MutableSharedFlow<Int>()
    val sendErrors = mutableSendErrors.asSharedFlow()
    private var scope: CoroutineScope? = null
    private var sessionID = UUID.randomUUID()
    private val pendingSends = mutableSetOf<UUID>()
    private var barrageStore: BarrageStore? = null
    private var audienceStore: LiveAudienceStore? = null
    private var hostUserID = ""
    private var adminUserIDs: Set<String> = emptySet()
    private var barrages: List<Barrage> = emptyList()
    private var textComments: List<Comment> = emptyList()
    private var giftComments: List<Comment> = emptyList()

    /**
     * 可选：按到达顺序排序。礼物弹幕取连击首次收到时间，文本弹幕在其整秒内按本地首次出现时间细化
     * （SDK 时间戳只有整秒）。语聊房开启，保证「先送的礼物在前、后到的本地提示在后」；直播端不设置，行为不变。
     */
    var ordersByArrival = false
    private val textArrivals = mutableMapOf<String, Double>()

    fun activate(liveID: String, hostUserID: String) {
        if (liveID.isEmpty()) {
            deactivate()
            return
        }
        if (state.value.liveID == liveID && this.hostUserID == hostUserID && barrageStore != null) return
        deactivate()
        this.hostUserID = hostUserID
        mutableState.value = State(liveID)
        val currentSession = sessionID
        val store = BarrageStore.create(liveID)
        barrageStore = store
        val currentScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = currentScope
        currentScope.launch {
            store.barrageState.messageList.collectLatest { messages ->
                if (sessionID != currentSession) return@collectLatest
                barrages = messages.takeLast(100)
                rebuildTextComments()
            }
        }
        subscribeAdministrators(liveID, currentScope, currentSession)
    }

    private fun subscribeAdministrators(liveID: String, currentScope: CoroutineScope, session: UUID) {
        val store = LiveAudienceStore.create(liveID)
        audienceStore = store
        currentScope.launch {
            store.liveAudienceState.adminList.collectLatest { admins ->
                if (sessionID != session) return@collectLatest
                val adminIDs = admins.map { it.userID }.filter { it.isNotEmpty() }.toSet()
                if (adminIDs == adminUserIDs) return@collectLatest
                adminUserIDs = adminIDs
                rebuildTextComments()
            }
        }
        store.fetchAudienceList(null)
    }

    fun deactivate() {
        sessionID = UUID.randomUUID()
        pendingSends.clear()
        scope?.cancel()
        scope = null
        barrageStore = null
        audienceStore = null
        hostUserID = ""
        adminUserIDs = emptySet()
        barrages = emptyList()
        textComments = emptyList()
        giftComments = emptyList()
        textArrivals.clear()
        mutableState.value = State()
    }

    fun sendComment(text: String) {
        val value = text.trim()
        if (value.isEmpty()) return
        val store = barrageStore ?: return
        val currentScope = scope ?: return
        if (isSelfMessageBanned()) {
            currentScope.launch { mutableSendErrors.emit(sendErrorResource(10017)) }
            return
        }
        val currentSession = sessionID
        val requestID = UUID.randomUUID()
        val liveID = state.value.liveID
        pendingSends.add(requestID)
        store.sendTextMessage(value, null, object : CompletionHandler {
            override fun onSuccess() {
                currentScope.launch {
                    if (sessionID == currentSession) pendingSends.remove(requestID)
                }
            }

            override fun onFailure(code: Int, desc: String) {
                currentScope.launch {
                    if (sessionID != currentSession || !pendingSends.remove(requestID)) return@launch
                    logger.error("sendComment failed, liveID:$liveID, code:$code, desc:$desc")
                    mutableSendErrors.emit(sendErrorResource(code))
                }
            }
        })
    }

    fun isSelfMessageBanned(): Boolean {
        val liveID = state.value.liveID
        val userID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
        if (liveID.isEmpty() || userID.isEmpty()) return false
        return LiveAudienceStore.create(
            liveID
        ).liveAudienceState.messageBannedUserList.value.any { it.userID == userID }
    }

    fun appendGiftComment(gift: LiveGiftBarrage) {
        if (state.value.liveID.isEmpty() || giftComments.any { it.id == "gift-${gift.id}" }) return
        giftComments = (giftComments + Comment(
            id = "gift-${gift.id}",
            senderName = gift.senderName.ifEmpty { gift.senderID }
                .ifEmpty { context.getString(R.string.livekit_common_viewer) },
            text = "",
            level = gift.senderLevel,
            role = getRole(gift.senderID),
            gift = gift,
            timestamp = if (ordersByArrival) gift.receivedAt else System.currentTimeMillis() / 1_000.0,
        )).takeLast(100)
        rebuildComments()
    }

    private fun getRole(senderID: String): Role = when {
        hostUserID.isNotEmpty() && senderID == hostUserID -> Role.OWNER
        senderID in adminUserIDs -> Role.ADMIN
        else -> Role.GENERAL_USER
    }

    private fun rebuildTextComments() {
        val now = System.currentTimeMillis() / 1_000.0
        textComments = barrages.map { barrage ->
            val id = "${barrage.sequence}-${barrage.timestampInSecond}"
            val seconds = barrage.timestampInSecond.toDouble()
            Comment(
                id = id,
                senderName = barrage.sender.userName.ifEmpty { barrage.sender.userID }
                    .ifEmpty { context.getString(R.string.livekit_common_viewer) },
                text = barrage.textContent,
                level = barrage.sender.level,
                role = getRole(barrage.sender.userID),
                timestamp = if (ordersByArrival) {
                    textArrivals.getOrPut(id) { now.coerceIn(seconds, seconds + 0.999) }
                } else {
                    seconds
                },
            )
        }
        if (ordersByArrival) textArrivals.keys.retainAll(textComments.map { it.id }.toSet())
        giftComments = giftComments.map { comment ->
            comment.copy(role = getRole(comment.gift?.senderID.orEmpty()))
        }
        rebuildComments()
    }

    private fun rebuildComments() {
        mutableState.value = state.value.copy(
            comments = (textComments + giftComments).sortedWith(compareBy({ it.timestamp }, { it.id })).takeLast(100),
        )
    }
}
