package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import com.trtc.uikit.livekit.R
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 变声玩法（Cover Flow 方案二）数据与纯函数工具。
 * 对标设计稿 voice-changer2.js（flow-design §82 / §83）：ROLES / BASIC_PRESETS 为唯一真源，
 * 角色名 / 人设 / 台词 / 适合标签 / 主色均为专有内容，三端都显示中文原文，故直接写成常量。
 */
internal object VoiceChangerData {
    const val PITCH_MAX = 12f          // 音调 ±12 半音
    const val FORMANT_MAX = 1f         // 厚薄 ±1
    const val SNAP = 24f               // 离预设图钉多近自动吸附（dp）
    const val RECENT_MAX = 8
    const val NAME_MAX = 8
    const val DEFAULT_ID = "sajiaonv"   // 默认居中：撒娇女（第 1 张）

    /** 角色来源标识，用于「最近使用 / 我的」来源角标与换装取色。 */
    enum class Source { AI, BASIC, CUSTOM, MINE }

    enum class Tier(val title: String, @ColorInt val color: Int, val strokeAlpha: Float) {
        BASIC("基础", 0xFF6EE7C8.toInt(), 0.46f), ADVANCED("进阶", 0xFFC4B5FD.toInt(), 0.46f), FLAGSHIP(
            "旗舰", 0xFFFFD36E.toInt(), 0.58f
        ), ;

        val isPremium: Boolean get() = this != BASIC
    }

    data class Role(
        val id: String,
        val name: String,
        val per: String,
        val tier: Tier,
        @DrawableRes val image: Int,
        val isNew: Boolean,
        val previewPitch: Float,
        val line: String,
        val fit: List<String>,
        @ColorInt val c1: Int,
        @ColorInt val c2: Int,
        @ColorInt val glow: Int,
    ) {
        val locked: Boolean get() = tier.isPremium
    }

    data class Preset(
        val id: String,
        val name: String,
        val desc: String,
        @DrawableRes val image: Int,
        val p: Float,
        val f: Float,
    )

    /** 统一「声音对象」：AI / 基础 / 自定义 / 我的四种来源共用一套应用逻辑。 */
    data class Voice(
        val key: String,
        val name: String,
        val source: Source,
        @DrawableRes val image: Int = 0,   // AI / 基础：drawable
        val bitmap: Bitmap? = null,        // 自定义 / 我的：声纹封面
        @ColorInt val c1: Int = 0,
        @ColorInt val c2: Int = 0,
        @ColorInt val glow: Int = 0,
        val locked: Boolean = false,
        val aiIndex: Int = -1,             // AI 来源的角色下标
        val p: Float = 0f,
        val f: Float = 0f,
    )

