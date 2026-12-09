package com.tencent.qcloud.tuikit.tuicallkit.common

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.tencent.qcloud.tuikit.tuicallkit.R
import kotlin.math.roundToInt

internal object CallKitPermissionDialog {

    private data class Request(val kind: CallKitPermissionKind, val onDismiss: (Boolean) -> Unit)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<Request>()
    private var currentView: View? = null
    private var currentHost: Activity? = null
    private var currentContent: View? = null
    private var currentOnDismiss: ((Boolean) -> Unit)? = null

    val isShowing: Boolean
        get() = currentView != null

    init {
        CallKitContext.addTopActivityObserver { activity ->
            mainHandler.post {
                if (activity == null) {
                    val host = currentHost
                    if (host != null && host.isDestroyed) {
                        detachCurrent()
                        currentOnDismiss?.invoke(true)
                        currentOnDismiss = null
                        presentNextIfNeeded()
                    }
                } else if (activity !is CallKitPermissionActivity) {
                    val host = currentHost
                    if (host != null && host !== activity && (host.isFinishing || host.isDestroyed)) {
                        detachCurrent()
                        currentOnDismiss?.invoke(true)
                        currentOnDismiss = null
                    }
                    presentNextIfNeeded()
                }
            }
        }
    }

    fun show(kind: CallKitPermissionKind, onDismiss: (Boolean) -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { show(kind, onDismiss) }
            return
        }
        queue.addLast(Request(kind, onDismiss))
        presentNextIfNeeded()
    }

    private fun presentNextIfNeeded() {
        val host = currentHost
        if (currentView != null && (host == null || host.isDestroyed || host.isFinishing)) {
            detachCurrent()
            currentOnDismiss?.invoke(true)
            currentOnDismiss = null
        }
        if (currentView != null || queue.isEmpty()) {
            return
        }
        val activity = CallKitContext.topActivity() ?: return
        if (activity is CallKitPermissionActivity || activity.isFinishing || activity.isDestroyed) {
            return
        }
        val request = queue.removeFirst()
        val decor = activity.window.decorView as? ViewGroup ?: run {
            request.onDismiss(true)
            presentNextIfNeeded()
            return
        }
        val content = activity.findViewById<View>(android.R.id.content)
        val dialog = buildView(activity, request.kind) { continueNext ->
            detachCurrent()
            request.onDismiss(continueNext)
            presentNextIfNeeded()
        }
        currentView = dialog
        currentHost = activity
        currentContent = content
        currentOnDismiss = request.onDismiss
        decor.addView(
            dialog,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        if (Build.VERSION.SDK_INT >= 31) {
            val radius = 18 * activity.resources.displayMetrics.density
            content?.setRenderEffect(
                android.graphics.RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
            )
        }
        playEntrance(dialog)
    }

    private fun detachCurrent() {
        val view = currentView ?: return
        if (Build.VERSION.SDK_INT >= 31) {
            currentContent?.setRenderEffect(null)
        }
        (view.parent as? ViewGroup)?.removeView(view)
        currentView = null
        currentHost = null
        currentContent = null
    }

    private fun dp(context: Context, value: Float): Int {
        return (value * context.resources.displayMetrics.density).roundToInt()
    }

    @SuppressLint("SetTextI18n")
    private fun buildView(context: Context, kind: CallKitPermissionKind, onClose: (Boolean) -> Unit): View {
        val brand = ContextCompat.getColor(context, R.color.tuicallkit_brand)
        val textColor = ContextCompat.getColor(context, R.color.tuicallkit_perm_text)
        val root = FrameLayout(context)
        root.isClickable = true
        root.setBackgroundColor(ContextCompat.getColor(context, R.color.tuicallkit_perm_mask))

        val cardWidth = minOf(dp(context, 260f), context.resources.displayMetrics.widthPixels - dp(context, 60f))
        val card = LinearLayout(context)
        card.orientation = LinearLayout.VERTICAL
        card.gravity = Gravity.CENTER_HORIZONTAL
        card.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                ContextCompat.getColor(context, R.color.tuicallkit_perm_card_top),
                ContextCompat.getColor(context, R.color.tuicallkit_perm_card_bottom)
            )
        ).apply {
            cornerRadius = dp(context, 26f).toFloat()
            setStroke(dp(context, 1f), Color.argb(166, 255, 255, 255))
        }
        card.elevation = dp(context, 24f).toFloat()
        card.clipToOutline = true
        card.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(context, 26f).toFloat())
            }
        }
        val cardParams = FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        cardParams.gravity = Gravity.CENTER
        root.addView(card, cardParams)

        val glow = object : View(context) {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas: android.graphics.Canvas) {
                val radius = width / 2f
                paint.shader = RadialGradient(
                    width / 2f, height / 2f, radius,
                    Color.argb(51, Color.red(brand), Color.green(brand), Color.blue(brand)),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
        }
        val glowParams = FrameLayout.LayoutParams(dp(context, 230f), dp(context, 150f))
        glowParams.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        root.addView(glow, 0, glowParams)
        root.post {
            glowParams.topMargin = card.top - dp(context, 66f)
            glow.layoutParams = glowParams
        }

        val badgeContainer = FrameLayout(context)
        val badgeParams = LinearLayout.LayoutParams(dp(context, 70f), dp(context, 70f))
        badgeParams.topMargin = dp(context, 19f)
        card.addView(badgeContainer, badgeParams)
        val halo = View(context)
        halo.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, 26f).toFloat()
            setColor(Color.argb(15, Color.red(brand), Color.green(brand), Color.blue(brand)))
        }
        badgeContainer.addView(halo, FrameLayout.LayoutParams(dp(context, 70f), dp(context, 70f)))
        val badge = FrameLayout(context)
        badge.background = GradientDrawable(
            GradientDrawable.Orientation.BL_TR,
            intArrayOf(
                ContextCompat.getColor(context, R.color.tuicallkit_perm_card_top),
                ContextCompat.getColor(context, R.color.tuicallkit_perm_badge_tint)
            )
        ).apply { cornerRadius = dp(context, 19f).toFloat() }
        val badgeLayout = FrameLayout.LayoutParams(dp(context, 56f), dp(context, 56f))
        badgeLayout.gravity = Gravity.CENTER
        badgeContainer.addView(badge, badgeLayout)
        val icon = ImageView(context)
        val iconRes = when (kind) {
            CallKitPermissionKind.MICROPHONE -> R.drawable.tuicallkit_icon_mic
            CallKitPermissionKind.CAMERA -> R.drawable.tuicallkit_icon_perm_cam
            CallKitPermissionKind.OVERLAY -> R.drawable.tuicallkit_icon_pip
        }
        ContextCompat.getDrawable(context, iconRes)?.let { drawable ->
            val wrapped = DrawableCompat.wrap(drawable.mutate())
            DrawableCompat.setTint(wrapped, brand)
            icon.setImageDrawable(wrapped)
        }
        val iconParams = FrameLayout.LayoutParams(dp(context, 26f), dp(context, 26f))
        iconParams.gravity = Gravity.CENTER
        badge.addView(icon, iconParams)

        val title = TextView(context)
        title.text = context.getString(R.string.tuicallkit_perm_title)
        title.setTextColor(ContextCompat.getColor(context, R.color.tuicallkit_perm_title))
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        title.typeface = typefaceOf(600)
        title.letterSpacing = 0.2f / 17f
        val titleParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        titleParams.topMargin = dp(context, 9f)
        card.addView(title, titleParams)

        val description = TextView(context)
        description.gravity = Gravity.CENTER
        description.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        description.setTextColor(textColor)
        androidx.core.widget.TextViewCompat.setLineHeight(description, dp(context, 13f * 1.72f))
        val descRes = when (kind) {
            CallKitPermissionKind.MICROPHONE -> R.string.tuicallkit_perm_mic_desc
            CallKitPermissionKind.CAMERA -> R.string.tuicallkit_perm_cam_desc
            CallKitPermissionKind.OVERLAY -> R.string.tuicallkit_perm_overlay_desc
        }
        val descFormat = context.getString(descRes)
        val appName = context.applicationInfo.loadLabel(context.packageManager).toString()
        val path = context.getString(R.string.tuicallkit_perm_path, appName)
        val prefix = descFormat.split("%1\$s").firstOrNull().orEmpty()
        val fullText = String.format(descFormat, path)
        val spannable = SpannableString(fullText)
        val start = prefix.length
        if (start + path.length <= fullText.length) {
            spannable.setSpan(ForegroundColorSpan(brand), start, start + path.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            spannable.setSpan(StyleSpan(android.graphics.Typeface.BOLD), start, start + path.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        description.text = spannable
        val descParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        descParams.topMargin = dp(context, 10f)
        descParams.marginStart = dp(context, 22f)
        descParams.marginEnd = dp(context, 22f)
        card.addView(description, descParams)

        val actions = LinearLayout(context)
        actions.orientation = LinearLayout.HORIZONTAL
        val topLine = View(context)
        topLine.setBackgroundColor(ContextCompat.getColor(context, R.color.tuicallkit_perm_line))
        val topLineParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1f))
        val actionsWrapper = FrameLayout(context)
        val wrapperParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 53f))
        wrapperParams.topMargin = dp(context, 22f)
        card.addView(actionsWrapper, wrapperParams)
        actionsWrapper.addView(topLine, topLineParams)
        actionsWrapper.addView(
            actions,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        val confirmRes = if (kind == CallKitPermissionKind.OVERLAY) {
            R.string.tuicallkit_perm_confirm
        } else {
            R.string.tuicallkit_perm_go
        }
        val cancel = makeButton(context, context.getString(R.string.tuicallkit_perm_cancel), textColor, 500, brand)
        val confirm = makeButton(context, context.getString(confirmRes), brand, 600, brand)
        actions.addView(cancel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        val middleLine = View(context)
        middleLine.setBackgroundColor(ContextCompat.getColor(context, R.color.tuicallkit_perm_line))
        actions.addView(middleLine, LinearLayout.LayoutParams(dp(context, 1f), ViewGroup.LayoutParams.MATCH_PARENT))
        actions.addView(confirm, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        cancel.setOnClickListener { onClose(false) }
        confirm.setOnClickListener {
            openSettings(context, kind)
            onClose(true)
        }
        return root
    }

    private fun typefaceOf(weight: Int): android.graphics.Typeface {
        return if (Build.VERSION.SDK_INT >= 28) {
            android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, weight, false)
        } else if (weight >= 600) {
            android.graphics.Typeface.DEFAULT_BOLD
        } else {
            android.graphics.Typeface.DEFAULT
        }
    }

    private fun makeButton(context: Context, text: String, color: Int, weight: Int, brand: Int): TextView {
        val button = TextView(context)
        button.text = text
        button.gravity = Gravity.CENTER
        button.setTextColor(color)
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        button.typeface = typefaceOf(weight)
        val pressed = GradientDrawable().apply {
            setColor(Color.argb(18, Color.red(brand), Color.green(brand), Color.blue(brand)))
        }
        val states = StateListDrawable()
        states.addState(intArrayOf(android.R.attr.state_pressed), pressed)
        states.addState(intArrayOf(), GradientDrawable().apply { setColor(Color.TRANSPARENT) })
        button.background = states
        return button
    }

    private fun openSettings(context: Context, kind: CallKitPermissionKind) {
        try {
            val action = if (kind == CallKitPermissionKind.OVERLAY && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION
            } else {
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS
            }
            val intent = Intent(
                action,
                Uri.fromParts("package", context.packageName, null)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            CallKitLogger.getLogger("CallKitPermissionDialog").warn("open permission settings failed: ${e.message}")
        }
    }

    private fun playEntrance(root: View) {
        val durationScale = Settings.Global.getFloat(
            root.context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
        )
        if (durationScale == 0f) {
            return
        }
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(200).start()
        val group = root as? ViewGroup ?: return
        val card = group.getChildAt(group.childCount - 1) ?: return
        card.translationY = dp(root.context, 12f).toFloat()
        card.scaleX = 0.94f
        card.scaleY = 0.94f
        card.animate()
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(260)
            .setInterpolator(PathInterpolator(0.22f, 1.16f, 0.36f, 1f))
            .start()
    }
}
