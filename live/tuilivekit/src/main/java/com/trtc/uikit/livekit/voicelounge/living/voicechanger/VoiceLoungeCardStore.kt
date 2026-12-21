package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import com.trtc.uikit.livekit.common.log.LiveKitLog
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeMain
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeCallbackList
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeConfig
import io.trtc.tuikit.atomicxcore.api.gift.Gift
import io.trtc.tuikit.atomicxcore.api.gift.GiftListener
import io.trtc.tuikit.atomicxcore.api.gift.GiftStore
import io.trtc.tuikit.atomicxcore.api.live.LiveUserInfo
import io.trtc.tuikit.atomicxcore.api.live.VoiceLounge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 语聊房魔音卡：收礼解析、排队和本端倒计时。
 *
 * - 主播与观众各自监听送给主播的礼物，按同一规则排队：同卡累加时长，异卡排队，
 *   因此送出特效、弹幕与「排第几位」在各端一致；只有主播端据此真正切换 AI 变声；
 * - 秒数由一只主线程计时器推进，浮窗、头像外圈都读同一份 [snapshot]。
 */
internal class VoiceLoungeCardStore {
    /**
     * 卡片事件。
     * - [sender] 非空表示刚收到的礼物（需要播送出 / 排队特效和弹幕），为空表示队列自动接上下一张；
     * - [queued] 为真表示这张卡排在队尾尚未生效，[position] 为排队位次（从 1 起），[waitSeconds] 为预计等待秒数。
     */
    data class Event(
        val card: VoiceChangerCardQueue.Card,
        val queued: Boolean,
        val sender: LiveUserInfo?,
        val position: Int = 0,
        val waitSeconds: Int = 0,
    )

    var onCardEvent: ((Event) -> Unit)? = null

    /** 最后一张卡播完：[last] 为刚结束的那张，宿主据此恢复原声并发结束弹幕。 */
    var onAllCardsEnded: ((last: VoiceChangerCardQueue.Card) -> Unit)? = null

    /** 每秒推进，宿主据此刷新浮窗进度与倒计时。 */
    val changes = VoiceLoungeCallbackList()

    private var hostUserID = ""
    private var store: GiftStore? = null
    private var timer: Runnable? = null
    private val queue = VoiceChangerCardQueue()
    private val logger = LiveKitLog.getVoiceRoomLogger("VoiceLoungeCardStore")
    private var liveID = ""
    private var lounge: VoiceLounge? = null
    private var isHost = false
    var areCardEffectsDisabled = false
        private set
    private var isCardEffectsReady = false
    private var giftListener: GiftListener? = null
    private var roomMetadataObserver: Job? = null
    private var cardEffectsTimeout: Runnable? = null
    private var pendingCardEffectsDisabled: Boolean? = null
    private var onPauseConfirmed: (() -> Unit)? = null
    private var pendingQueueDeadline: Long? = null
    private var remoteQueueDeadline = 0L
    val isUpdatingCardEffects: Boolean get() = cardEffectsTimeout != null

    sealed interface SendBlock {
        data object Paused : SendBlock
        data object Syncing : SendBlock
        data class Waiting(val seconds: Int) : SendBlock
    }

    fun sendBlock(): SendBlock? {
        val metadata = currentRoomMetadata() ?: return SendBlock.Syncing
        if (areCardEffectsDisabled) return SendBlock.Paused
        // SDK 连接成功可能先于元数据拉取；空快照不是可赠送的证据。
        if (VoiceLoungeConfig.hostNameMetaKey !in metadata && QUEUE_DEADLINE_KEY !in metadata) {
            return SendBlock.Syncing
        }
        val invalidDeadline = metadata[QUEUE_DEADLINE_KEY]?.let { (it.toLongOrNull() ?: -1L) < 0L } == true
        val delta = (remoteQueueDeadline - System.currentTimeMillis().coerceAtLeast(0L)).coerceAtLeast(0L)
        val remoteWait = (delta / 1_000 + if (delta % 1_000 > 0) 1 else 0).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val wait = maxOf(snapshot.sendWaitSeconds, remoteWait)
        return when {
            wait > 0 -> SendBlock.Waiting(wait)
            // 非零截止时间即使已经过去，也只能等主播明确清零。
            remoteQueueDeadline > 0L -> SendBlock.Syncing
            invalidDeadline -> SendBlock.Syncing
            else -> null
        }
    }

