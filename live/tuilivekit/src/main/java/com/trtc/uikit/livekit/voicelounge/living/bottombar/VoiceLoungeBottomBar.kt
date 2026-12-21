package com.trtc.uikit.livekit.voicelounge.living.bottombar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.widget.TextViewCompat
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.theme.LiveText
import com.trtc.uikit.livekit.common.theme.LiveTheme
import com.trtc.uikit.livekit.common.theme.ScreenUtil
import com.trtc.uikit.livekit.voicelounge.MATCH
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeBag
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeFont
import com.trtc.uikit.livekit.voicelounge.WRAP
import com.trtc.uikit.livekit.voicelounge.addTo
import com.trtc.uikit.livekit.voicelounge.blackAlpha
import com.trtc.uikit.livekit.voicelounge.dp
import com.trtc.uikit.livekit.voicelounge.frameParams
import com.trtc.uikit.livekit.voicelounge.linearParams
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeLivingActions
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeRole
import com.trtc.uikit.livekit.voicelounge.living.coguest.VoiceLoungeCoGuestManagePanel
import com.trtc.uikit.livekit.voicelounge.living.seat.VoiceLoungeSeatStore
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.CardRingProgress
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceChangerAIEngine
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceChangerData
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceChangerData.Voice
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceFace
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceLoungeVoiceChangerPanel
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoicePortrait
import com.trtc.uikit.livekit.voicelounge.ovalDrawable
import com.trtc.uikit.livekit.voicelounge.roundedDrawable
import com.trtc.uikit.livekit.voicelounge.setPressAlpha
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeColor
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeSkin
import com.trtc.uikit.livekit.voicelounge.voiceLoungeText
import io.trtc.tuikit.atomicxcore.api.live.CoGuestStore