    /** 角色下标用于兼容旧版头像同步，新角色只追加，不调整旧下标。 */
    val ROLES: List<Role> = listOf(
        Role(
            "luolimeimei", "萝莉妹妹", "软萌萝莉音", Tier.FLAGSHIP, R.drawable.livekit_voiceroom_vc_ai_luolimeimei,
            false, 8f, "哥哥你回来啦", listOf("交友", "撒娇", "点歌"),
            Color.parseColor("#ffb6d5"), Color.parseColor("#f7a0c0"), argb(0.55f, "#ffb6d5"),
        ),
        Role(
            "sajiaonv", "撒娇女", "甜糯撒娇音", Tier.BASIC, R.drawable.livekit_voiceroom_vc_ai_sajiaonv,
            true, 8f, "你终于来啦，别离开我好吗", listOf("交友", "撒娇", "连麦互动"),
            Color.parseColor("#ff8fc0"), Color.parseColor("#ff6fa5"), argb(0.55f, "#ff8fc0"),
        ),
        Role(
            "nvdaxuesheng", "女大学生", "元气甜妹音", Tier.ADVANCED, R.drawable.livekit_voiceroom_vc_ai_nvdaxuesheng,
            true, 8f, "嗨～ 你来啦", listOf("交友", "点歌", "校园"),
            Color.parseColor("#ff6fae"), Color.parseColor("#ffb07a"), argb(0.55f, "#ff6fae"),
        ),
        Role(
            "linmingyuan", "高冷御姐", "清冷御姐音", Tier.FLAGSHIP, R.drawable.livekit_voiceroom_vc_ai_linmingyuan,
            false, -2f, "别急，慢慢说我在听", listOf("情感电台", "夜聊", "哄睡"),
            Color.parseColor("#8b6bff"), Color.parseColor("#c06bff"), argb(0.6f, "#966eff"),
        ),
        Role(
            "badaozongcai", "霸道总裁", "霸道总裁音", Tier.FLAGSHIP, R.drawable.livekit_voiceroom_vc_ai_badaozongcai,
            false, -6f, "女人。你，惹到我了", listOf("霸总剧", "配音", "撩人"),
            Color.parseColor("#2f3a66"), Color.parseColor("#8a6a3a"), argb(0.55f, "#5a5a88"),
        ),
        Role(
            "nanzhubo", "男主播", "温柔知性音", Tier.ADVANCED, R.drawable.livekit_voiceroom_vc_ai_nanzhubo,
            false, -6f, "各位朋友，晚上好", listOf("情感陪伴", "读书", "电台"),
            Color.parseColor("#3d8bff"), Color.parseColor("#6b6bff"), argb(0.6f, "#468cff"),
        ),
        Role(
            "dashu", "大叔", "沉稳大叔音", Tier.ADVANCED, R.drawable.livekit_voiceroom_vc_ai_dashu,
            false, -6f, "坐，都跟叔叔说", listOf("情感电台", "夜聊", "陪伴"),
            Color.parseColor("#a87b55"), Color.parseColor("#5a3d28"), argb(0.55f, "#a87b55"),
        ),
        Role(
            "aojiaonaigou", "傲娇奶狗", "傲娇少年音", Tier.FLAGSHIP, R.drawable.livekit_voiceroom_vc_ai_aojiaonaigou,
            true, -6f, "谁、谁要你陪了……不过你可以留下。", emptyList(),
            Color.parseColor("#8b6bff"), Color.parseColor("#c06bff"), argb(0.6f, "#966eff"),
        ),
    )

    /** 轮播按产品给定顺序排列；不影响头像同步下标。 */
    val CAROUSEL_INDICES = listOf(
        "sajiaonv", "nanzhubo", "dashu", "nvdaxuesheng", "linmingyuan", "luolimeimei", "badaozongcai",
    ).map(::roleIdx)

    fun roleIdx(id: String): Int = ROLES.indexOfFirst { it.id == id }.coerceAtLeast(0)

    val BASIC_PRESETS: List<Preset> = listOf(
        Preset("monster", "怪兽", "震撼低吼", R.drawable.livekit_voiceroom_vc_basic_monster, -10f, -0.8f),
        Preset("uncle", "大叔", "低沉沧桑", R.drawable.livekit_voiceroom_vc_basic_uncle, -5f, -0.45f),
        Preset("ether", "空灵", "缥缈通透", R.drawable.livekit_voiceroom_vc_basic_ether, -3f, 0.75f),
        Preset("kid", "熊孩子", "调皮捣蛋", R.drawable.livekit_voiceroom_vc_basic_kid, 4f, 0.2f),
        Preset("loli", "萝莉", "奶声奶气", R.drawable.livekit_voiceroom_vc_basic_loli, 9f, 0.6f),
    )

    val HOT_ROLE_IDX: List<Int> get() = listOf(roleIdx("linmingyuan"), roleIdx("luolimeimei"), roleIdx("sajiaonv"))

    // ── 魔音卡 ──
    /** 单张魔音卡带来的变声时长（秒）。 */
    const val CARD_SECONDS = 30

    /** 魔音卡礼物的前台标签。 */
    const val CARD_TAG = "魔音卡"
    const val CARD_TAG_PREMIUM = "魔音卡·至尊"

