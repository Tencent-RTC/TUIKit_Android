package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.theme.LiveTheme
import com.trtc.uikit.livekit.common.theme.ScreenUtil
import com.trtc.uikit.livekit.voicelounge.MATCH
import com.trtc.uikit.livekit.voicelounge.WRAP
import com.trtc.uikit.livekit.voicelounge.clipOval
import com.trtc.uikit.livekit.voicelounge.dp
import com.trtc.uikit.livekit.voicelounge.frameParams
import com.trtc.uikit.livekit.voicelounge.gradientDrawable
import com.trtc.uikit.livekit.voicelounge.linearParams
import com.trtc.uikit.livekit.voicelounge.ovalDrawable
import com.trtc.uikit.livekit.voicelounge.setPressAlpha
import com.trtc.uikit.livekit.voicelounge.voiceLoungeText
import com.trtc.uikit.livekit.voicelounge.whiteAlpha
import kotlin.math.abs

/**
 * 主播端魔音卡浮窗（设计稿 5 / 6）。
 *
 * 第一行：左侧角色立绘圆形头像，居中「你现在是「撒娇女」」，第二行「小狮子 送的魔音卡」，
 * 右侧紫色倒计时环内嵌剩余秒数，× 将浮窗收起为可重新打开的倒计时胶囊。
 * 第二行区：有排队卡时先显示「下一位 [头像] 男主播 · 小狮子 送」，最后一行灰色操作提示。
 * 浮窗自己不持有时钟，秒数与排队全部来自宿主每秒传入的 [VoiceChangerCardQueue.Snapshot]。
 */
