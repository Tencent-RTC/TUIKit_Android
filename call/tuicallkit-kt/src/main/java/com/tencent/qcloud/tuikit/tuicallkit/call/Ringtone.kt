package com.tencent.qcloud.tuikit.tuicallkit.call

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
    private const val RING_TONE_ID = 49
    private const val DIAL_TONE_FILE_NAME = "phone_dialing.m4a"
    private const val RING_TONE_FILE_NAME = "phone_ringing.mp3"

    private val logger = CallKitLogger.getLogger("Ringtone")

    private var playingToneId: Int? = null

    fun startDialTone() {
        val path = copyToneToFile(R.raw.phone_dialing, DIAL_TONE_FILE_NAME)
        startTone(DIAL_TONE_ID, path)
    }

    fun startRinging() {
        if (CallKitConfig.shared.enableMuteMode) {
            return
        }
        val customPath = CallKitConfig.shared.callingBellPath
        if (customPath.isNotEmpty() && startTone(RING_TONE_ID, customPath)) {
            return
        }
        val path = copyToneToFile(R.raw.phone_ringing, RING_TONE_FILE_NAME)
        startTone(RING_TONE_ID, path)
    }

    fun stopAll() {
        val toneId = playingToneId ?: return
        playingToneId = null
        try {
            TRTCCloud.sharedInstance(CallKitContext.requireContext()).audioEffectManager.stopPlayMusic(toneId)
        } catch (e: Exception) {
            logger.warn("tone stop failed: ${e.javaClass.simpleName}, id=$toneId")
        }
    }

    private fun startTone(toneId: Int, path: String?): Boolean {
        if (playingToneId == toneId) {
            return true
        }
        stopAll()
        if (path.isNullOrEmpty()) {
            logger.warn("tone resource is unavailable, id=$toneId")
            return false
        }
        return try {
            val audioEffectManager = TRTCCloud.sharedInstance(CallKitContext.requireContext()).audioEffectManager
            audioEffectManager.setMusicPlayoutVolume(toneId, 100)
            val param = AudioMusicParam(toneId, path).apply {
                publish = false
                isShortFile = true
                loopCount = Int.MAX_VALUE
            }
            val started = audioEffectManager.startPlayMusic(param)
            playingToneId = toneId.takeIf { started }
            if (!started) {
                logger.warn("tone play failed, id=$toneId")
            }
            started
        } catch (e: Exception) {
            playingToneId = null
            logger.warn("tone play failed: ${e.javaClass.simpleName}, id=$toneId")
            false
        }
    }

    private fun copyToneToFile(@RawRes rawRes: Int, fileName: String): String? {
        val context = CallKitContext.requireContext()
        val outputFile = File(context.filesDir, fileName)
        if (outputFile.isFile && outputFile.length() > 0) {
            return outputFile.absolutePath
        }
        return try {
            context.resources.openRawResource(rawRes).use { inputStream ->
                FileOutputStream(outputFile).use { outputStream ->
                    inputStream.copyTo(outputStream)
                }
            }
            outputFile.absolutePath
        } catch (e: Exception) {
            outputFile.delete()
            logger.warn("tone resource copy failed: ${e.javaClass.simpleName}, file=$fileName")
            null
        }
    }
}