    /**
     * 后台礼物名 → 变声角色 id。礼物名、价格仍沿用后台配置，只有语聊房礼物面板的展示名换成角色名。
     * 礼物名以中文原文比对：这是后台礼物配置的标识，不做本地化。
     */
    private val CARD_ROLE_IDS = mapOf(
        "超级跑车" to "nanzhubo",
        "为你钟情" to "sajiaonv",
        "浪漫舟游" to "badaozongcai",
    )

    /** 该礼物是不是魔音卡；是则返回角色下标，否则 -1。 */
    fun cardRoleIdx(giftName: String): Int {
        val id = CARD_ROLE_IDS[giftName] ?: return -1
        return ROLES.indexOfFirst { it.id == id }
    }

    fun isCardGift(giftName: String): Boolean = CARD_ROLE_IDS.containsKey(giftName)

    /** 魔音卡礼物 → 面板上展示的角色名。非卡礼物原样返回。 */
    fun cardDisplayName(giftName: String): String {
        val idx = cardRoleIdx(giftName)
        return if (idx >= 0) ROLES[idx].name else giftName
    }

    @ColorInt
    val DEFAULT_C1 = Color.parseColor("#7b5cff")

    @ColorInt
    val DEFAULT_C2 = Color.parseColor("#ff5fa2")

    @ColorInt
    val DEFAULT_GLOW = argb(0.55f, "#966eff")

    // ── 声音对象工厂 ──
    fun aiVoice(i: Int): Voice {
        val r = ROLES[i]
        return Voice(
            key = "ai:${r.id}", name = r.name, source = Source.AI, image = r.image,
            c1 = r.c1, c2 = r.c2, glow = r.glow, locked = r.locked, aiIndex = i,
        )
    }

    fun presetVoice(b: Preset): Voice {
        val c = colorsOf(b.p, b.f)
        return Voice(
            key = "basic:${b.id}", name = b.name, source = Source.BASIC, image = b.image,
            c1 = c[0], c2 = c[1], glow = c[2], p = b.p, f = b.f,
        )
    }

    fun customVoiceKey(p: Float, f: Float): String = "custom:${fmtKey(p)},${fmtKeyF(f)}"

    fun customVoice(p: Float, f: Float): Voice {
        val c = colorsOf(p, f)
        return Voice(
            key = customVoiceKey(p, f), name = "自定义", source = Source.CUSTOM,
            bitmap = fingerprint(p, f), c1 = c[0], c2 = c[1], glow = c[2], p = p, f = f,
        )
    }

    fun mineVoice(seq: Int, name: String, p: Float, f: Float): Voice {
        val c = colorsOf(p, f)
        return Voice(
            key = "mine:$seq", name = name, source = Source.MINE,
            bitmap = fingerprint(p, f), c1 = c[0], c2 = c[1], glow = c[2], p = p, f = f,
        )
    }

    fun sourceName(source: Source): String = when (source) {
        Source.AI -> "AI 变声"
        Source.BASIC -> "基础变声"
        Source.CUSTOM -> "自定义"
        Source.MINE -> "我的"
    }

    // ── 纯函数工具（对应 JS） ──
    fun hueOf(p: Float): Float = 225f + (p + PITCH_MAX) / (2 * PITCH_MAX) * 105f

    /** 返回 [c1, c2, glow]。 */
    @ColorInt
    fun colorsOf(p: Float, f: Float): IntArray {
        val h = hueOf(p)
        return intArrayOf(
            hsl(h, 0.85f, (60f + f * 6f) / 100f),
            hsl(h + 25f, 0.75f, (46f + f * 6f) / 100f),
            hsl(h, 0.85f, 0.6f, 0.55f),
        )
    }

    fun describePitch(p: Float): String = when {
        p <= -6 -> "低沉"; p < -2 -> "偏低"; p <= 2 -> ""; p < 6 -> "偏尖"; else -> "尖细"
    }