internal class VoiceLoungeCardOverlay(context: Context) : FrameLayout(context) {
    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.parseColor("#f218141f"), Color.parseColor("#f21d1728")),
        ).apply {
            cornerRadius = ScreenUtil.dip2px(18f).toFloat()
            setStroke(ScreenUtil.dip2px(1f), Color.parseColor("#33ffffff"))
        }
    }
    private val topRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val avatar = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = ovalDrawable(Color.parseColor("#1a1420"))
        clipOval()
    }
    private val textCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val titleText = voiceLoungeText(context, LiveTheme.TextRole.PROMINENT, LiveTheme.TextTone.PRIMARY).apply {
        setTextColor(Color.WHITE)
        maxLines = 1
    }
    private val fromText = voiceLoungeText(context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.SECONDARY).apply {
        maxLines = 1
    }
    private val compactButton = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ScreenUtil.dip2px(6f), 0, ScreenUtil.dip2px(10f), 0)
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#f218141f"))
            cornerRadius = ScreenUtil.dip2px(16f).toFloat()
            setStroke(ScreenUtil.dip2px(1f), whiteAlpha(0.2f))
        }
        visibility = View.GONE
        setPressAlpha()
    }
    private val compactAvatar = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipOval()
    }
    private val compactText = voiceLoungeText(context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.PRIMARY).apply {
        setTextColor(Color.WHITE)
        maxLines = 1
    }
    private val countdown = CountdownRing(context)
    private val close = TextView(context).apply {
        text = "×"
        setTextColor(whiteAlpha(0.55f))
        textSize = 20f
        gravity = Gravity.CENTER
        setPressAlpha()
    }
    private val nextRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val nextAvatar = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipOval()
        visibility = View.GONE
    }
    private val nextText = voiceLoungeText(context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.SECONDARY).apply {
        maxLines = 1
    }
    private val hintText = voiceLoungeText(context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.SECONDARY).apply {
        setTextColor(whiteAlpha(0.45f))
        maxLines = 2
    }

    init {
        visibility = View.GONE
        addView(card, frameParams(MATCH, WRAP))
        card.addView(topRow, linearParams(MATCH, WRAP))
        topRow.addView(avatar, linearParams(context.dp(36), context.dp(36), end = context.dp(10)))
        topRow.addView(textCol, linearParams(0, WRAP, 1f))
        textCol.addView(titleText, linearParams(WRAP, WRAP))
        textCol.addView(fromText, linearParams(WRAP, WRAP, top = context.dp(2)))
        topRow.addView(countdown, linearParams(context.dp(44), context.dp(44), start = context.dp(8)))
        topRow.addView(close, linearParams(context.dp(24), context.dp(24), start = context.dp(6)))
        card.addView(nextRow, linearParams(MATCH, WRAP, top = context.dp(8)))
        nextRow.addView(nextAvatar, linearParams(context.dp(18), context.dp(18), end = context.dp(6)))
        nextRow.addView(nextText, linearParams(0, WRAP, 1f))
        card.addView(hintText, linearParams(MATCH, WRAP, top = context.dp(2)))

        val compactSize = ScreenUtil.dip2px(22f)
        addView(compactButton, frameParams(WRAP, ScreenUtil.dip2px(32f), Gravity.TOP or Gravity.RIGHT))
        compactButton.addView(compactAvatar, linearParams(compactSize, compactSize, end = ScreenUtil.dip2px(6f)))
        compactButton.addView(compactText, linearParams(WRAP, WRAP))
        close.setOnClickListener { setCollapsed(true) }
        compactButton.setOnClickListener { setCollapsed(false) }
    }

    /** 每秒刷新；卡为空时自动隐藏。 */
    fun update(snapshot: VoiceChangerCardQueue.Snapshot, senderName: String) {
        val current = snapshot.card
        if (current == null) {
            hide()
            return
        }
        val role = VoiceChangerData.ROLES.getOrNull(current.roleIdx)
        if (role == null) {
            hide()
            return
        }
        val from = senderName.ifEmpty { current.senderName }
        if (avatar.tag != role.id) {
            avatar.tag = role.id
            val bmp = VoicePortrait.avatar(context, role.image)
            if (bmp != null) {
                avatar.setImageBitmap(bmp)
                compactAvatar.setImageBitmap(bmp)
            } else {
                avatar.setImageResource(role.image)
                compactAvatar.setImageResource(role.image)
            }
        }
        compactText.text = "${role.name} · ${snapshot.left}s"
        titleText.text = context.getString(R.string.livekit_voicelounge_card_living, role.name)
        fromText.text = context.getString(R.string.livekit_voicelounge_card_from, from)
        countdown.setSecondsLeft(snapshot.left, snapshot.total)
        hintText.text = context.getString(R.string.livekit_voicelounge_card_hint, role.name)

        val next = snapshot.next
        val nextRole = next?.let { VoiceChangerData.ROLES.getOrNull(it.roleIdx) }
        val showNext = next != null && nextRole != null
        nextRow.visibility = if (showNext) View.VISIBLE else View.GONE
        if (next != null && nextRole != null) {
            if (nextAvatar.tag != nextRole.id) {
                nextAvatar.tag = nextRole.id
                nextAvatar.setImageResource(nextRole.image)
            }
            nextText.text = context.getString(
                R.string.livekit_voicelounge_card_next,
                nextRole.name,
                next.senderName.ifEmpty { from },
            )
        }
        visibility = View.VISIBLE
    }

    fun hide() {
        visibility = View.GONE
    }

    private fun setCollapsed(collapsed: Boolean) {
        card.visibility = if (collapsed) View.INVISIBLE else View.VISIBLE
        compactButton.visibility = if (collapsed) View.VISIBLE else View.GONE
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (compactButton.visibility == View.VISIBLE && event.actionMasked == MotionEvent.ACTION_DOWN && (event.x < compactButton.left || event.x >= compactButton.right || event.y < compactButton.top || event.y >= compactButton.bottom)) return false
        return super.dispatchTouchEvent(event)
    }

    /** 拖动范围（translationY），由宿主按头部与底栏位置给出；不设置时不限制。 */
    var dragRange: (() -> ClosedFloatingPointRange<Float>)? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawY = 0f
    private var startTranslationY = 0f
    private var dragging = false

    /** 宿主重新排布浮窗后调用，把拖过的位置收回可拖范围内。 */
    fun clampDrag() {
        val clamped = clampTranslation(translationY)
        if (clamped != translationY) translationY = clamped
    }

    private fun clampTranslation(value: Float): Float {
        val range = dragRange?.invoke() ?: return value
        return value.coerceIn(range.start, range.endInclusive)
    }

    // 像点赞按钮一样可拖：超过触摸阈值才接管，轻点 × 仍按点击处理。
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        trackDrag(event)
        return dragging
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        trackDrag(event)
        return true
    }

    private fun trackDrag(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawY = event.rawY
                startTranslationY = translationY
                dragging = false
            }

            MotionEvent.ACTION_MOVE -> {
                val dy = event.rawY - downRawY
                if (!dragging && abs(dy) > touchSlop) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) translationY = clampTranslation(startTranslationY + dy)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
    }

    /** 卡全部结束时恢复新一轮的初始展开状态。 */
    fun reset() {
        setCollapsed(false)
        hide()
    }

    override fun onDetachedFromWindow() {
        hide()
        super.onDetachedFromWindow()
    }

    /** 紫色倒计时环：剩余比例从 12 点顺时针收缩，读完 30 秒归零；最后 10 秒转暖橙。 */
    private class CountdownRing(context: Context) : View(context) {
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ScreenUtil.dip2px(2.5f).toFloat()
            color = whiteAlpha(0.18f)
        }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ScreenUtil.dip2px(2.5f).toFloat()
            strokeCap = Paint.Cap.ROUND
            color = Color.parseColor("#a78bfa")
        }
        private val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
        private var left = 0
        private var total = 0
        private val smooth = CardRingProgress { invalidate() }
        private val oval = RectF()

        init {
            number.textSize = ScreenUtil.dip2px(15f).toFloat()
            number.color = Color.WHITE
        }

        fun setSecondsLeft(secondsLeft: Int, totalSeconds: Int) {
            val left = secondsLeft.coerceAtLeast(0)
            if (left == this.left && totalSeconds == total) return
            this.left = left
            total = totalSeconds
            arc.color = if (left in 1..10) Color.parseColor("#ff9f43") else Color.parseColor("#a78bfa")
            smooth.update(left, totalSeconds)
            invalidate()
        }

        override fun onDetachedFromWindow() {
            smooth.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val inset = arc.strokeWidth / 2f
            oval.set(inset, inset, width - inset, height - inset)
            canvas.drawArc(oval, 0f, 360f, false, track)
            val progress = smooth.value
            if (progress > 0f) canvas.drawArc(oval, -90f, 360f * progress, false, arc)
            val baseline = height / 2f - (number.descent() + number.ascent()) / 2f
            canvas.drawText(left.toString(), width / 2f, baseline, number)
        }
    }
}

