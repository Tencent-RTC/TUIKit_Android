package io.trtc.tuikit.chat.uikit.components.room

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatFont
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.applyChatFont
import kotlin.math.roundToInt

internal class ChatMeetingIncomingDialog(
    val host: Activity,
    roomTitle: String,
    private val onAccept: () -> Unit,
    private val onDecline: () -> Unit,
) : Dialog(host, android.R.style.Theme_Material_NoActionBar) {
    private val colors = ChatColorTokens.wechatDark()
    private val fonts = ChatThemeStore.shared(host).themeState.value.fonts
    private val root = FrameLayout(host)
    private val inviter = label("", fonts.summary, colors.textColorSecondary)
    private val name = label(roomTitle, fonts.medium24, colors.textColorButton)
    private val details = label("", fonts.summary, colors.textColorPrimary)
    private val slider = JoinSlider(host, colors, fonts.summary, fonts.medium24, onAccept)
    private val decline = label(host.getString(R.string.demo_meeting_call_decline), fonts.summary, colors.textColorButton)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setCancelable(false)
        root.setBackgroundColor(colors.bgColorOperate)
        val information = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(name, LinearLayout.LayoutParams(-1, -2))
            addView(details, LinearLayout.LayoutParams(-1, -2).apply { topMargin = host.dp(8) })
        }
        val actions = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(slider, LinearLayout.LayoutParams(host.dp(216), host.dp(72)))
            addView(decline, LinearLayout.LayoutParams(-1, host.dp(44)).apply { topMargin = host.dp(32) })
        }
        inviter.maxLines = 2
        name.maxLines = 2
        details.maxLines = 2
        root.addView(inviter, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = host.dp(56) })
        root.addView(information, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = host.dp(168) })
        root.addView(actions, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = host.dp(56) })
        decline.setOnClickListener { onDecline() }
        setContentView(root)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(colors.bgColorOperate))
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            WindowCompat.setDecorFitsSystemWindows(this, false)
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) isNavigationBarContrastEnforced = false
            WindowInsetsControllerCompat(this, decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left + host.dp(24), safe.top, safe.right + host.dp(24), safe.bottom)
            insets
        }
    }

    override fun onStart() {
        super.onStart()
        window?.setLayout(-1, -1)
        ViewCompat.requestApplyInsets(root)
    }

    fun setDetails(caller: String, owner: String, count: Int) {
        inviter.text = if (caller.isBlank()) host.getString(R.string.demo_meeting_call_incoming)
            else host.getString(R.string.demo_meeting_call_inviter_format, caller)
        val parts = listOfNotNull(
            owner.takeIf { it.isNotBlank() }?.let { host.getString(R.string.demo_meeting_call_host_format, it) },
            count.takeIf { it > 0 }?.let { host.getString(R.string.demo_meeting_count_format, it) },
        )
        details.text = parts.joinToString("  ·  ")
        details.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
    }

    fun setResponding(responding: Boolean) {
        slider.setResponding(responding)
        decline.isEnabled = !responding
    }

    private fun label(text: String, font: ChatFont, color: Int) = TextView(host).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextColor(color)
        applyChatFont(font)
    }
}

private class JoinSlider(
    context: Context,
    private val colors: ChatColorTokens,
    labelFont: ChatFont,
    arrowFont: ChatFont,
    private val onAccept: () -> Unit,
) : FrameLayout(context) {
    private val inset = context.dp(4)
    private val thumbSize = context.dp(64)
    private val label = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextColor(colors.textColorButton)
        applyChatFont(labelFont)
        maxLines = 2
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val thumb = TextView(context).apply {
        text = "➜"
        gravity = Gravity.CENTER
        setTextColor(colors.textColorButton)
        applyChatFont(arrowFont)
        background = roundFill(colors.buttonColorAccept, thumbSize / 2f)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private var startX = 0f
    private var dragging = false
    private val travel: Float get() = (width - thumbSize - inset * 2).coerceAtLeast(0).toFloat()

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        isClickable = true
        isFocusable = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        background = roundFill(colors.bgColorBubbleReciprocal, context.dp(36).toFloat())
        addView(label, LayoutParams(-1, -1).apply { leftMargin = thumbSize + inset * 2; rightMargin = inset })
        addView(thumb, LayoutParams(thumbSize, thumbSize, Gravity.LEFT or Gravity.CENTER_VERTICAL).apply { leftMargin = inset })
        setTitle(R.string.demo_meeting_call_slide)
    }

    private fun setTitle(resource: Int) {
        label.setText(resource)
        contentDescription = label.text
    }

    fun setResponding(responding: Boolean) {
        isEnabled = !responding
        thumb.animate().cancel()
        label.animate().cancel()
        thumb.translationX = 0f
        thumb.visibility = if (responding) View.INVISIBLE else View.VISIBLE
        label.alpha = 1f
        label.layoutParams = (label.layoutParams as LayoutParams).apply {
            leftMargin = if (responding) inset else thumbSize + inset * 2
        }
        setTitle(if (responding) R.string.demo_meeting_joining else R.string.demo_meeting_call_slide)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Button"
    }

    override fun performClick(): Boolean {
        if (!isEnabled) return false
        super.performClick()
        onAccept()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || travel <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (event.x !in inset.toFloat()..(inset + thumbSize).toFloat()) return false
                thumb.animate().cancel()
                label.animate().cancel()
                startX = event.rawX
                dragging = true
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                thumb.translationX = (event.rawX - startX).coerceIn(0f, travel)
                label.alpha = 1f - thumb.translationX / travel
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                val accepted = event.actionMasked == MotionEvent.ACTION_UP && event.rawX - startX >= travel * 0.8f
                thumb.animate().translationX(if (accepted) travel else 0f).setDuration(180).start()
                label.animate().alpha(if (accepted) 0f else 1f).setDuration(180).start()
                if (accepted) performClick()
            }
        }
        return true
    }
}

private fun Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

private fun roundFill(color: Int, radius: Float) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
}