internal class VoiceLoungeBottomBar(
    context: Context,
    private val liveID: String,
    private val seatStore: VoiceLoungeSeatStore,
    private val livingActions: VoiceLoungeLivingActions,
) : FrameLayout(context) {
    var onComment: (() -> Unit)? = null
    var onLike: (() -> Unit)? = null
    var onGift: (() -> Unit)? = null
    var onAudioEffects: (() -> Unit)? = null
    var onBackgroundMusic: (() -> Unit)? = null
    var onAudienceCoMic: (() -> Unit)? = null

    /** 变声玩法：应用后本端麦位头像换成角色立绘 / 声纹封面（null 恢复）。 */
    var onVoiceAvatar: ((Bitmap?) -> Unit)? = null

    /** 变声玩法：应用后主播麦位名字下方显示变声名（null 恢复隐藏，仅主播使用）。 */
    var onVoiceName: ((String?) -> Unit)? = null

    val role: VoiceLoungeRole = seatStore.role
    private val bag = VoiceLoungeBag()
    private val coGuestManagePanel by lazy { VoiceLoungeCoGuestManagePanel(context, seatStore) }
    var onGiftSettings: (() -> Unit)? = null
    private val morePanelDelegate = lazy {
        VoiceLoungeLivingMorePanel(context, seatStore.settings, livingActions, role).apply {
            onComment = { this@VoiceLoungeBottomBar.onComment?.invoke() }
            onBackgroundMusic = { this@VoiceLoungeBottomBar.onBackgroundMusic?.invoke() }
            onAudioEffects = { this@VoiceLoungeBottomBar.onAudioEffects?.invoke() }
            onGiftSettings = { this@VoiceLoungeBottomBar.onGiftSettings?.invoke() }
        }
    }
    private val morePanel by morePanelDelegate

    fun cancelGiftSettingsLaunch() {
        if (morePanelDelegate.isInitialized()) morePanel.cancelGiftSettingsLaunch()
    }

    // 变声面板较重：不点「变声」就不创建（对标设计稿「不点变声不建 DOM」）。
    private var voiceChangerPanel: VoiceLoungeVoiceChangerPanel? = null
    private var hidesUnsupportedVoiceNotice = false

    fun applySkin(skin: VoiceLoungeSkin) {
        voiceChangerPanel?.applySkin(skin)
    }

    fun resetUnsupportedVoiceNotice() {
        hidesUnsupportedVoiceNotice = false
    }

    private var hostCoMicButton: CoMicButton? = null
    private var hostMuteButton: ActionButton? = null
    private var hostVoiceButton: VoiceChangeButton? = null
    private var audienceVoiceButton: AudienceCircleButton? = null
    private var audienceCoMicButton: AudienceCircleButton? = null
    private var audienceInputPill: View? = null
    private var audienceWasOnSeat = false

    private fun voiceChangerPanel(): VoiceLoungeVoiceChangerPanel = voiceChangerPanel ?: VoiceLoungeVoiceChangerPanel(
        context,
        hidesUnsupportedVoiceNotice = { hidesUnsupportedVoiceNotice },
        onHideUnsupportedVoiceNotice = { hidesUnsupportedVoiceNotice = true },
    ).apply {
        onApplyVoice = {
            if (role == VoiceLoungeRole.HOST) {
                hostVoiceButton?.showVoice(it)
            } else {
                audienceVoiceButton?.showVoice(it)
            }
            // 主播与麦上观众都覆盖头像：AI / 基础用立绘人脸裁剪，自定义 / 我的用声纹封面。
            val avatar = if (it.image != 0) VoicePortrait.avatar(context, it.image) else it.bitmap
            onVoiceAvatar?.invoke(avatar)
            // AI / 基础 / 自定义都同步给全房间：对端按 key 复原立绘或声纹封面。
            seatStore.coGuest.updateSelfVoiceFace(VoiceFace.key(it))
        }
        onRestoreVoice = {
            if (role == VoiceLoungeRole.HOST) {
                hostVoiceButton?.showDefault()
                onVoiceAvatar?.invoke(null)
            } else {
                audienceVoiceButton?.showDefaultVoice()
                onVoiceAvatar?.invoke(null)
            }
            onVoiceName?.invoke(null)
            seatStore.coGuest.updateSelfVoiceFace(null)
        }
        // 名牌胶囊：魔音卡显示剩余时间，否则显示变声名，恢复原声隐藏。
        onVoiceStateChange = { voice, secondsLeft ->
            val label = when {
                voice == null -> null
                secondsLeft > 0 -> "%02d:%02d".format(secondsLeft / 60, secondsLeft % 60)
                else -> voice.name
            }
            this@VoiceLoungeBottomBar.onVoiceName?.invoke(label)
        }
        voiceChangerPanel = this
    }

    init {
        clipChildren = false
        when (role) {
            VoiceLoungeRole.HOST -> setupHost()
            VoiceLoungeRole.AUDIENCE -> setupAudience()
        }
    }

    fun setCommentBanned(banned: Boolean) {
        audienceInputPill?.alpha = if (banned) 0.5f else 1f
    }

    fun dismissPanels() {
        if (role == VoiceLoungeRole.HOST && coGuestManagePanel.isShowing) coGuestManagePanel.dismiss()
        if (morePanelDelegate.isInitialized()) {
            morePanel.dismiss()
            morePanel.dismissChildren()
        }
        voiceChangerPanel?.let { if (it.isShowing) it.dismiss() }
    }

    private fun openVoiceChanger() {
        voiceChangerPanel().apply {
            applySkin(seatStore.skin)
            show()
        }
    }

    private fun updateVoiceSupport() {
        if (VoiceChangerAIEngine.unsupported) voiceChangerPanel?.onDeviceUnsupported()
    }

    /// 魔音卡生效：切到卡面对应角色，头像 / 名牌 / 全房间同步都走既有变声链路。
    fun applyCardVoice(roleIdx: Int) {
        voiceChangerPanel().applyCardVoice(roleIdx)
    }

    /// 魔音卡倒计时：外圈进度来自宿主计时器，这里只负责把秒数送到名牌与按钮。
    fun setCardCountdown(secondsLeft: Int, totalSeconds: Int = VoiceChangerData.CARD_SECONDS) {
        voiceChangerPanel?.setCardCountdown(secondsLeft)
        hostVoiceButton?.setCardCountdown(secondsLeft, totalSeconds)
    }

    /// 魔音卡全部结束：静默恢复原声，主播底色变声按钮回默认图标。
    fun restoreCardVoice() {
        voiceChangerPanel?.restoreCardVoice()
    }

    private fun setupHost() {
        val coMic = CoMicButton(context)
        hostCoMicButton = coMic
        val coMicParams = frameParams(dp(46), dp(46), Gravity.CENTER_VERTICAL or Gravity.START, start = dp(12))
        addView(coMic, coMicParams)
        coMic.setOnClickListener { showCoMic() }

        // 底栏主播侧为「静音 / 变声 / 更多」，「音乐」「音效」已收进更多面板。
        val muteTitle = context.getString(R.string.livekit_voicelounge_living_mute)
        val unmuteTitle = context.getString(R.string.livekit_voicelounge_living_unmute)
        val voiceTitle = context.getString(R.string.livekit_voicelounge_voice_change)
        val moreTitle = context.getString(R.string.livekit_voicelounge_room_more)
        val preferredSlotWidth =
            listOf(muteTitle, unmuteTitle, voiceTitle, moreTitle).maxOf { ActionButton.fittingWidth(context, it) }
                .coerceAtMost(ScreenUtil.dip2px(52f))
        val gap = ScreenUtil.dip2px(12f)
        val row = object : LinearLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                if (childCount > 0) {
                    val slotWidth = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
                        preferredSlotWidth
                    } else {
                        val availableWidth = MeasureSpec.getSize(widthMeasureSpec) - (childCount - 1) * gap
                        (availableWidth / childCount).coerceIn(0, preferredSlotWidth)
                    }
                    for (index in 0 until childCount) getChildAt(index).layoutParams.width = slotWidth
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
        }
        val rowStart = coMicParams.marginStart + coMicParams.width + gap
        addView(row, frameParams(WRAP, dp(46), Gravity.CENTER_VERTICAL or Gravity.END, start = rowStart, end = gap))
        val mute = ActionButton(context, micIcon(muted = false), 26f, -0.5f, muteTitle)
        val voice = VoiceChangeButton(context, voiceTitle)
        val more = ActionButton(context, R.drawable.livekit_living_more, 27f, 0f, moreTitle)
        hostMuteButton = mute
        hostVoiceButton = voice
        listOf<View>(mute, voice, more).forEachIndexed { index, button ->
            row.addView(button, linearParams(preferredSlotWidth, dp(46), start = if (index == 0) 0 else gap))
        }
        mute.setOnClickListener {
            livingActions.toggleMute()
            syncMuteIcon()
        }
        voice.setBadgeVisible(true)
        voice.setOnClickListener { openVoiceChanger() }
        more.setOnClickListener { morePanel.show() }
        syncMuteIcon()
    }

    private fun setupAudience() {
        val size = dp(36)
        val gap = dp(8)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        addView(row, frameParams(MATCH, size, Gravity.CENTER_VERTICAL, start = dp(12), end = dp(12)))

        val inputPill = FrameLayout(context)
        inputPill.background = roundedDrawable(blackAlpha(0.3f), dp(18).toFloat())
        val placeholder = voiceLoungeText(
            context, LiveTheme.TextRole.BODY, LiveTheme.TextTone.TERTIARY,
            text = context.getString(R.string.livekit_voicelounge_room_input_placeholder),
            sizeOffset = VoiceLoungeFont.LIVING_OFFSET,
        )
        placeholder.maxLines = 1
        placeholder.ellipsize = android.text.TextUtils.TruncateAt.END
        inputPill.addView(placeholder, frameParams(MATCH, WRAP, Gravity.CENTER_VERTICAL, start = dp(14), end = dp(14)))
        row.addView(inputPill, linearParams(0, size, 1f, end = dp(10)))

        val voice = AudienceCircleButton(context, AudienceCircleButton.Icon.VOICE_CHANGE)
        val coMic = AudienceCircleButton(context, AudienceCircleButton.Icon.CO_MIC)
        val gift = AudienceCircleButton(context, AudienceCircleButton.Icon.GIFT)
        val more = AudienceCircleButton(context, AudienceCircleButton.Icon.MORE)
        listOf(voice, coMic, gift, more).forEachIndexed { index, button ->
            row.addView(button, linearParams(size, size, end = if (index == 3) 0 else gap))
        }
        audienceVoiceButton = voice
        audienceCoMicButton = coMic
        audienceInputPill = inputPill

        inputPill.setOnClickListener { onComment?.invoke() }
        voice.setOnClickListener { openVoiceChanger() }
        coMic.setOnClickListener { onAudienceCoMic?.invoke() }
        gift.setOnClickListener { onGift?.invoke() }
        more.setOnClickListener { morePanel.show() }

        syncAudienceCoMic()
    }

    private fun syncAudienceCoMic() {
        if (role != VoiceLoungeRole.AUDIENCE) return
        val onSeat = seatStore.coGuest.isOnSeat
        audienceCoMicButton?.setLeaveBadgeVisible(onSeat)
        audienceVoiceButton?.visibility = if (onSeat) View.VISIBLE else View.GONE
        val leftSeat = audienceWasOnSeat && !onSeat
        // 恢复原声会同步触发 CoGuest 变更，先更新席位状态以避免重复清理。
        audienceWasOnSeat = onSeat
        if (leftSeat) {
            voiceChangerPanel?.let {
                it.restoreOriginal()
                if (it.isShowing) it.dismiss()
            }
            audienceVoiceButton?.showDefaultVoice()
            onVoiceAvatar?.invoke(null)
            seatStore.coGuest.updateSelfVoiceFace(null)
        }
    }

    private fun hasApplicants(): Boolean = CoGuestStore.create(liveID).coGuestState.applicants.value.isNotEmpty()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!bag.isEmpty) return
        VoiceChangerAIEngine.ensureDeviceScore(context)
        VoiceChangerAIEngine.unsupportedChanges.subscribe(::updateVoiceSupport).addTo(bag)
        updateVoiceSupport()
        when (role) {
            VoiceLoungeRole.HOST -> {
                seatStore.coGuest.changes.subscribe {
                    hostCoMicButton?.setBadgeVisible(hasApplicants())
                }.addTo(bag)
                seatStore.changes.subscribe { syncMuteIcon() }.addTo(bag)
                hostCoMicButton?.setBadgeVisible(hasApplicants())
                syncMuteIcon()
            }

            VoiceLoungeRole.AUDIENCE -> {
                seatStore.changes.subscribe { syncAudienceCoMic() }.addTo(bag)
                seatStore.coGuest.changes.subscribe { syncAudienceCoMic() }.addTo(bag)
                syncAudienceCoMic()
            }
        }
    }

    fun releaseVoiceChanger() {
        val panel = voiceChangerPanel ?: return
        voiceChangerPanel = null
        panel.release()
    }

    override fun onDetachedFromWindow() {
        bag.clear()
        releaseVoiceChanger()
        super.onDetachedFromWindow()
    }

    private fun syncMuteIcon() {
        val button = hostMuteButton ?: return
        val muted = livingActions.isMuted()
        button.setImage(micIcon(muted))
        button.setTitle(
            context.getString(
                if (muted) R.string.livekit_voicelounge_living_unmute else R.string.livekit_voicelounge_living_mute
            ),
        )
    }

    private fun showCoMic() = coGuestManagePanel.show(seatStore.skin)

    private class AudienceCircleButton(context: Context, private val icon: Icon) : FrameLayout(context) {
        enum class Icon { VOICE_CHANGE, CO_MIC, GIFT, MORE }

        private val waveGlyph = VoiceWaveGlyphView(context)
        private val leaveBadge by lazy {
            imageView(R.drawable.livekit_voicelounge_audience_co_mic_badge).apply { visibility = View.GONE }
        }
        private val voiceAvatar = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            visibility = View.GONE
        }
        private val voiceRing = View(context).apply { visibility = View.GONE }

        init {
            clipChildren = false
            clipToPadding = false
            background = ovalDrawable(BottomBarStyle.CIRCLE_BACKGROUND, dp(1), BottomBarStyle.CIRCLE_BORDER)
            when (icon) {
                Icon.VOICE_CHANGE -> {
                    addView(waveGlyph, frameParams(dp(VOICE_ICON_SIZE), dp(VOICE_ICON_SIZE), Gravity.CENTER))
                    // 头像内缩 3dp，外侧留出空间画亮色圆框（与主播端一致）。
                    val avatarLp = frameParams(MATCH, MATCH)
                    avatarLp.setMargins(dp(3), dp(3), dp(3), dp(3))
                    addView(voiceAvatar, avatarLp)
                    val ringLp = frameParams(MATCH, MATCH)
                    ringLp.setMargins(dp(1), dp(1), dp(1), dp(1))
                    addView(voiceRing, ringLp)
                    contentDescription = context.getString(R.string.livekit_voicelounge_voice_change)
                }

                Icon.CO_MIC -> {
                    val iconSize = ScreenUtil.dip2px(24f)
                    addView(
                        imageView(R.drawable.livekit_voicelounge_audience_co_mic),
                        frameParams(iconSize, iconSize, Gravity.CENTER)
                    )
                    addView(leaveBadge, frameParams(iconSize, iconSize, Gravity.CENTER))
                    contentDescription = context.getString(R.string.livekit_voicelounge_room_comic)
                }

                Icon.GIFT -> {
                    addView(imageView(R.drawable.livekit_voicelounge_gift), frameParams(dp(30), dp(30), Gravity.CENTER))
                    contentDescription = context.getString(R.string.livekit_voicelounge_room_gift)
                }

                Icon.MORE -> addGradientIcon(R.drawable.livekit_living_more, R.string.livekit_voicelounge_room_more)
            }
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80)
                        .start()

                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> view.animate()
                        .scaleX(1f).scaleY(1f).setDuration(80).start()
                }
                false
            }
        }

        private fun addGradientIcon(@DrawableRes iconRes: Int, @StringRes titleRes: Int): View {
            val size = ScreenUtil.dip2px(24f)
            val glyph = GradientImageView(context, iconRes)
            addView(glyph, frameParams(size, size, Gravity.CENTER))
            contentDescription = context.getString(titleRes)
            return glyph
        }

        fun setLeaveBadgeVisible(visible: Boolean) {
            leaveBadge.visibility = if (visible) View.VISIBLE else View.GONE
        }

        /** 变声按钮：应用某声音后换成该声音的圆形头像。 */
        fun showVoice(voice: Voice) {
            if (icon != Icon.VOICE_CHANGE) return
            val bmp = voice.bitmap ?: voice.image.takeIf { it != 0 }?.let {
                com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoicePortrait.avatar(context, it)
            }
            when {
                bmp != null -> voiceAvatar.setImageBitmap(bmp)
                voice.image != 0 -> voiceAvatar.setImageResource(voice.image)
                else -> {
                    showDefaultVoice(); return
                }
            }
            voiceAvatar.visibility = View.VISIBLE
            voiceRing.background = ovalDrawable(Color.TRANSPARENT, dp(2f), Color.rgb(107, 160, 255))
            voiceRing.visibility = View.VISIBLE
            waveGlyph.visibility = View.GONE
        }

        fun showDefaultVoice() {
            if (icon != Icon.VOICE_CHANGE) return
            voiceAvatar.setImageDrawable(null)
            voiceAvatar.visibility = View.GONE
            voiceRing.visibility = View.GONE
            waveGlyph.visibility = View.VISIBLE
        }

        private fun imageView(@DrawableRes res: Int): ImageView = ImageView(context).apply {
            setImageResource(res)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        companion object {
            const val VOICE_ICON_SIZE = 22
        }
    }

    private class GradientImageView(context: Context, @DrawableRes res: Int) : View(context) {
        private val drawable = androidx.core.content.ContextCompat.getDrawable(context, res)?.mutate()
        private val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            gradientPaint.shader = BottomBarStyle.glyphShader(w.toFloat(), h.toFloat())
        }

        override fun onDraw(canvas: Canvas) {
            val image = drawable ?: return
            val w = width.toFloat()
            val h = height.toFloat()
            val saved = canvas.saveLayer(0f, 0f, w, h, null)
            val iw = image.intrinsicWidth.takeIf { it > 0 }?.toFloat() ?: w
            val ih = image.intrinsicHeight.takeIf { it > 0 }?.toFloat() ?: h
            val scale = minOf(w / iw, h / ih)
            val dw = iw * scale
            val dh = ih * scale
            val left = ((w - dw) / 2f).toInt()
            val top = ((h - dh) / 2f).toInt()
            image.setBounds(left, top, left + dw.toInt(), top + dh.toInt())
            image.draw(canvas)
            canvas.drawRect(0f, 0f, w, h, gradientPaint)
            canvas.restoreToCount(saved)
        }
    }

    private object BottomBarStyle {
        val CIRCLE_BACKGROUND = Color.argb((0.34f * 255).toInt(), 10, 10, 15)
        val CIRCLE_BORDER = Color.argb((0.08f * 255).toInt(), 255, 255, 255)
        private val GLYPH_COLORS =
            intArrayOf(Color.rgb(255, 122, 198), Color.rgb(192, 101, 240), Color.rgb(77, 212, 243))
        private val GLYPH_LOCATIONS = floatArrayOf(0f, 0.48f, 1f)

        fun glyphShader(w: Float, h: Float): Shader =
            LinearGradient(0f, 0f, w, h, GLYPH_COLORS, GLYPH_LOCATIONS, Shader.TileMode.CLAMP)
    }

    private class CoMicButton(context: Context) : FrameLayout(context) {
        private val badgeView = View(context)

        init {
            clipChildren = false
            val iconSize = dp(28)
            val icon = ImageView(context).apply {
                setImageResource(R.drawable.livekit_voicelounge_comic)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            addView(icon, frameParams(iconSize, iconSize, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            icon.translationY = dp(13.5f) - iconSize / 2f
            val title = barLabel(context, Gravity.CENTER)
            title.text = context.getString(R.string.livekit_voicelounge_room_comic)
            title.applyBottomBarShadow()
            addView(title, frameParams(MATCH, dp(16), Gravity.TOP, top = dp(30)))
            badgeView.background = ovalDrawable(VoiceLoungeColor.rose)
            badgeView.visibility = View.GONE
            addView(badgeView, frameParams(dp(8), dp(8), Gravity.TOP or Gravity.START))
            badgeView.translationX = dp(46) / 2f + iconSize / 2f - dp(2) - dp(4)
            badgeView.translationY = dp(13.5f) - iconSize / 2f + dp(5) - dp(4)
            setPressAlpha()
        }

        fun setBadgeVisible(visible: Boolean) {
            badgeView.visibility = if (visible) View.VISIBLE else View.GONE
        }
    }

    private class ActionButton(
        context: Context,
        @DrawableRes image: Int,
        iconSize: Float,
        iconCenterOffset: Float,
        title: String,
    ) : FrameLayout(context) {
        private val iconView = ImageView(context)
        private val titleLabel = barLabel(context, Gravity.CENTER)

        init {
            clipChildren = false
            iconView.scaleType = ImageView.ScaleType.FIT_CENTER
            val size = dp(iconSize)
            addView(iconView, frameParams(size, size, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            iconView.translationY = dp(ICON_CENTER_Y + iconCenterOffset) - size / 2f
            titleLabel.fitBottomBarTitle()
            titleLabel.applyBottomBarShadow()
            addView(titleLabel, frameParams(MATCH, dp(16), Gravity.TOP, top = dp(30)))
            minimumWidth = dp(34)
            contentDescription = title
            setImage(image)
            setTitle(title)
            setPressAlpha()
        }

        fun setImage(@DrawableRes image: Int) =
            iconView.setImageDrawable(AppCompatResources.getDrawable(context, image))

        fun setTitle(title: String) {
            titleLabel.text = title
            contentDescription = title
        }

        companion object {
            private const val ICON_CENTER_Y = 13.5f

            fun fittingWidth(context: Context, title: String): Int {
                val label = barLabel(context)
                val width = kotlin.math.ceil(label.paint.measureText(title)).toInt()
                return maxOf(context.dp(34), width)
            }
        }
    }

    /**
     * 底栏「变声」按钮：默认是渐变声波图标 + 未读红点；应用某声音后换成该声音的圆形头像（AI / 基础为立绘，
     * 自定义 / 我的为声纹封面），并清掉红点（对标设计稿 hostSoundFxBtn 的 has-vc2-role 换装）。
     */
    private class VoiceChangeButton(context: Context, title: String) : FrameLayout(context) {
        private val glyph = VoiceWaveGlyphView(context)
        private val avatar = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            visibility = View.GONE
        }
        private val ring = View(context).apply { visibility = View.GONE }
        private val cardRing = CardCountdownRing(context).apply { visibility = View.GONE }
        private val voiceHalo = View(context).apply { visibility = View.GONE }
        private val badge = View(context).apply {
            background = ovalDrawable(VoiceLoungeColor.rose)
            visibility = View.GONE
        }
        private val titleLabel = barLabel(context, Gravity.CENTER)

        init {
            clipChildren = false
            val box = dp(ICON_BOX)
            val top = dp(ICON_CENTER_Y) - box / 2f
            addView(glyph, frameParams(box, box, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            glyph.translationY = top
            // 变声态：头像外先垫一层柔光，再叠头像与亮色描边圆框。
            val haloBox = box + dp(6)
            addView(voiceHalo, frameParams(haloBox, haloBox, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            voiceHalo.translationY = top - dp(3).toFloat()
            addView(avatar, frameParams(box, box, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            avatar.translationY = top
            addView(ring, frameParams(box, box, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            ring.translationY = top
            // 魔音卡倒计时：头像 / 图标外圈一圈金色进度，播完自动隐藏。
            val cardBox = box + dp(8)
            addView(cardRing, frameParams(cardBox, cardBox, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            cardRing.translationY = top - dp(4).toFloat()
            titleLabel.fitBottomBarTitle()
            titleLabel.applyBottomBarShadow()
            titleLabel.text = title
            addView(titleLabel, frameParams(MATCH, dp(16), Gravity.TOP, top = dp(30)))
            val badgeSize = dp(7)
            addView(badge, frameParams(badgeSize, badgeSize, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            badge.translationX = box / 2f - dp(1).toFloat()
            badge.translationY = top + dp(1)
            minimumWidth = dp(34)
            contentDescription = title
            setPressAlpha()
        }

        fun setBadgeVisible(visible: Boolean) {
            badge.visibility = if (visible) View.VISIBLE else View.GONE
        }

        fun showDefault() {
            glyph.visibility = View.VISIBLE
            avatar.visibility = View.GONE
            ring.visibility = View.GONE
            voiceHalo.visibility = View.GONE
            avatar.setImageDrawable(null)
        }

        /** 魔音卡剩余秒数：>0 时在图标 / 头像外圈画进度，0 表示卡已结束。倒计时期间只保留金色外圈。 */
        fun setCardCountdown(secondsLeft: Int, totalSeconds: Int) {
            cardActive = secondsLeft > 0
            cardRing.setProgress(secondsLeft, totalSeconds)
            applyVoiceRing()
        }

        private var cardActive = false

        private fun applyVoiceRing() {
            val show = avatar.visibility == View.VISIBLE && !cardActive
            ring.visibility = if (show) View.VISIBLE else View.GONE
            voiceHalo.visibility = if (show) View.VISIBLE else View.GONE
        }

        fun showVoice(voice: Voice) {
            glyph.visibility = View.GONE
            when {
                voice.bitmap != null -> avatar.setImageBitmap(voice.bitmap)
                voice.image != 0 -> {
                    val bmp = com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoicePortrait.avatar(
                        context, voice.image
                    )
                    if (bmp != null) avatar.setImageBitmap(bmp) else avatar.setImageResource(voice.image)
                }

                else -> avatar.setImageDrawable(null)
            }
            avatar.visibility = View.VISIBLE
            // 亮蓝圆框 + 外圈柔光，与麦位变声头像的发光环保持一致。
            val tint = Color.rgb(107, 160, 255)
            voiceHalo.background = ovalDrawable(Color.TRANSPARENT, dp(4f), Color.argb(110, 90, 140, 255))
            ring.background = ovalDrawable(Color.TRANSPARENT, dp(2f), tint)
            applyVoiceRing()
            setBadgeVisible(false)
        }

        companion object {
            private const val ICON_CENTER_Y = 13.5f
            private const val ICON_BOX = 26
        }
    }

    /** 底栏「变声」默认图标：五根渐变声波竖条（均衡器风格），复用底栏粉紫青渐变。 */
    private class VoiceWaveGlyphView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val bars = floatArrayOf(7f, 12f, 17f, 11f, 6f)

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            paint.shader = BottomBarStyle.glyphShader(w.toFloat(), h.toFloat())
        }

        override fun onDraw(canvas: Canvas) {
            val scale = width / 24f
            paint.strokeWidth = 2.2f * scale
            val spacing = 4f
            val startX = 12f - spacing * 2
            val cy = height / 2f
            bars.forEachIndexed { i, bar ->
                val x = (startX + i * spacing) * scale
                val half = bar / 2f * scale
                canvas.drawLine(x, cy - half, x, cy + half, paint)
            }
        }
    }

    /** 魔音卡倒计时进度环：金色弧从 12 点顺时针消耗，剩余秒数归 0 自动隐藏。 */
    private class CardCountdownRing(context: Context) : View(context) {
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = Color.argb(56, 255, 214, 112)
        }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = Color.rgb(255, 214, 112)
            setShadowLayer(dp(4).toFloat(), 0f, 0f, Color.argb(150, 255, 190, 80))
        }
        private val rect = android.graphics.RectF()
        private val smooth = CardRingProgress { invalidate() }

        fun setProgress(left: Int, total: Int) {
            val visible = total > 0 && left > 0
            if (left == lastLeft && total == lastTotal) return
            lastLeft = left
            lastTotal = total
            visibility = if (visible) View.VISIBLE else View.GONE
            smooth.update(left, total)
        }

        private var lastLeft = -1
        private var lastTotal = -1

        override fun onDetachedFromWindow() {
            smooth.cancel()
            super.onDetachedFromWindow()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val stroke = dp(2f).toFloat()
            track.strokeWidth = stroke
            arc.strokeWidth = stroke
            val inset = stroke / 2f + dp(1)
            rect.set(inset, inset, w - inset, h - inset)
        }

        override fun onDraw(canvas: Canvas) {
            val progress = smooth.value
            if (progress <= 0f) return
            canvas.drawOval(rect, track)
            canvas.drawArc(rect, -90f, 360f * progress, false, arc)
        }
    }
}

@DrawableRes
private fun micIcon(muted: Boolean): Int =
    if (muted) R.drawable.livekit_voicelounge_bar_muted else R.drawable.livekit_voicelounge_bar_mic

private fun barLabel(context: Context, gravity: Int = Gravity.START or Gravity.CENTER_VERTICAL) =
    LiveText(context).apply {
        role = LiveTheme.TextRole.CONTROL
        tone = LiveTheme.TextTone.SECONDARY
        isEmphasized = false
        includeFontPadding = false
        this.gravity = gravity
        setTextSize(TypedValue.COMPLEX_UNIT_SP, role.sizeSp + VoiceLoungeFont.LIVING_OFFSET)
    }

private fun TextView.fitBottomBarTitle() {
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    val maxTextSize = textSize.toInt().coerceAtLeast(1)
    val minTextSize = (maxTextSize * 0.7f).toInt().coerceAtLeast(1)
    TextViewCompat.setAutoSizeTextTypeUniformWithPresetSizes(
        this, (minTextSize..maxTextSize).toList().toIntArray(), TypedValue.COMPLEX_UNIT_PX,
    )
}

private fun TextView.applyBottomBarShadow() {
    setShadowLayer(context.dp(2).toFloat(), 0f, context.dp(1).toFloat(), blackAlpha(0.35f))
}
