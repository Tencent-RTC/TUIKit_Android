package com.trtc.uikit.livekit.voicelounge.living.barrage

import com.tencent.imsdk.v2.V2TIMManager
import com.tencent.imsdk.v2.V2TIMUserFullInfo
import com.tencent.imsdk.v2.V2TIMValueCallback
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeMain
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeRole
import com.trtc.uikit.livekit.voicelounge.vlString
import io.trtc.tuikit.atomicxcore.api.barrage.Barrage
import io.trtc.tuikit.atomicxcore.api.barrage.BarrageStore
import io.trtc.tuikit.atomicxcore.api.barrage.BarrageType
import io.trtc.tuikit.atomicxcore.api.live.LiveUserInfo
import io.trtc.tuikit.atomicxcore.api.live.VoiceLounge
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal class VoiceLoungeNoticeStore {
    private var liveID = ""
    private var lounge: VoiceLounge? = null
    private var role = VoiceLoungeRole.AUDIENCE
    private var isActive = false
    private val pendingNotices = mutableListOf<String>()
    private var scope: CoroutineScope? = null
    private var sequence = 0L
    private var openingTopic = ""
    private var isOpeningTopicShown = false
    private var hostProfileRequestID = 0
    private var requestedHostUserID = ""
    private var resolvedHost: LiveUserInfo? = null

    fun activate(liveID: String, role: VoiceLoungeRole, topic: String, lounge: VoiceLounge) {
        deactivate()
        if (liveID.isEmpty()) return
        this.liveID = liveID
        this.lounge = lounge
        this.role = role
        isActive = true
        append(vlString(R.string.livekit_voicelounge_notice_civility))
        append(vlString(R.string.livekit_voicelounge_notice_no_ads))
        openingTopic = topic
        if (role == VoiceLoungeRole.HOST) showOpeningTopic()
        if (pendingNotices.isEmpty()) return
        val activeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = activeScope
        activeScope.launch {
            lounge.state.currentLounge.first {
                it.liveID == liveID && it.ownerInfo.userID.isNotEmpty()
            }
            flushPending()
            resolveHostProfile()
        }
    }

    fun updateTopic(topic: String) {
        if (!isActive || isOpeningTopicShown) return
        openingTopic = topic
    }

    fun showOpeningTopic() {
        if (!isActive || isOpeningTopicShown) return
        isOpeningTopicShown = true
        if (openingTopic.isNotEmpty()) append(vlString(R.string.livekit_voicelounge_notice_topic, openingTopic))
    }

    fun deactivate() {
        isActive = false
        liveID = ""
        lounge = null
        openingTopic = ""
        isOpeningTopicShown = false
        pendingNotices.clear()
        hostProfileRequestID += 1
        requestedHostUserID = ""
        resolvedHost = null
        scope?.cancel()
        scope = null
    }

    private fun append(text: String) {
        val host = hostSender()
        if (host == null) {
            pendingNotices.add(text)
            resolveHostProfile()
            return
        }
        appendTip(text, host)
    }

    private fun flushPending() {
        if (!isActive) return
        val host = hostSender() ?: return
        val notices = pendingNotices.toList()
        pendingNotices.clear()
        notices.forEach { appendTip(it, host) }
    }

    private fun appendTip(text: String, sender: LiveUserInfo) {
        sequence += 1
        val barrage = Barrage().apply {
            this.liveID = this@VoiceLoungeNoticeStore.liveID
            this.sender = sender
            this.sequence = -this@VoiceLoungeNoticeStore.sequence
            timestampInSecond = System.currentTimeMillis() / 1000
            messageType = BarrageType.TEXT
            textContent = text
        }
        BarrageStore.create(liveID).appendLocalTip(barrage)
    }

    private fun hostSender(): LiveUserInfo? {
        if (role == VoiceLoungeRole.HOST) {
            val profile = LoginStore.shared.loginState.loginUserInfo.value ?: return null
            if (profile.userID.isEmpty()) return null
            return LiveUserInfo().apply {
                userID = profile.userID
                userName = profile.nickname.orEmpty()
                avatarURL = profile.avatarURL.orEmpty()
                level = profile.level ?: 0
            }
        }
        val info = lounge?.state?.currentLounge?.value ?: return null
        if (info.liveID != liveID || info.ownerInfo.userID.isEmpty()) return null
        return resolvedHost?.takeIf { it.userID == info.ownerInfo.userID }
    }

    private fun resolveHostProfile() {
        if (!isActive || role != VoiceLoungeRole.AUDIENCE) return
        val info = lounge?.state?.currentLounge?.value ?: return
        val owner = info.ownerInfo
        if (info.liveID != liveID || owner.userID.isEmpty() || requestedHostUserID == owner.userID) return
        requestedHostUserID = owner.userID
        val requestID = hostProfileRequestID
        V2TIMManager.getInstance()
            .getUsersInfo(listOf(owner.userID), object : V2TIMValueCallback<List<V2TIMUserFullInfo>> {
                override fun onSuccess(profiles: List<V2TIMUserFullInfo>?) {
                    val level = profiles?.firstOrNull { it.userID == owner.userID }?.level
                    VoiceLoungeMain.post { completeHostProfile(level, owner, requestID) }
                }

                override fun onError(code: Int, desc: String?) {
                    VoiceLoungeMain.post { completeHostProfile(null, owner, requestID) }
                }
            })
    }

    private fun completeHostProfile(level: Int?, owner: LiveUserInfo, requestID: Int) {
        if (!isActive || requestID != hostProfileRequestID || requestedHostUserID != owner.userID || lounge?.state?.currentLounge?.value?.ownerInfo?.userID != owner.userID) return
        resolvedHost = LiveUserInfo().apply {
            userID = owner.userID
            userName = owner.userName
            avatarURL = owner.avatarURL
            this.level = level?.coerceAtLeast(0) ?: owner.level
        }
        flushPending()
    }
}