    fun describeFormant(f: Float): String = when {
        f >= 0.5 -> "明亮"; f > 0.15 -> "偏亮"; f >= -0.15 -> ""; f > -0.5 -> "偏厚"; else -> "厚重"
    }

    fun describe(p: Float, f: Float): String {
        val s = listOf(describePitch(p), describeFormant(f)).filter { it.isNotEmpty() }
        return if (s.isNotEmpty()) s.joinToString(" · ") else "接近原声"
    }

    fun fmtPitch(p: Float): String = (if (p > 0) "+" else "") + String.format("%.1f", p)
    fun fmtFormant(f: Float): String = (if (f > 0) "+" else "") + String.format("%.2f", f)
    private fun fmtKey(p: Float): String = String.format("%.1f", p)
    private fun fmtKeyF(f: Float): String = String.format("%.2f", f)
    fun isOrigin(p: Float, f: Float): Boolean = p == 0f && f == 0f

    @ColorInt
    private fun argb(alpha: Float, hex: String): Int {
        val base = Color.parseColor(hex)
        return Color.argb((alpha * 255).toInt(), Color.red(base), Color.green(base), Color.blue(base))
    }

    @ColorInt
    private fun hsl(hDeg: Float, s: Float, l: Float, a: Float = 1f): Int {
        val h = ((hDeg % 360f) + 360f) % 360f / 360f
        val q = if (l < 0.5f) l * (1 + s) else l + s - l * s
        val pp = 2 * l - q
        val r = hue2rgb(pp, q, h + 1f / 3f)
        val g = hue2rgb(pp, q, h)
        val b = hue2rgb(pp, q, h - 1f / 3f)
        return Color.argb(
            (a * 255).toInt(), (r * 255).toInt(), (g * 255).toInt(), (b * 255).toInt(),
        )
    }

    private fun hue2rgb(p: Float, q: Float, tIn: Float): Float {
        var t = tIn
        if (t < 0) t += 1f
        if (t > 1) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 1f / 2f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }

    private val fpCache = HashMap<String, Bitmap>()

    /** 声纹封面（本地 Canvas 绘制，对应 JS fingerprint）：颜色由音调决定，波形 / 明暗由厚薄决定。 */
    fun fingerprint(p: Float, f: Float): Bitmap {
        val key = "${fmtKey(p)},${fmtKeyF(f)}"
        fpCache[key]?.let { return it }
        val s = 160
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val g = Canvas(bmp)
        val h = hueOf(p)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, s.toFloat(), s.toFloat(),
            hsl(h, 0.85f, (56f + f * 10f) / 100f), hsl(h + 30f, 0.70f, (28f + f * 8f) / 100f),
            Shader.TileMode.CLAMP,
        )
        g.drawRect(0f, 0f, s.toFloat(), s.toFloat(), paint)
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((0.14f * 255).toInt(), 255, 255, 255)
            strokeWidth = 1f
        }
        for (i in 1 until 4) {
            val v = s * i / 4f
            g.drawLine(v, 0f, v, s.toFloat(), grid)
            g.drawLine(0f, v, s.toFloat(), v, grid)
        }
        val amp = 8f + (1 - f) * 9f
        val freq = 2f + (p + PITCH_MAX) / (2 * PITCH_MAX) * 7f
        for (k in 0 until 2) {
            val aw = if (k == 0) 0.42f else 0.22f
            val lw = if (k == 0) 2.2f else 1.2f
            val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = Color.argb((aw * 255).toInt(), 255, 255, 255)
                strokeWidth = lw
            }
            val path = android.graphics.Path()
            var x = 0
            while (x <= s) {
                val y = s * 0.74f + sin(x / s.toFloat() * Math.PI.toFloat() * freq + k) * amp * sin(
                    x / s.toFloat() * Math.PI.toFloat()
                )
                if (x == 0) path.moveTo(x.toFloat(), y) else path.lineTo(x.toFloat(), y)
                x += 2
            }
            g.drawPath(path, wave)
        }
        val dx = s * 0.12f + s * 0.76f * (p + PITCH_MAX) / (2 * PITCH_MAX)
        val dy = s * 0.12f + s * 0.76f * (1 - (f + FORMANT_MAX) / (2 * FORMANT_MAX))
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            setShadowLayer(18f, 0f, 0f, Color.WHITE)
        }
        g.drawCircle(dx, dy, 9f, dot)
        fpCache[key] = bmp
        return bmp
    }

    fun nearestPreset(p: Float, f: Float, tolPx: Float, toX: (Float) -> Float, toY: (Float) -> Float): Preset? {
        var best: Preset? = null
        var bd = tolPx
        val x = toX(p)
        val y = toY(f)
        BASIC_PRESETS.forEach { b ->
            val d = hypot((toX(b.p) - x).toDouble(), (toY(b.f) - y).toDouble()).toFloat()
            if (d < bd) {
                bd = d; best = b
            }
        }
        return best
    }
}

