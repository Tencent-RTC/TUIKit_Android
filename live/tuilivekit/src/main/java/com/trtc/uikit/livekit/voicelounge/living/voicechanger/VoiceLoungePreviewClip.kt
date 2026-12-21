package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.tencent.liteav.audio.TXAudioEffectManager
import com.tencent.trtc.TRTCCloud
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import java.io.File

/** 角色样音仅在 TRTC 本地播放，期间暂时将麦克风采集音量置零，防止外放回采。 */
internal object VoiceLoungePreviewClip {
    private const val DIR = "vc_preview"
    private const val DRAIN_MS = 300L
    private const val TIMEOUT_MS = 30_000L
    private val handler = Handler(Looper.getMainLooper())
    private var available: Set<String>? = null
    private var nextId = -1
    private var playback: Playback? = null
    private var captureVolume: Int? = null
    private var pendingRoomVolume: Int? = null
    private var restoreCapture: Runnable? = null

    fun setRoomCaptureVolume(volume: Int) {
        if (captureVolume != null) pendingRoomVolume = volume
        else DeviceStore.shared().setCaptureVolume(volume)
    }

    fun finishCaptureProtection() {
        val task = restoreCapture ?: return
        handler.removeCallbacks(task)
        task.run()
    }

    private fun clipPath(context: Context, roleId: String): String? {
        val files = available ?: runCatching {
            context.applicationContext.assets.list(DIR)?.toSet().orEmpty()
        }.getOrDefault(emptySet()).also { available = it }
        val name = "$roleId.wav"
        return if (name in files) "$DIR/$name" else null
    }

    fun hasClip(context: Context, roleId: String): Boolean = clipPath(context, roleId) != null

    fun play(context: Context, roleId: String, onFinish: () -> Unit): Boolean {
        val path = clipPath(context, roleId) ?: return false
        stop()
        val appContext = context.applicationContext
        val cloud = TRTCCloud.sharedInstance(appContext)
        val manager = cloud.audioEffectManager ?: return false
        val file = createClipFile(appContext, path) ?: return false
        restoreCapture?.let(handler::removeCallbacks)
        restoreCapture = null
        if (captureVolume == null) captureVolume = cloud.getAudioCaptureVolume()
        cloud.setAudioCaptureVolume(0)
        if (cloud.getAudioCaptureVolume() != 0) {
            file.delete()
            scheduleCaptureRestore(cloud)
            return false
        }
        val id = nextId--
        val timeout = Runnable { finish(id) }
        playback = Playback(id, cloud, manager, file, timeout, onFinish)
        val observer = object : TXAudioEffectManager.TXMusicPlayObserver {
            override fun onStart(id: Int, errCode: Int) {
                if (errCode != 0) onComplete(id, errCode)
            }

            override fun onPlayProgress(id: Int, currentMs: Long, totalMs: Long) = Unit

            override fun onComplete(id: Int, errCode: Int) {
                handler.post { finish(id) }
            }
        }
        val param = TXAudioEffectManager.AudioMusicParam(id, file.absolutePath).apply { publish = false }
        val started = runCatching {
            manager.setMusicObserver(id, observer)
            manager.startPlayMusic(param)
        }.getOrDefault(false)
        if (started) handler.postDelayed(timeout, TIMEOUT_MS) else stop()
        return started
    }

    fun stop() {
        val current = playback ?: return
        playback = null
        handler.removeCallbacks(current.timeout)
        runCatching { current.manager.setMusicObserver(current.id, null) }
        runCatching { current.manager.stopPlayMusic(current.id) }
        current.file.delete()
        scheduleCaptureRestore(current.cloud)
        current.onFinish()
    }

    private fun finish(id: Int) {
        if (playback?.id == id) stop()
    }

    private fun scheduleCaptureRestore(cloud: TRTCCloud) {
        val task = Runnable {
            val volume = captureVolume
            val roomVolume = pendingRoomVolume
            captureVolume = null
            pendingRoomVolume = null
            restoreCapture = null
            if (roomVolume != null) DeviceStore.shared().setCaptureVolume(roomVolume)
            else if (volume != null && cloud.getAudioCaptureVolume() == 0) cloud.setAudioCaptureVolume(volume)
        }
        restoreCapture = task
        handler.postDelayed(task, DRAIN_MS)
    }

    private fun createClipFile(context: Context, path: String): File? {
        var file: File? = null
        return runCatching {
            File.createTempFile("voicelounge_card_", ".wav", context.cacheDir).also { clip ->
                file = clip
                context.assets.open(path).use { input -> clip.outputStream().use { input.copyTo(it) } }
            }
        }.getOrElse {
            file?.delete()
            null
        }
    }

    private class Playback(
        val id: Int,
        val cloud: TRTCCloud,
        val manager: TXAudioEffectManager,
        val file: File,
        val timeout: Runnable,
        val onFinish: () -> Unit,
    )
}
