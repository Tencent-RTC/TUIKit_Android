package com.tencent.qcloud.tuikit.tuicallkit.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.RawRes
import com.tencent.liteav.audio.TXAudioEffectManager.AudioMusicParam
import com.tencent.qcloud.tuikit.tuicallkit.R
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitContext
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitLogger
import com.tencent.trtc.TRTCCloud
import java.io.File
import java.io.FileOutputStream

internal object Ringtone {
    private const val DIAL_TONE_ID = 48
    private const val DIAL_TONE_FILE_NAME = "phone_dialing.mp3"
    private val logger = CallKitLogger.getLogger("Ringtone")
    private val handler = Handler(HandlerThread("Ringtone-Playback").apply { start() }.looper)
    private var mediaPlayer: MediaPlayer? = null
    private var playingToneId: Int? = null
    private var bellResourceId = -1
    private var bellResourcePath = ""

    fun startDialTone() {
        val path = copyToneToFile(R.raw.phone_dialing, DIAL_TONE_FILE_NAME) ?: return
        val manager = TRTCCloud.sharedInstance(CallKitContext.requireContext()).audioEffectManager
        manager.setMusicPlayoutVolume(DIAL_TONE_ID, 100)
        val param = AudioMusicParam(DIAL_TONE_ID, path).apply { isShortFile = true }
        if (manager.startPlayMusic(param)) playingToneId = DIAL_TONE_ID
    }

    fun startRinging() {
        if (CallKitConfig.shared.enableMuteMode) return
        val customPath = CallKitConfig.shared.callingBellPath
        if (customPath.startsWith("http://") || customPath.startsWith("https://")) return
        if (customPath.isNotEmpty() && File(customPath).isFile) {
            start(customPath, -1)
        } else {
            start("", R.raw.phone_ringing)
        }
    }

    fun stopAll() {
        stopDialTone()
        stopRinging()
    }

    private fun start(resPath: String, resId: Int) {
        if (resPath.isEmpty() && resId == -1) return
        if (resId != -1 && bellResourceId == resId || resPath.isNotEmpty() && bellResourcePath == resPath) return
        if (resPath.isNotEmpty()) bellResourcePath = resPath else bellResourceId = resId
        val context = CallKitContext.requireContext()
        handler.post {
            try {
                val player = (mediaPlayer ?: MediaPlayer().also { mediaPlayer = it })
                if (player.isPlaying) player.stop()
                player.reset()
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                player.setAudioAttributes(attrs)
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                @Suppress("DEPRECATION")
                audioManager?.mode = AudioManager.MODE_RINGTONE
                @Suppress("DEPRECATION")
                player.setAudioStreamType(AudioManager.STREAM_VOICE_CALL)
                if (resPath.isNotEmpty()) {
                    player.setDataSource(resPath)
                } else {
                    context.resources.openRawResourceFd(resId)?.use {
                        player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                    }
                }
                player.isLooping = true
                player.prepare()
                player.start()
            } catch (e: Exception) {
                logger.warn("ringtone play failed: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun stopDialTone() {
        if (playingToneId != DIAL_TONE_ID) return
        playingToneId = null
        TRTCCloud.sharedInstance(CallKitContext.requireContext()).audioEffectManager.stopPlayMusic(DIAL_TONE_ID)
    }

    private fun stopRinging() {
        if (bellResourceId == -1 && bellResourcePath.isEmpty()) return
        handler.post {
            if (mediaPlayer?.isPlaying == true) mediaPlayer?.stop()
            bellResourceId = -1
            bellResourcePath = ""
        }
    }

    private fun copyToneToFile(@RawRes rawRes: Int, fileName: String): String? {
        val context = CallKitContext.requireContext()
        val outputFile = File(context.filesDir, fileName)
        if (outputFile.isFile && outputFile.length() > 0) return outputFile.absolutePath
        return try {
            context.resources.openRawResource(rawRes).use { input ->
                FileOutputStream(outputFile).use { output -> input.copyTo(output) }
            }
            outputFile.absolutePath
        } catch (e: Exception) {
            outputFile.delete()
            null
        }
    }
}
