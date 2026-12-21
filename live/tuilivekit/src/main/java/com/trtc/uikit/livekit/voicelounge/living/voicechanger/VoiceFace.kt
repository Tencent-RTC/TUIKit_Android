package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import android.content.Context
import android.graphics.Bitmap
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceChangerData.Source
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceChangerData.Voice
import java.util.Locale

/**
 * 变声头像的跨端同步描述（与 iOS `VoiceFace` 同格式），通过房间自定义消息让全房间看到同一张变声头像。
 *
 * - `ai:<角色 id>`：AI 角色立绘；
 * - `basic:<预设 id>`：基础预设立绘，id 以 monster / uncle / ether / kid / loli 为准；
 * - `custom:<x>,<y>`：自定义声音，x = 音调 / 12、y = 厚薄，均归一化到 [-1, 1]，对端据此绘制声纹封面。
 */
internal object VoiceFace {
    private const val AI = "ai:"
    private const val BASIC = "basic:"
    private const val CUSTOM = "custom:"

    /** 本端声音 → 同步 key；原声返回 null。 */
    fun key(voice: Voice?): String? {
        voice ?: return null
        return when (voice.source) {
            Source.AI -> VoiceChangerData.ROLES.getOrNull(voice.aiIndex)?.let { AI + it.id }
            Source.BASIC -> VoiceChangerData.BASIC_PRESETS.firstOrNull { "basic:${it.id}" == voice.key }
                ?.let { BASIC + it.id } ?: custom(voice.p, voice.f)
            Source.CUSTOM, Source.MINE -> custom(voice.p, voice.f)
        }
    }

    /** 兼容旧版本只认 AI 下标的字段：非 AI 返回 -1。 */
    fun aiIndex(key: String?): Int {
        if (key == null || !key.startsWith(AI)) return -1
        val id = key.removePrefix(AI)
        return VoiceChangerData.ROLES.indexOfFirst { it.id == id }
    }

    /** 旧版本只带 AI 下标时还原成 key。 */
    fun fromAiIndex(index: Int): String? = VoiceChangerData.ROLES.getOrNull(index)?.let { AI + it.id }

    /** 同步 key → 麦位头像；无法识别时返回 null，麦位回退真实头像。 */
    fun avatar(context: Context, key: String?): Bitmap? {
        key ?: return null
        return when {
            key.startsWith(AI) -> {
                val id = key.removePrefix(AI)
                VoiceChangerData.ROLES.firstOrNull { it.id == id }?.let { VoicePortrait.avatar(context, it.image) }
            }
            key.startsWith(BASIC) -> {
                val id = key.removePrefix(BASIC)
                VoiceChangerData.BASIC_PRESETS.firstOrNull { it.id == id }?.let { VoicePortrait.avatar(context, it.image) }
            }
            key.startsWith(CUSTOM) -> {
                val parts = key.removePrefix(CUSTOM).split(",")
                val x = parts.getOrNull(0)?.toFloatOrNull() ?: return null
                val y = parts.getOrNull(1)?.toFloatOrNull() ?: return null
                VoiceChangerData.fingerprint(
                    (x.coerceIn(-1f, 1f) * VoiceChangerData.PITCH_MAX * 10).toInt() / 10f,
                    (y.coerceIn(-1f, 1f) * 100).toInt() / 100f,
                )
            }
            else -> null
        }
    }

    private fun custom(p: Float, f: Float): String {
        val x = (p / VoiceChangerData.PITCH_MAX).coerceIn(-1f, 1f)
        val y = (f / VoiceChangerData.FORMANT_MAX).coerceIn(-1f, 1f)
        return CUSTOM + String.format(Locale.US, "%.3f,%.2f", x, y)
    }
}