    fun setCardEffectsDisabled(disabled: Boolean, onPaused: () -> Unit, onTimeout: () -> Unit) {
        val room = lounge ?: return
        if (!isHost || isUpdatingCardEffects || currentRoomMetadata() == null) return
        if (areCardEffectsDisabled == disabled) return
        val timeout = object : Runnable {
            override fun run() {
                if (cardEffectsTimeout !== this) return
                val currentRoom = currentRoomMetadata() != null
                if (cardEffectsTimeout !== this) return
                cardEffectsTimeout = null
                pendingCardEffectsDisabled = null
                onPauseConfirmed = null
                if (currentRoom) flushQueueDeadline(room)
                changes.send()
                if (currentRoom) onTimeout()
            }
        }
        cardEffectsTimeout = timeout
        pendingCardEffectsDisabled = disabled
        onPauseConfirmed = if (disabled) onPaused else null
        VoiceLoungeMain.postDelayed(CARD_EFFECTS_TIMEOUT_MS, timeout)
        changes.send()
        room.setMetaData(mapOf(CARD_EFFECTS_KEY to if (disabled) "1" else "0"))
    }

    fun canPlayCardEffect(fullscreenEnabled: Boolean): Boolean {
        currentRoomMetadata()
        return fullscreenEnabled && isCardEffectsReady && !areCardEffectsDisabled
    }

    private fun handleRoomMetadata(roomID: String, metadata: Map<String, String>) {
        if (roomID != liveID) return
        metadata[QUEUE_DEADLINE_KEY]?.toLongOrNull()?.takeIf { it >= 0L }?.let { remoteQueueDeadline = it }
        val disabled = when (metadata[CARD_EFFECTS_KEY]) {
            "1" -> true
            "0" -> false
            null -> {
                // 新旧语聊房都在开房时发布主播名；仅队列更新不能确认首次动效设置。
                if (VoiceLoungeConfig.hostNameMetaKey in metadata) isCardEffectsReady = true
                return
            }

            else -> return
        }
        isCardEffectsReady = true
        val changed = areCardEffectsDisabled != disabled
        areCardEffectsDisabled = disabled
        val confirmed = pendingCardEffectsDisabled == disabled
        val announcePause = onPauseConfirmed.takeIf { confirmed && disabled }
        if (confirmed) {
            cardEffectsTimeout?.let(VoiceLoungeMain::cancel)
            cardEffectsTimeout = null
            pendingCardEffectsDisabled = null
            onPauseConfirmed = null
            lounge?.let(::flushQueueDeadline)
        }
        if (changed || confirmed) changes.send()
        announcePause?.invoke()
    }

    private fun currentRoomMetadata(): Map<String, String>? {
        val room = lounge?.state?.currentLounge?.value ?: return null
        if (room.liveID != liveID) return null
        val metadata = room.metaData
        handleRoomMetadata(room.liveID, metadata)
        return metadata
    }

    private fun publishQueueDeadline() {
        val room = lounge ?: return
        if (!isHost || room.state.currentLounge.value.liveID != liveID) return
        val wait = snapshot.sendWaitSeconds
        pendingQueueDeadline = if (wait > 0) System.currentTimeMillis() + wait * 1_000L else 0L
        if (!isUpdatingCardEffects) flushQueueDeadline(room)
    }

    private fun flushQueueDeadline(room: VoiceLounge) {
        val deadline = pendingQueueDeadline ?: return
        if (room.state.currentLounge.value.liveID != liveID) return
        pendingQueueDeadline = null
        room.setMetaData(mapOf(QUEUE_DEADLINE_KEY to deadline.toString()))
    }

    private fun createGiftListener() = object : GiftListener() {
        override fun onReceiveGift(liveID: String, gift: Gift, count: Int, sender: LiveUserInfo) {
            val user = giftUser(sender)
            VoiceLoungeMain.post {
                if (giftListener === this && liveID == this@VoiceLoungeCardStore.liveID && hostUserID.isEmpty()) {
                    handleGift(gift, count, user)
                }
            }
        }

        // 收礼人为空按送给主播处理，与礼物弹幕一致；知道主播时只走这一路，避免与上面重复计数。
        override fun onReceiveGiftWithReceiver(
            liveID: String,
            gift: Gift,
            count: Int,
            sender: LiveUserInfo,
            receiver: LiveUserInfo?,
        ) {
            val receiverID = receiver?.userID.orEmpty()
            val user = giftUser(sender)
            VoiceLoungeMain.post {
                if (giftListener !== this || liveID != this@VoiceLoungeCardStore.liveID || hostUserID.isEmpty() || (receiverID.isNotEmpty() && receiverID != hostUserID)) return@post
                handleGift(gift, count, user)
            }
        }
    }

    val snapshot: VoiceChangerCardQueue.Snapshot get() = queue.snapshot

