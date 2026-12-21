package com.trtc.uikit.livekit.voicelounge.living.barrage

import com.tencent.imsdk.v2.V2TIMManager
import com.tencent.imsdk.v2.V2TIMUserFullInfo
import com.tencent.imsdk.v2.V2TIMValueCallback
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeConfig
import com.trtc.uikit.livekit.voicelounge.vlString
import io.trtc.tuikit.atomicxcore.api.barrage.Barrage
import io.trtc.tuikit.atomicxcore.api.barrage.BarrageStore
import io.trtc.tuikit.atomicxcore.api.barrage.BarrageType
import io.trtc.tuikit.atomicxcore.api.live.LiveUserInfo
import io.trtc.tuikit.atomicxcore.api.live.VoiceLounge
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

internal class VoiceLoungeBarrage {
    private var session: Session? = null
    private var localBarrageSequence = 0L

    private class Session(val voiceLounge: VoiceLounge, parentScope: CoroutineScope) {
        private var roomID = ""
        private val job = Job(parentScope.coroutineContext[Job])
        val scope = CoroutineScope(parentScope.coroutineContext + job)

        fun roomIDForBarrage(): String? {
            if (!job.isActive) return null
            val liveID = voiceLounge.state.currentLounge.value.liveID
            if (roomID.isEmpty()) roomID = liveID
            return roomID.takeIf { it.isNotEmpty() && (liveID.isEmpty() || liveID == it) }
        }

        fun cancel() = job.cancel()
    }

    fun activate(voiceLounge: VoiceLounge, fallbackTopic: String, scope: CoroutineScope) {
        val currentSession = Session(voiceLounge, scope)
        session = currentSession
        currentSession.scope.launch {
            val room = voiceLounge.state.currentLounge.first { info ->
                info.liveID == currentSession.roomIDForBarrage() && info.ownerInfo.userID.isNotEmpty()
            }
            val owner = room.ownerInfo
            val sender = loadHostProfileForOpeningTips(owner)
            val currentRoom = voiceLounge.state.currentLounge.value
            if (currentRoom.liveID != room.liveID || currentRoom.ownerInfo.userID != owner.userID) return@launch

            val topic =
                VoiceLoungeConfig.topicFromMeta(currentRoom.metaData) ?: currentRoom.notice.ifEmpty { fallbackTopic }
            showLocalBarrageTip(sender, vlString(R.string.livekit_voicelounge_notice_civility))
            showLocalBarrageTip(sender, vlString(R.string.livekit_voicelounge_notice_no_ads))
            if (topic.isNotEmpty()) showLocalBarrageTip(
                sender, vlString(R.string.livekit_voicelounge_notice_topic, topic)
            )
        }
    }

    fun deactivate() {
        session?.cancel()
        session = null
    }

    fun showLocalBarrageTip(sender: LiveUserInfo, text: String) {
        if (sender.userID.isEmpty() || text.isEmpty()) return
        val liveID = session?.roomIDForBarrage() ?: return
        val localSequence = -++localBarrageSequence
        val barrage = Barrage().apply {
            this.liveID = liveID
            this.sender = sender
            sequence = localSequence
            timestampInSecond = System.currentTimeMillis() / 1000
            messageType = BarrageType.TEXT
            textContent = text
        }
        BarrageStore.create(liveID).appendLocalTip(barrage)
    }

    private suspend fun loadHostProfileForOpeningTips(owner: LiveUserInfo): LiveUserInfo {
        val profile = LoginStore.shared.loginState.loginUserInfo.value
        if (profile != null && profile.userID == owner.userID) {
            return LiveUserInfo().apply {
                userID = profile.userID
                userName = profile.nickname.orEmpty()
                avatarURL = profile.avatarURL.orEmpty()
                level = profile.level ?: 0
            }
        }
        return owner.copy(level = fetchHostLevel(owner.userID) ?: owner.level)
    }

    private suspend fun fetchHostLevel(hostUserID: String): Int? = suspendCancellableCoroutine { continuation ->
        V2TIMManager.getInstance()
            .getUsersInfo(listOf(hostUserID), object : V2TIMValueCallback<List<V2TIMUserFullInfo>> {
                override fun onSuccess(profiles: List<V2TIMUserFullInfo>?) {
                    val level = profiles?.firstOrNull { it.userID == hostUserID }?.level
                    continuation.resume(level?.coerceAtLeast(0))
                }

                override fun onError(code: Int, desc: String?) {
                    continuation.resume(null)
                }
            })
    }
}
