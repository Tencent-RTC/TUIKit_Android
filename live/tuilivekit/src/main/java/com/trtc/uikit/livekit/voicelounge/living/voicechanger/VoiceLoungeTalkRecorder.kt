package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.tencent.liteav.audio.TXAudioEffectManager
import com.tencent.trtc.TRTCCloud
import com.tencent.trtc.TRTCCloudDef
import com.tencent.trtc.TRTCCloudListener
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.log10
import kotlin.math.sqrt

/** 只复制变声后的 PCM；等待音色、补录尾音、回放与恢复期间均清零上行人声。 */
internal class VoiceLoungeTalkRecorder(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val pcm = ByteArrayOutputStream()
    private val levels = ArrayList<Float>()
    private var frameListener: ProcessedFrameListener? = null
    private var pendingFinish: Runnable? = null
    private var playback: Playback? = null

    private var recording = false
    private var limitNotified = false
    private var sampleRate = SAMPLE_RATE
    private var channels = CHANNELS
    private var levelSum = 0f
    private var levelFrames = 0

    var onReachLimit: (() -> Unit)? = null
    var onLevel: ((Float) -> Unit)? = null

    private inner class ProcessedFrameListener : TRTCCloudListener.TRTCAudioFrameListener {
        override fun onLocalProcessedAudioFrame(frame: TRTCCloudDef.TRTCAudioFrame?) {
            val data = frame?.data?.takeIf { it.isNotEmpty() } ?: return
            synchronized(lock) {
                if (frameListener === this && recording) appendFrame(this, frame, data)
            }
            // 先复制录音，再改写送回 SDK 的同一帧；已撤销的监听也不放行在途帧。
            data.fill(0)
        }

        override fun onCapturedAudioFrame(frame: TRTCCloudDef.TRTCAudioFrame?) = Unit

        override fun onRemoteUserAudioFrame(frame: TRTCCloudDef.TRTCAudioFrame?, userId: String?) = Unit

        override fun onMixedPlayAudioFrame(frame: TRTCCloudDef.TRTCAudioFrame?) = Unit

        override fun onMixedAllAudioFrame(frame: TRTCCloudDef.TRTCAudioFrame?) = Unit

        override fun onVoiceEarMonitorAudioFrame(frame: TRTCCloudDef.TRTCAudioFrame?) = Unit
    }

    /** SDK 无法改写上行时拒绝开始试听，不在只读回调下录音。 */
    fun startUplinkProtection(): Boolean {
        if (protectionOwner != null) return false
        val cloud = TRTCCloud.sharedInstance(appContext)
        val format = TRTCCloudDef.TRTCAudioFrameCallbackFormat().apply {
            sampleRate = SAMPLE_RATE
            channel = CHANNELS
            samplesPerCall = SAMPLE_RATE / 50
            mode = TRTCCloudDef.TRTC_AUDIO_FRAME_OPERATION_MODE_READWRITE
        }
        val ret = cloud.setLocalProcessedAudioFrameCallbackFormat(format)
        if (ret != 0) {
            Log.w(TAG, "set processed audio READWRITE failed: $ret")
            return false
        }
        val listener = ProcessedFrameListener()
        synchronized(lock) { frameListener = listener }
        protectionOwner = this
        cloud.setAudioFrameListener(listener)
        return true
    }

    fun startRecording() {
        synchronized(lock) {
            if (frameListener == null) return
            pcm.reset()
            levels.clear()
            sampleRate = SAMPLE_RATE
            channels = CHANNELS
            levelSum = 0f
            levelFrames = 0
            limitNotified = false
            recording = true
        }
    }

    /** 多录一小段，把变声链路中尚未输出的尾音收进来。 */
    fun finishRecording(tailMs: Long, onDone: (Int) -> Unit) {
        cancelPendingFinish()
        val task = Runnable {
            pendingFinish = null
            val durationMs = synchronized(lock) {
                recording = false
                (pcm.size().toLong() * 1000 / bytesPerSecond()).toInt()
            }
            onDone(durationMs)
        }
        pendingFinish = task
        mainHandler.postDelayed(task, tailMs)
    }

    fun durationMs(): Int = synchronized(lock) { (pcm.size().toLong() * 1000 / bytesPerSecond()).toInt() }

    fun levels(): FloatArray = synchronized(lock) { levels.toFloatArray() }

    /** 使用独立的 TRTC 本地播放 ID，不发布试听音频，也不操作房间伴奏实例。 */
    fun play(durationMs: Int, onProgress: (Float, Long) -> Unit, onFinish: () -> Unit): Boolean {
        if (protectionOwner !== this) return false
        stopPlayback()
        val manager = TRTCCloud.sharedInstance(appContext).audioEffectManager ?: return false
        val file = writeWav() ?: return false
        val id = nextPreviewMusicId.getAndIncrement()
        val pending = Playback(id, manager, file, Runnable(onFinish))
        playback = pending
        val observer = object : TXAudioEffectManager.TXMusicPlayObserver {
            override fun onStart(id: Int, errCode: Int) {
                if (errCode != 0) complete(id, errCode)
            }

            override fun onPlayProgress(id: Int, currentMs: Long, totalMs: Long) {
                if (totalMs <= 0) return
                mainHandler.post {
                    if (id == pending.id && playback === pending) {
                        onProgress((currentMs.toFloat() / totalMs).coerceIn(0f, 1f), currentMs)
                    }
                }
            }

            override fun onComplete(id: Int, errCode: Int) = complete(id, errCode)

            private fun complete(id: Int, errCode: Int) {
                mainHandler.post {
                    if (id != pending.id || playback !== pending) return@post
                    if (errCode != 0) Log.w(TAG, "preview playback error: $errCode")
                    onFinish()
                }
            }
        }
        val param = TXAudioEffectManager.AudioMusicParam(id, file.absolutePath).apply {
            publish = false
        }
        val started = runCatching {
            manager.setMusicObserver(id, observer)
            manager.startPlayMusic(param)
        }.onFailure { Log.e(TAG, "preview playback failed", it) }.getOrDefault(false)
        if (started) {
            // 被 SDK 中断而未收到回调时也要回收本地播放与上行保护。
            mainHandler.postDelayed(pending.timeout, durationMs + END_PADDING_MS + PLAYBACK_GRACE_MS)
        } else {
            stopPlayback()
        }
        return started
    }

    fun stopPlayback() {
        val current = playback ?: return
        playback = null
        mainHandler.removeCallbacks(current.timeout)
        runCatching { current.manager.setMusicObserver(current.id, null) }
        runCatching { current.manager.stopPlayMusic(current.id) }
        current.file.delete()
    }

    fun cancelRecording() {
        cancelPendingFinish()
        synchronized(lock) { recording = false }
    }

    /** 先停止 SDK 播放和撤掉监听，再释放保护；不改房间自身的麦克风开关。 */
    fun release() {
        cancelRecording()
        stopPlayback()
        if (protectionOwner === this) {
            TRTCCloud.sharedInstance(appContext).setAudioFrameListener(null)
            protectionOwner = null
        }
        synchronized(lock) {
            frameListener = null
            pcm.reset()
            levels.clear()
        }
    }

    private fun cancelPendingFinish() {
        pendingFinish?.let(mainHandler::removeCallbacks)
        pendingFinish = null
    }

    private fun appendFrame(listener: ProcessedFrameListener, frame: TRTCCloudDef.TRTCAudioFrame, data: ByteArray) {
        if (frame.sampleRate > 0) sampleRate = frame.sampleRate
        if (frame.channel > 0) channels = frame.channel
        val limitBytes = bytesPerSecond() * MAX_DURATION_MS / 1000
        val room = limitBytes - pcm.size()
        if (room <= 0) return
        pcm.write(data, 0, minOf(room, data.size))
        levelSum += frameLevel(data)
        levelFrames++
        if (levelFrames >= LEVEL_FRAMES) {
            val value = levelSum / levelFrames
            levels.add(value)
            levelSum = 0f
            levelFrames = 0
            mainHandler.post { if (frameListener === listener && recording) onLevel?.invoke(value) }
        }
        if (pcm.size() >= limitBytes && !limitNotified) {
            limitNotified = true
            mainHandler.post { if (frameListener === listener && recording) onReachLimit?.invoke() }
        }
    }

    /** 16bit PCM 一帧的音量，按 -50dB~-10dB 映射到 0~1。 */
    private fun frameLevel(data: ByteArray): Float {
        val samples = data.size / BYTES_PER_SAMPLE
        if (samples == 0) return 0f
        var sum = 0.0
        for (i in 0 until samples) {
            val offset = i * BYTES_PER_SAMPLE
            val v = (data[offset].toInt() and 0xff) or (data[offset + 1].toInt() shl 8)
            sum += v.toDouble() * v
        }
        val rms = sqrt(sum / samples)
        if (rms < 1.0) return 0f
        val db = 20 * log10(rms / Short.MAX_VALUE)
        return ((db + 50) / 40).toFloat().coerceIn(0f, 1f)
    }

    private fun bytesPerSecond(): Int = sampleRate * channels * BYTES_PER_SAMPLE

    private fun writeWav(): File? {
        val data = synchronized(lock) { pcm.toByteArray() }
        if (data.isEmpty()) return null
        val padding = ByteArray(bytesPerSecond() * END_PADDING_MS / 1000)
        var file: File? = null
        return runCatching {
            File.createTempFile("voicelounge_talk_", ".wav", appContext.cacheDir).also { created ->
                file = created
                RandomAccessFile(created, "rw").use { out ->
                    out.write(wavHeader(data.size + padding.size))
                    out.write(data)
                    out.write(padding)
                }
            }
        }.getOrElse {
            file?.delete()
            Log.e(TAG, "write wav failed", it)
            null
        }
    }

    private fun wavHeader(dataSize: Int): ByteArray {
        val header = ByteArray(WAV_HEADER_SIZE)
        fun putString(offset: Int, value: String) =
            value.forEachIndexed { i, c -> header[offset + i] = c.code.toByte() }

        fun putInt(offset: Int, value: Int) {
            for (i in 0 until 4) header[offset + i] = (value shr (8 * i) and 0xff).toByte()
        }

        fun putShort(offset: Int, value: Int) {
            header[offset] = (value and 0xff).toByte()
            header[offset + 1] = (value shr 8 and 0xff).toByte()
        }
        putString(0, "RIFF")
        putInt(4, WAV_HEADER_SIZE - 8 + dataSize)
        putString(8, "WAVE")
        putString(12, "fmt ")
        putInt(16, 16)
        putShort(20, 1)
        putShort(22, channels)
        putInt(24, sampleRate)
        putInt(28, bytesPerSecond())
        putShort(32, channels * BYTES_PER_SAMPLE)
        putShort(34, BYTES_PER_SAMPLE * 8)
        putString(36, "data")
        putInt(40, dataSize)
        return header
    }

    private class Playback(val id: Int, val manager: TXAudioEffectManager, val file: File, val timeout: Runnable)

    companion object {
        private const val TAG = "VoiceLoungeTalkRecorder"
        const val MAX_DURATION_MS = 10_000
        private const val SAMPLE_RATE = 48_000
        private const val CHANNELS = 1
        private const val BYTES_PER_SAMPLE = 2
        private const val WAV_HEADER_SIZE = 44
        private const val LEVEL_FRAMES = 3
        private const val END_PADDING_MS = 300
        private const val PLAYBACK_GRACE_MS = 3_000L

        // MusicStore 的房间伴奏使用非负 ID；每次试听使用不同的负数隔离迟到的 SDK 回调。
        private val nextPreviewMusicId = AtomicInteger(Int.MIN_VALUE)
        private var protectionOwner: VoiceLoungeTalkRecorder? = null
    }
}