/**
 * 魔音卡倒计时环的连续进度：宿主每秒给一次剩余秒数，这里从当前显示值线性收缩到下一秒的比例，
 * 1 秒一段首尾相接，看起来是匀速转动而不是逐秒跳格；新卡或同卡累加时直接跳到新比例。
 */
internal class CardRingProgress(private val onFrame: () -> Unit) {
    var value = 0f
        private set
    private var animator: ValueAnimator? = null

    fun update(secondsLeft: Int, totalSeconds: Int) {
        if (totalSeconds <= 0 || secondsLeft <= 0) {
            cancel()
            value = 0f
            onFrame()
            return
        }
        val now = (secondsLeft.toFloat() / totalSeconds).coerceIn(0f, 1f)
        val target = ((secondsLeft - 1).toFloat() / totalSeconds).coerceIn(0f, 1f)
        val from = if (now > value + JUMP_EPSILON) now else value
        animator?.cancel()
        value = from
        animator = ValueAnimator.ofFloat(from, target).apply {
            duration = STEP_MS
            interpolator = LinearInterpolator()
            addUpdateListener {
                value = it.animatedValue as Float
                onFrame()
            }
            start()
        }
        onFrame()
    }

    fun cancel() {
        animator?.cancel()
        animator = null
    }

    private companion object {
        const val STEP_MS = 1000L
        const val JUMP_EPSILON = 0.02f
    }
}