/**
 * 魔音卡排队与倒计时（纯状态，不持有 View / 定时器）。
 *
 * 规则：同一角色的卡累加到当前剩余时长；不同角色的卡排到队尾。播完一张后自动接上队首。
 * 主播端与观众端共用这套状态，保证两端显示的剩余秒数和「下一位」完全一致。
 */
internal class VoiceChangerCardQueue {
    data class Card(
        val roleIdx: Int,
        val senderName: String,
        val premium: Boolean,
        val senderID: String = "",
        val senderAvatar: String = "",
    )

    data class Snapshot(
        val card: Card?,
        /** 当前卡剩余秒数。 */
        val left: Int = 0,
        /** 当前卡总时长，用于进度环。 */
        val total: Int = 0,
        val queued: List<Card> = emptyList(),
        val isSendLocked: Boolean = false,
    ) {
        val sendWaitSeconds: Int get() = if (isSendLocked) left + queued.size * VoiceChangerData.CARD_SECONDS else 0
        val isEmpty: Boolean get() = card == null && queued.isEmpty()

        /** 当前卡播完后接上的那一张。 */
        val next: Card? get() = queued.firstOrNull()
    }

    private val queue = ArrayDeque<Card>()
    private var current: Card? = null
    private var left = 0
    private var total = 0

    private var isSendLocked = false

    /** 入队时只记录门禁；已经扣费的收礼回调一律按原规则兑现。 */
    fun enqueue(card: Card): Boolean {
        val activeCount = (left + VoiceChangerData.CARD_SECONDS - 1) / VoiceChangerData.CARD_SECONDS
        if (activeCount + queue.size + 1 >= 3) isSendLocked = true
        val now = current
        if (now != null && now.roleIdx == card.roleIdx) {
            left += VoiceChangerData.CARD_SECONDS
            total += VoiceChangerData.CARD_SECONDS
            return false
        }
        queue.addLast(card)
        if (now == null) advance()
        return true
    }

    /** 结束当前卡并接上队首；没有排队则整体清空。 */
    fun finishCurrent(): Boolean = advance()

    fun clear() {
        queue.clear()
        current = null
        left = 0
        total = 0
        isSendLocked = false
    }

    /** 每秒推进一次；当前卡播完时返回 true 表示角色需要切到下一张（或恢复原声）。 */
    fun tick(): Boolean {
        if (current == null) return false
        left -= 1
        if (left > 0) return false
        advance()
        return true
    }

    val snapshot: Snapshot get() = Snapshot(current, left.coerceAtLeast(0), total, queue.toList(), isSendLocked)

    private fun advance(): Boolean {
        current = queue.removeFirstOrNull()
        val card = current
        if (card == null) {
            left = 0
            total = 0
            isSendLocked = false
        } else {
            left = VoiceChangerData.CARD_SECONDS
            total = VoiceChangerData.CARD_SECONDS
        }
        return true
    }
}
