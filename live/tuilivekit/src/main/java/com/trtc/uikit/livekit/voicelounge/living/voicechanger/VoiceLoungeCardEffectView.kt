package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.theme.ScreenUtil
import com.trtc.uikit.livekit.voicelounge.MATCH
import com.trtc.uikit.livekit.voicelounge.WRAP
import com.trtc.uikit.livekit.voicelounge.frameParams
import com.trtc.uikit.livekit.voicelounge.gradientDrawable
import com.trtc.uikit.livekit.voicelounge.linearParams
import com.trtc.uikit.livekit.voicelounge.ovalDrawable
import com.trtc.uikit.livekit.voicelounge.roundedDrawable
import com.trtc.uikit.livekit.voicelounge.singleLineEnd
import com.trtc.uikit.livekit.voicelounge.whiteAlpha
import kotlin.math.max

/**
 * 魔音卡送出特效（设计稿 4 / 7）：全屏不拦截触摸，居中卡面 + 两行说明。
 *
 * - 立即生效：光晕 + 向外扩散的圆环；主播看到「你的声音变成」，其他人看到「主播的声音变成」；
 * - 排队：同一套圆环与光晕，只把配色换成金色，文案为「排队中」与预计等待时间；
 * - 配色按角色会员档位：免费角色（撒娇女）紫色，会员角色（男主播、霸道总裁等）金色。
 * 新的送出会直接替换正在播放的特效。
 */
