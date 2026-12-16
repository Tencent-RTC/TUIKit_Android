package com.tencent.qcloud.tuikit.tuicallkit.call.callview.overlays

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.tencent.qcloud.tuikit.tuicallkit.R
import com.tencent.qcloud.tuikit.tuicallkit.call.CallKitConfig
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitContactLoader
import com.tencent.qcloud.tuikit.tuicallkit.common.IOS_BOTTOM_SAFE_AREA_DP
import com.tencent.qcloud.tuikit.tuicallkit.common.dp
import io.trtc.tuikit.atomicxcore.api.call.CallMediaType
import io.trtc.tuikit.atomicxcore.api.call.CallStore
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal class CallIdentityOverlay(
    context: Context,
    private val mode: Mode,
) : FrameLayout(context) {

    enum class Mode { Calling, Ringing }

    var onAccept: (() -> Unit)? = null
    var onReject: (() -> Unit)? = null

    private val avatarRing = View(context)
    private val avatarImage = ImageView(context)
    private val nameLabel = TextView(context)
    private val statusLabel = TextView(context)
    private val kickerLabel = TextView(context)
    private val othersStack = LinearLayout(context)
    private val othersColumn = LinearLayout(context)
    private val centerColumn = LinearLayout(context)
    private val identitySlot = View(context)
    private val actionColumns = mutableListOf<Pair<View, Int>>()
    private var avatarRadiusDp = AVATAR_RADIUS_DP
    private var avatarSize = 0
    private var nameOffsetDp = 0f
    private var transitionFromAnchor: Float? = null
    private var transitionProgress = 0f
    private var pulseAnimator: ObjectAnimator? = null
    private var subscribeJob: Job? = null
    private var hasConnected = false
    private var othersLoadToken = 0
    private var bottomInset = IOS_BOTTOM_SAFE_AREA_DP.dp(context)

    init {
        clipChildren = false
        clipToPadding = false
        setupIdentity()
        if (mode == Mode.Calling) {
            setupCalling()
        } else {
            setupRinging()
            startPulse()
        }
    }

    fun setName(name: String) {
        nameLabel.text = name
    }

    fun setAvatar(bitmap: Bitmap) {
        avatarImage.setImageBitmap(bitmap)
    }

    fun enterMultiMode() {
        stopPulse()
        if (mode == Mode.Calling) {
            isVisible = false
        } else {
            listOf(avatarRing, avatarImage, nameLabel).forEach { it.isVisible = false }
        }
    }

    fun transitionToConnected(audioOneToOne: Boolean) {
        hasConnected = true
        stopPulse()
        if (!audioOneToOne) {
            animate().alpha(0f).setDuration(TRANSITION_MS).withEndAction {
                isVisible = false
                alpha = 1f
            }.start()
            return
        }

        val chrome = if (mode == Mode.Calling) {
            listOf(statusLabel)
        } else {
            listOf(kickerLabel, othersColumn) + actionColumns.map { it.first }
        }
        chrome.forEach { view ->
            view.animate().alpha(0f).setDuration(TRANSITION_MS).withEndAction {
                view.isVisible = false
                view.alpha = 1f
            }.start()
        }
        avatarRing.animate().alpha(1f).setDuration(TRANSITION_MS).start()

        transitionFromAnchor = restingAnchorY()
        val fromSize = avatarSize
        val toSize = CONNECTED_AVATAR_DP.dp(context)
        val fromNameOffset = nameOffsetDp
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = TRANSITION_MS
            addUpdateListener {
                val fraction = it.animatedValue as Float
                transitionProgress = fraction
                nameOffsetDp = fromNameOffset + (CALLING_NAME_OFFSET_DP - fromNameOffset) * fraction
                avatarRadiusDp = AVATAR_RADIUS_DP + (CONNECTED_RADIUS_DP - AVATAR_RADIUS_DP) * fraction
                applyAvatarSize((fromSize + (toSize - fromSize) * fraction).toInt())
                avatarImage.invalidateOutline()
            }
            start()
        }
    }

    fun reload() {
        if (mode != Mode.Ringing || hasConnected) {
            return
        }
        val state = CallStore.shared.observerState
        val call = state.activeCall.value
        val inviterID = call.inviterId
        if (inviterID.isEmpty()) {
            return
        }
        val base = context.getString(
            if (call.mediaType == CallMediaType.Video) R.string.tuicallkit_incoming_video
            else R.string.tuicallkit_incoming_audio
        )
        kickerLabel.text = if (CallKitConfig.shared.enableMuteMode) {
            base + context.getString(R.string.tuicallkit_incoming_muted_suffix)
        } else {
            base
        }

        val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
            .ifEmpty { state.selfInfo.value.id }
        val participantIds = LinkedHashSet<String>().apply {
            state.allParticipants.value.forEach { add(it.id) }
            addAll(call.inviteeIds)
        }
        val others = participantIds.filter { it.isNotEmpty() && it != selfID && it != inviterID }
        val isMulti = call.chatGroupId.isNotEmpty() || call.inviteeIds.size > 1
        val showOthers = isMulti && others.isNotEmpty()
        kickerLabel.isVisible = !showOthers
        othersColumn.isVisible = showOthers
        val loadToken = ++othersLoadToken
        if (showOthers) {
            loadOthers(others, loadToken)
        }
        centerColumn.post { centerRingingColumn() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (mode != Mode.Ringing) {
            return
        }
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main + SupervisorJob()).launch {
            launch {
                CallStore.shared.observerState.allParticipants
                    .map { list -> list.map { it.id } }
                    .distinctUntilChanged()
                    .collect { reload() }
            }
            launch {
                CallStore.shared.observerState.activeCall.collect { reload() }
            }
        }
    }

    override fun onDetachedFromWindow() {
        subscribeJob?.cancel()
        subscribeJob = null
        othersLoadToken++
        stopPulse()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (mode == Mode.Ringing) {
            centerRingingColumn()
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        layoutIdentity()
        val centerX = width / 2
        for ((column, offsetDp) in actionColumns) {
            val columnLeft = centerX + offsetDp.dp(context) - column.measuredWidth / 2
            column.layout(columnLeft, column.top, columnLeft + column.measuredWidth, column.bottom)
        }
    }

    private fun restingAnchorY(): Float {
        return if (mode == Mode.Calling) {
            height / 2f - CONNECTED_ANCHOR_OFFSET_DP.dp(context)
        } else {
            centerColumn.top + identitySlot.top + identitySlot.height / 2f
        }
    }

    private fun currentAnchorY(): Float {
        val from = transitionFromAnchor ?: return restingAnchorY()
        val to = height / 2f - CONNECTED_ANCHOR_OFFSET_DP.dp(context)
        return from + (to - from) * transitionProgress
    }

    private fun layoutIdentity() {
        val centerX = width / 2
        val anchorY = currentAnchorY()
        val avatarCenterY = anchorY - AVATAR_ABOVE_ANCHOR_DP.dp(context)

        val avatarTop = (avatarCenterY - avatarImage.measuredHeight / 2f).toInt()
        val avatarLeft = centerX - avatarImage.measuredWidth / 2
        avatarImage.layout(avatarLeft, avatarTop, avatarLeft + avatarImage.measuredWidth, avatarTop + avatarImage.measuredHeight)

        val ringTop = (avatarCenterY - avatarRing.measuredHeight / 2f).toInt()
        val ringLeft = centerX - avatarRing.measuredWidth / 2
        avatarRing.layout(ringLeft, ringTop, ringLeft + avatarRing.measuredWidth, ringTop + avatarRing.measuredHeight)

        val density = resources.displayMetrics.density
        val nameTop = (anchorY + nameOffsetDp * density - nameLabel.measuredHeight / 2f).toInt()
        val nameLeft = centerX - nameLabel.measuredWidth / 2
        nameLabel.layout(nameLeft, nameTop, nameLeft + nameLabel.measuredWidth, nameTop + nameLabel.measuredHeight)

        if (mode == Mode.Calling) {
            val statusTop = nameLabel.bottom + STATUS_GAP_DP.dp(context)
            val statusLeft = centerX - statusLabel.measuredWidth / 2
            statusLabel.layout(statusLeft, statusTop, statusLeft + statusLabel.measuredWidth, statusTop + statusLabel.measuredHeight)
        }
    }

    private fun setupIdentity() {
        avatarRing.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(RING_COLOR)
        }
        avatarRing.alpha = 0f

        avatarImage.scaleType = ImageView.ScaleType.CENTER_CROP
        avatarImage.setImageResource(R.drawable.tuicallkit_default_avatar)
        avatarImage.clipToOutline = true
        avatarImage.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, avatarRadiusDp * view.resources.displayMetrics.density)
            }
        }

        nameLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        nameLabel.setTextColor(ContextCompat.getColor(context, android.R.color.white))
        nameLabel.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        nameLabel.gravity = Gravity.CENTER
        nameLabel.maxLines = 1
        nameLabel.ellipsize = TextUtils.TruncateAt.END
    }

    private fun installIdentity(avatarSizeDp: Int, nameOffset: Float) {
        addView(avatarRing, LayoutParams(0, 0))
        addView(avatarImage, LayoutParams(0, 0))
        val nameParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        nameParams.marginStart = NAME_SIDE_MARGIN_DP.dp(context)
        nameParams.marginEnd = NAME_SIDE_MARGIN_DP.dp(context)
        addView(nameLabel, nameParams)
        nameOffsetDp = nameOffset
        applyAvatarSize(avatarSizeDp.dp(context))
    }

    private fun applyAvatarSize(size: Int) {
        avatarSize = size
        val ring = size + RING_EXTRA_DP.dp(context)
        avatarImage.layoutParams = avatarImage.layoutParams.apply {
            width = size
            height = size
        }
        avatarRing.layoutParams = avatarRing.layoutParams.apply {
            width = ring
            height = ring
        }
    }

    private fun setupCalling() {
        statusLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        statusLabel.setTextColor(ContextCompat.getColor(context, R.color.tuicallkit_audio_state_text))
        statusLabel.gravity = Gravity.CENTER
        statusLabel.setText(R.string.tuicallkit_call_calling)

        installIdentity(CALLING_AVATAR_DP, CALLING_NAME_OFFSET_DP)
        addView(statusLabel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    private fun setupRinging() {
        val isVideo = CallStore.shared.observerState.activeCall.value.mediaType == CallMediaType.Video
        if (isVideo) {
            addView(PreviewShadeView(context), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        kickerLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        kickerLabel.setTextColor(ContextCompat.getColor(context, R.color.tuicallkit_text_on_dark_secondary))
        kickerLabel.gravity = Gravity.CENTER

        val othersTitleLabel = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(ContextCompat.getColor(context, R.color.tuicallkit_text_on_dark_secondary))
            gravity = Gravity.CENTER
            maxLines = 1
            text = context.getString(R.string.tuicallkit_incoming_others_title)
        }
        othersStack.orientation = LinearLayout.HORIZONTAL
        othersStack.gravity = Gravity.CENTER_VERTICAL
        othersColumn.orientation = LinearLayout.VERTICAL
        othersColumn.gravity = Gravity.CENTER_HORIZONTAL
        othersColumn.isVisible = false
        othersColumn.addView(othersTitleLabel, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        val stackParams = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        stackParams.topMargin = 12.dp(context)
        othersColumn.addView(othersStack, stackParams)

        val slotParams = LinearLayout.LayoutParams(RINGING_AVATAR_DP.dp(context), RINGING_SLOT_DP.dp(context))
        val kickerParams = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        kickerParams.topMargin = 12.dp(context)
        val othersParams = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        othersParams.topMargin = 12.dp(context)
        centerColumn.orientation = LinearLayout.VERTICAL
        centerColumn.gravity = Gravity.CENTER_HORIZONTAL
        centerColumn.addView(identitySlot, slotParams)
        centerColumn.addView(kickerLabel, kickerParams)
        centerColumn.addView(othersColumn, othersParams)
        val centerParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL)
        centerParams.marginStart = 28.dp(context)
        centerParams.marginEnd = 28.dp(context)
        addView(centerColumn, centerParams)
        centerColumn.post { centerRingingColumn() }

        installIdentity(RINGING_AVATAR_DP, RINGING_NAME_OFFSET_DP)

        val reject = makeActionColumn(
            R.color.tuicallkit_call_red,
            R.drawable.tuicallkit_icon_reject,
            tinted = false,
            R.string.tuicallkit_incoming_reject
        ) { onReject?.invoke() }
        val accept = makeActionColumn(
            R.color.tuicallkit_call_green,
            if (isVideo) R.drawable.tuicallkit_icon_video_glyph else R.drawable.tuicallkit_icon_accept,
            tinted = isVideo,
            R.string.tuicallkit_incoming_accept
        ) { onAccept?.invoke() }
        for ((column, offsetDp) in listOf(reject to -ACTION_OFFSET_DP, accept to ACTION_OFFSET_DP)) {
            val params = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
            params.bottomMargin = ACTION_BOTTOM_DP.dp(context) + bottomInset
            addView(column, params)
            actionColumns.add(column to offsetDp)
        }

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            bottomInset = maxOf(insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom, IOS_BOTTOM_SAFE_AREA_DP.dp(context))
            for ((column, _) in actionColumns) {
                (column.layoutParams as LayoutParams).bottomMargin = ACTION_BOTTOM_DP.dp(context) + bottomInset
            }
            requestLayout()
            insets
        }
    }

    private fun makeActionColumn(colorRes: Int, iconRes: Int, tinted: Boolean, labelRes: Int, action: () -> Unit): LinearLayout {
        val button = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(context, colorRes))
            }
            clipToOutline = true
            val icon = ImageView(context).apply {
                setImageResource(iconRes)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            if (tinted) {
                icon.setColorFilter(ContextCompat.getColor(context, android.R.color.white))
                addView(icon, LayoutParams(24.dp(context), 24.dp(context), Gravity.CENTER))
            } else {
                addView(icon, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }
            setOnClickListener { action() }
        }
        val label = TextView(context).apply {
            setText(labelRes)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(ContextCompat.getColor(context, R.color.tuicallkit_incoming_action_text))
            gravity = Gravity.CENTER
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val buttonSize = 60.dp(context)
            addView(button, LinearLayout.LayoutParams(buttonSize, buttonSize))
            val labelParams = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            labelParams.topMargin = 8.dp(context)
            addView(label, labelParams)
        }
    }

    private fun centerRingingColumn() {
        if (height <= 0 || hasConnected) {
            return
        }
        val params = centerColumn.layoutParams as LayoutParams
        val target = (height * 0.84f / 2f - centerColumn.measuredHeight / 2f).toInt().coerceAtLeast(0)
        if (params.topMargin != target) {
            params.topMargin = target
            centerColumn.layoutParams = params
        }
    }

    private fun startPulse() {
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(
            avatarImage,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.05f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.05f)
        ).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
    }

    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        avatarImage.scaleX = 1f
        avatarImage.scaleY = 1f
    }

    private fun loadOthers(userIDs: List<String>, loadToken: Int) {
        othersStack.removeAllViews()
        for (index in userIDs.indices) {
            val imageView = ImageView(context).apply {
                setImageResource(R.drawable.tuicallkit_default_avatar)
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, 10f.dp(context).toFloat())
                    }
                }
            }
            val container = FrameLayout(context).apply {
                elevation = 5f.dp(context).toFloat()
            }
            container.addView(imageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            val size = 36.dp(context)
            val params = LinearLayout.LayoutParams(size, size)
            params.marginEnd = if (index < userIDs.size - 1) 8.dp(context) else 0
            othersStack.addView(container, params)
        }
        CallKitContactLoader.load(userIDs) { userID, _, _, bitmap ->
            if (loadToken != othersLoadToken) {
                return@load
            }
            val index = userIDs.indexOf(userID)
            if (bitmap == null || index < 0 || index >= othersStack.childCount) {
                return@load
            }
            val container = othersStack.getChildAt(index) as? FrameLayout
            (container?.getChildAt(0) as? ImageView)?.setImageBitmap(bitmap)
        }
    }

    private class PreviewShadeView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            paint.shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                intArrayOf(0x6B000000, 0x2E000000, 0xCC000000.toInt()),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
    }

    private companion object {
        const val CALLING_AVATAR_DP = 100
        const val RINGING_AVATAR_DP = 96
        const val CONNECTED_AVATAR_DP = 96
        const val RING_EXTRA_DP = 20
        const val RINGING_SLOT_DP = 132
        const val CONNECTED_ANCHOR_OFFSET_DP = 82
        const val AVATAR_ABOVE_ANCHOR_DP = 18
        const val CALLING_NAME_OFFSET_DP = 56f
        const val RINGING_NAME_OFFSET_DP = 54f
        const val NAME_SIDE_MARGIN_DP = 24
        const val STATUS_GAP_DP = 12
        const val AVATAR_RADIUS_DP = 16f
        const val CONNECTED_RADIUS_DP = 48f
        const val ACTION_OFFSET_DP = 88
        const val ACTION_BOTTOM_DP = 28
        const val RING_COLOR = 0x0AFFFFFF
        const val TRANSITION_MS = 250L
    }
}