    /** [hostUserID] 为空时接收全部礼物事件，拿到主播后用 [updateHostUserID] 补上。 */
    fun activate(liveID: String, hostUserID: String, lounge: VoiceLounge, isHost: Boolean) {
        deactivate()
        if (liveID.isEmpty()) return
        this.liveID = liveID
        this.hostUserID = hostUserID
        this.lounge = lounge
        this.isHost = isHost
        roomMetadataObserver = CoroutineScope(Dispatchers.Main.immediate).launch {
            lounge.state.currentLounge.collect { current ->
                if (this@VoiceLoungeCardStore.lounge === lounge && this@VoiceLoungeCardStore.liveID == liveID) {
                    handleRoomMetadata(current.liveID, current.metaData)
                }
            }
        }
        val listener = createGiftListener()
        giftListener = listener
        store = GiftStore.create(liveID).also { it.addGiftListener(listener) }
    }

    fun updateHostUserID(hostUserID: String) {
        this.hostUserID = hostUserID
    }

    fun deactivate() {
        roomMetadataObserver?.cancel()
        roomMetadataObserver = null
        cardEffectsTimeout?.let(VoiceLoungeMain::cancel)
        cardEffectsTimeout = null
        pendingCardEffectsDisabled = null
        onPauseConfirmed = null
        remoteQueueDeadline = 0L
        giftListener?.let { store?.removeGiftListener(it) }
        giftListener = null
        store = null
        lounge = null
        isHost = false
        areCardEffectsDisabled = false
        isCardEffectsReady = false
        pendingQueueDeadline = null
        liveID = ""
        hostUserID = ""
        stopTimer()
        queue.clear()
        changes.send()
    }

    private fun giftUser(sender: LiveUserInfo): LiveUserInfo = LiveUserInfo().apply {
        userID = sender.userID
        userName = sender.userName.ifEmpty { sender.userID }
        avatarURL = sender.avatarURL
        level = sender.level
    }

    private fun handleGift(gift: Gift, count: Int, sender: LiveUserInfo) {
        if (store == null) return
        val roleIdx = VoiceChangerData.cardRoleIdx(gift.name)
        if (roleIdx < 0) return
        // 档位随角色：基础音色是魔音卡，进阶 / 旗舰（会员）音色是至尊卡（交互原型 tierOf）。
        val premium = VoiceChangerData.ROLES.getOrNull(roleIdx)?.locked == true
        repeat(count.coerceIn(1, MAX_BATCH)) {
            val card = VoiceChangerCardQueue.Card(
                roleIdx = roleIdx,
                senderName = sender.userName,
                premium = premium,
                senderID = sender.userID,
                senderAvatar = sender.avatarURL,
            )
            queue.enqueue(card)
            val state = queue.snapshot
            val current = state.card
            // 同角色累加到当前卡；否则看这张卡是否立即成为当前卡。
            val queued = current == null || (current !== card && current.roleIdx != roleIdx)
            val position = if (queued) state.queued.size else 0
            val wait = if (queued) state.left + (position - 1) * VoiceChangerData.CARD_SECONDS else 0
            logger.info("card received: role=$roleIdx queued=$queued position=$position")
            onCardEvent?.invoke(Event(card, queued, sender, position, wait))
        }
        ensureTimer()
        if (snapshot.isSendLocked) publishQueueDeadline()
        changes.send()
    }

    private fun ensureTimer() {
        if (timer != null) return
        val runnable = object : Runnable {
            override fun run() {
                if (timer !== this) return
                val previous = queue.snapshot
                val ending = previous.card
                if (ending == null) {
                    stopTimer()
                    return
                }
                if (queue.tick()) {
                    if (previous.isSendLocked && snapshot.isEmpty) publishQueueDeadline()
                    onAdvanced(ending)
                }
                changes.send()
                if (timer === this && queue.snapshot.card != null) VoiceLoungeMain.postDelayed(TICK_MS, this)
            }
        }
        timer = runnable
        VoiceLoungeMain.postDelayed(TICK_MS, runnable)
    }

    private fun onAdvanced(ended: VoiceChangerCardQueue.Card) {
        val next = queue.snapshot.card
        if (next == null) {
            stopTimer()
            onAllCardsEnded?.invoke(ended)
        } else {
            onCardEvent?.invoke(Event(next, false, null))
        }
    }

    private fun stopTimer() {
        timer?.let { VoiceLoungeMain.cancel(it) }
        timer = null
    }

    private companion object {
        const val TICK_MS = 1000L
        const val CARD_EFFECTS_TIMEOUT_MS = 5000L
        const val CARD_EFFECTS_KEY = "voice_card_effects_disabled_v1"
        const val QUEUE_DEADLINE_KEY = "voice_card_queue_deadline_v1"

        /** 连送数量上限，防止异常数量把队列撑爆。 */
        const val MAX_BATCH = 99
    }
}