internal class VoiceLoungeCardEffectView(context: Context) : FrameLayout(context) {
    private var mainColor = PURPLE
    private var phase = 0f
    private var pulse: ValueAnimator? = null
    private val hideAction = Runnable { fadeOut() }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ScreenUtil.dip2px(1.5f).toFloat()
    }

    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }
    private val senderPill = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundedDrawable(Color.argb(140, 0, 0, 0), ScreenUtil.dip2px(16f).toFloat())
        setPadding(ScreenUtil.dip2px(4f), ScreenUtil.dip2px(4f), ScreenUtil.dip2px(12f), ScreenUtil.dip2px(4f))
    }
    private val senderInitial = text(11f, bold = true).apply {
        gravity = Gravity.CENTER
        background = ovalDrawable(Color.parseColor("#f5a55a"))
    }
    private val senderText = text(12f, bold = true).apply { singleLineEnd() }
    private val cardFrame = FrameLayout(context).apply {
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, CARD_RADIUS)
            }
        }
    }
    private val portrait = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val scrim = View(context).apply {
        background = gradientDrawable(
            intArrayOf(Color.TRANSPARENT, Color.argb(190, 0, 0, 0)), 0f, GradientDrawable.Orientation.TOP_BOTTOM,
        )
    }
    private val stroke = View(context)

    /** 卡面左上角档位胶囊（交互原型 `.vm-fxtag`）：魔音卡金橙渐变；至尊卡浅金渐变并在文字前加皇冠。 */
    private val tagPill = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ScreenUtil.dip2px(8f), ScreenUtil.dip2px(2f), ScreenUtil.dip2px(8f), ScreenUtil.dip2px(2f))
    }
    private val tagCrown = ImageView(context).apply { setImageResource(R.drawable.livekit_voicelounge_voice_crown) }
    private val tag = text(10f, bold = true).apply { setTextColor(Color.parseColor("#4a2a00")) }
    private val roleName = text(22f, bold = true)
    private val rolePer = text(10f).apply { setTextColor(whiteAlpha(0.8f)) }
    private val title = text(17f, bold = true).apply { gravity = Gravity.CENTER }
    private val subtitle = text(12f).apply {
        gravity = Gravity.CENTER
        setTextColor(whiteAlpha(0.7f))
    }

    init {
        setWillNotDraw(false)
        visibility = View.GONE
        addView(column, frameParams(MATCH, WRAP, Gravity.CENTER))
        column.addView(senderPill, linearParams(WRAP, WRAP))
        senderPill.addView(senderInitial, linearParams(ScreenUtil.dip2px(20f), ScreenUtil.dip2px(20f)))
        senderPill.addView(senderText, linearParams(WRAP, WRAP, start = ScreenUtil.dip2px(6f)))
        column.addView(
            cardFrame,
            linearParams(
                ScreenUtil.dip2px(CARD_WIDTH_DP), ScreenUtil.dip2px(CARD_HEIGHT_DP), top = ScreenUtil.dip2px(14f)
            ),
        )
        cardFrame.addView(portrait, FrameLayout.LayoutParams(MATCH, MATCH))
        cardFrame.addView(scrim, frameParams(MATCH, ScreenUtil.dip2px(90f), Gravity.BOTTOM))
        tagPill.addView(
            tagCrown, linearParams(ScreenUtil.dip2px(14f), ScreenUtil.dip2px(14f), end = ScreenUtil.dip2px(3f))
        )
        tagPill.addView(tag, linearParams(WRAP, WRAP))
        cardFrame.addView(
            tagPill,
            frameParams(
                WRAP, WRAP, Gravity.TOP or Gravity.START, start = ScreenUtil.dip2px(10f), top = ScreenUtil.dip2px(10f)
            ),
        )
        cardFrame.addView(
            roleName,
            frameParams(
                WRAP, WRAP, Gravity.BOTTOM or Gravity.START, start = ScreenUtil.dip2px(12f),
                bottom = ScreenUtil.dip2px(26f),
            ),
        )
        cardFrame.addView(
            rolePer,
            frameParams(
                WRAP, WRAP, Gravity.BOTTOM or Gravity.START, start = ScreenUtil.dip2px(12f),
                bottom = ScreenUtil.dip2px(10f),
            ),
        )
        cardFrame.addView(stroke, FrameLayout.LayoutParams(MATCH, MATCH))
        column.addView(title, linearParams(MATCH, WRAP, top = ScreenUtil.dip2px(14f)))
        column.addView(subtitle, linearParams(MATCH, WRAP, top = ScreenUtil.dip2px(6f)))
    }

    /**
     * 播放一次特效。
     * @param isHost 本端是否主播（决定「你的声音」还是「主播的声音」）
     * @param isSelfSender 本端是否送礼人（决定「你 送出了」还是「X 送出」）
     */
    fun show(event: VoiceLoungeCardStore.Event, isHost: Boolean, isSelfSender: Boolean) {
        val role = VoiceChangerData.ROLES.getOrNull(event.card.roleIdx) ?: return
        val sender = event.sender ?: return
        mainColor = if (role.locked) GOLD_MAIN else PURPLE
        val tagText = context.getString(
            if (event.card.premium) R.string.livekit_voicelounge_card_tag_premium else R.string.livekit_voicelounge_card_tag,
        )
        val senderName = sender.userName.ifEmpty { sender.userID }
        senderInitial.text = senderName.take(1)
        senderText.text = if (isSelfSender) {
            context.getString(R.string.livekit_voicelounge_card_effect_sender_self, tagText)
        } else {
            context.getString(R.string.livekit_voicelounge_card_effect_sender, senderName, tagText)
        }
        tag.text = tagText
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (event.card.premium) 11f else 10f)
        tagCrown.visibility = if (event.card.premium) View.VISIBLE else View.GONE
        tagPill.background = tagBackground(if (event.card.premium) TAG_PREMIUM else TAG_STANDARD)
        portrait.setImageResource(role.image)
        roleName.text = role.name
        rolePer.text = role.per
        stroke.background = roundedDrawable(
            Color.TRANSPARENT, CARD_RADIUS, ScreenUtil.dip2px(2.5f),
            if (role.locked) GOLD_MAIN else Color.WHITE,
        )
        if (event.queued) {
            title.text = context.getString(R.string.livekit_voicelounge_card_queue, role.name)
            title.setTextColor(if (role.locked) GOLD_TITLE else PURPLE)
            subtitle.text = context.getString(
                if (isHost) R.string.livekit_voicelounge_card_queue_self else R.string.livekit_voicelounge_card_queue_others,
                event.position, event.waitSeconds,
            )
        } else {
            title.text = context.getString(
                if (isHost) R.string.livekit_voicelounge_card_effect_self else R.string.livekit_voicelounge_card_effect_others,
                role.name,
            )
            title.setTextColor(Color.WHITE)
            subtitle.text = context.getString(
                if (isHost) R.string.livekit_voicelounge_card_effect_tip_self
                else R.string.livekit_voicelounge_card_effect_tip_others,
                VoiceChangerData.CARD_SECONDS,
            )
        }
        startAnimation()
    }

    fun hide() {
        removeCallbacks(hideAction)
        pulse?.cancel()
        pulse = null
        animate().setListener(null).cancel()
        cardFrame.animate().cancel()
        alpha = 1f
        visibility = View.GONE
    }

    private fun startAnimation() {
        removeCallbacks(hideAction)
        animate().setListener(null).cancel()
        pulse?.cancel()
        visibility = View.VISIBLE
        alpha = 0f
        animate().alpha(1f).setDuration(FADE_MS).start()
        cardFrame.scaleX = 0.7f
        cardFrame.scaleY = 0.7f
        cardFrame.animate().scaleX(1f).scaleY(1f).setDuration(420L).setInterpolator(OvershootInterpolator()).start()
        pulse = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = PULSE_MS
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        postDelayed(hideAction, HOLD_MS)
    }

    private fun fadeOut() {
        animate().alpha(0f).setDuration(FADE_MS).setListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                animate().setListener(null)
                if (alpha == 0f) hide()
            }
        }).start()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != View.VISIBLE) return
        val cx = width / 2f
        val cy = column.top + cardFrame.top + cardFrame.height / 2f
        val reach = max(width, height) * 0.62f
        val main = mainColor
        glowPaint.shader = RadialGradient(
            cx, cy, reach,
            intArrayOf(withAlpha(main, 0.75f), withAlpha(main, 0.32f), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, reach, glowPaint)
        drawRings(canvas, cx, cy, main)
    }

    /** 光晕 + 三道圆环由内向外扩散并淡出；颜色区分免费 / 会员角色。 */
    private fun drawRings(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val base = ScreenUtil.dip2px(CARD_HEIGHT_DP).toFloat() * 0.62f
        for (i in 0 until 3) {
            val p = (phase + i / 3f) % 1f
            ringPaint.color = withAlpha(color, 0.55f * (1f - p))
            canvas.drawCircle(cx, cy, base * (1f + p * 0.9f), ringPaint)
        }
    }

    override fun onDetachedFromWindow() {
        hide()
        super.onDetachedFromWindow()
    }

    private fun text(sizeSp: Float, bold: Boolean = false): TextView = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        includeFontPadding = false
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        Color.argb((alpha * 255).toInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    /** 胶囊左下角收成小圆角，其余 9dp（交互原型 `border-radius: 9px 9px 9px 2px`）。 */
    private fun tagBackground(colors: IntArray): GradientDrawable {
        val big = ScreenUtil.dip2px(9f).toFloat()
        val small = ScreenUtil.dip2px(2f).toFloat()
        return GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors).apply {
            cornerRadii = floatArrayOf(big, big, big, big, big, big, small, small)
        }
    }

    private companion object {
        const val CARD_WIDTH_DP = 150f
        const val CARD_HEIGHT_DP = 200f
        val CARD_RADIUS = ScreenUtil.dip2px(16f).toFloat()
        const val PULSE_MS = 2400L
        const val HOLD_MS = 2800L
        const val FADE_MS = 260L
        val GOLD = intArrayOf(Color.parseColor("#ffe2a1"), Color.parseColor("#f0bf6a"))
        val TAG_STANDARD = intArrayOf(Color.parseColor("#ffe08a"), Color.parseColor("#f5a524"))
        val TAG_PREMIUM = intArrayOf(Color.parseColor("#fff1c9"), Color.parseColor("#f5c15a"))
        val GOLD_TITLE = Color.parseColor("#ffe2a1")
        val GOLD_MAIN = Color.parseColor("#ffd15c")
        val PURPLE = Color.parseColor("#9b6bff")
    }
}
