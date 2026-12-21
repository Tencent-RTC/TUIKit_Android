package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.widget.TextViewCompat
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.gift.send.GiftPanelExtraPage
import com.trtc.uikit.livekit.common.theme.LiveTheme
import com.trtc.uikit.livekit.common.theme.ScreenUtil
import com.trtc.uikit.livekit.voicelounge.MATCH
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeFont
import com.trtc.uikit.livekit.voicelounge.WRAP
import com.trtc.uikit.livekit.voicelounge.frameParams
import com.trtc.uikit.livekit.voicelounge.gradientDrawable
import com.trtc.uikit.livekit.voicelounge.linearParams
import com.trtc.uikit.livekit.voicelounge.roundedDrawable
import com.trtc.uikit.livekit.voicelounge.setPressAlpha
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeSkin
import com.trtc.uikit.livekit.voicelounge.voiceLoungeText
import com.trtc.uikit.livekit.voicelounge.whiteAlpha
import com.trtc.uikit.livekit.voicelounge.withAlpha
import io.trtc.tuikit.atomicxcore.api.gift.Gift
import io.trtc.tuikit.atomicxcore.api.gift.GiftCategory

/**
 * 语聊房礼物面板的「魔音卡」页（设计稿 1 / 2）。
 *
 * 三张卡按后台礼物名对上角色立绘：卡面是立绘，右上角会员皇冠、左下角「试听」胶囊；
 * 卡下方是角色名与金币数，点卡选中后才出现「赠送」（后台价格不变，只把前台的礼物名换成角色名）。
 * 三张卡等宽横排、不做翻页：产品只上架这三张。
 */
internal class VoiceLoungeGiftCardPage(
    private val context: Context,
    private val skin: VoiceLoungeSkin,
    private val canSend: (String) -> Boolean,
) : GiftPanelExtraPage {
    override val title: String = context.getString(R.string.livekit_voicelounge_card_tab)
    override val isVisible = true

    override fun canSendGift(receiverID: String) = canSend(receiverID)

    private var cards: List<CardView> = emptyList()
    private var gifts: List<Gift> = emptyList()
    private var previewingRoleId = ""
    private var isReceptionPaused = false
    private var hasActiveCard = false

    fun setCardSendState(paused: Boolean, hasActiveCard: Boolean) {
        if (isReceptionPaused == paused && this.hasActiveCard == hasActiveCard) return
        isReceptionPaused = paused
        this.hasActiveCard = hasActiveCard
        cards.forEach { it.setCardSendState(paused, hasActiveCard) }
    }

    override fun arrange(categories: List<GiftCategory>): List<GiftCategory> {
        gifts = categories.flatMap { it.giftList }.filter { VoiceChangerData.isCardGift(it.name) }
        bindGifts()
        val rest = arrangeRest(categories)
        return if (isVisible) listOf(GiftCategory(categoryID = EXTRA_ID, name = title)) + rest else rest
    }

    /**
     * 后台分类归组：魔音卡礼物已单独成页，从各分类剔除；剩下的分类若多于一个，
     * 除最后一个（炫酷高能）外并成「热门」。
     *
     * 归组只看分类顺序，不硬编码后台分类名；后台只剩一个分类时原样保留。
     */
    private fun arrangeRest(categories: List<GiftCategory>): List<GiftCategory> {
        val rest = categories.mapNotNull { category ->
            val list = category.giftList.filterNot { VoiceChangerData.isCardGift(it.name) }
            if (list.isEmpty()) null else category.copy(giftList = list)
        }
        if (rest.size <= 2) return rest
        val hot = GiftCategory(
            categoryID = HOT_ID,
            name = context.getString(R.string.livekit_voicelounge_card_hot),
            giftList = rest.dropLast(1).flatMap { it.giftList },
        )
        return listOf(hot, rest.last())
    }

    override fun createView(context: Context, onSend: (Gift) -> Unit): View {
        stopPreview()
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ScreenUtil.dip2px(12f), 0, ScreenUtil.dip2px(12f), 0)
        }
        cards = CARD_ROLE_IDS.mapIndexed { index, roleId ->
            CardView(context, roleId, skin).also { card ->
                card.onTrial = ::preview
                card.onSelect = ::select
                card.onSend = onSend
                card.setCardSendState(isReceptionPaused, hasActiveCard)
                val gap = if (index < CARD_ROLE_IDS.size - 1) ScreenUtil.dip2px(6f) else 0
                row.addView(card.root, linearParams(0, WRAP, 1f, end = gap))
            }
        }
        bindGifts()
        return object : FrameLayout(context) {
            override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                super.onWindowFocusChanged(hasWindowFocus)
                if (!hasWindowFocus) stopPreview()
            }

            override fun onDetachedFromWindow() {
                stopPreview()
                super.onDetachedFromWindow()
            }
        }.apply {
            addView(row, frameParams(MATCH, WRAP))
            layoutParams = FrameLayout.LayoutParams(MATCH, ScreenUtil.dip2px(PAGE_HEIGHT_DP))
        }
    }

    /** 同一时间只选中一张卡；面板每次重建本页都回到未选中。 */
    private fun select(roleId: String) {
        cards.forEach { it.setChosen(it.roleId == roleId) }
    }

    private fun bindGifts() {
        cards.forEach { card ->
            val roleIdx = VoiceChangerData.ROLES.indexOfFirst { it.id == card.roleId }
            card.bind(gifts.firstOrNull { VoiceChangerData.cardRoleIdx(it.name) == roleIdx })
        }
    }

    private fun preview(roleId: String) {
        val wasPreviewing = previewingRoleId == roleId
        stopPreview()
        if (wasPreviewing) return
        previewingRoleId = roleId
        cards.firstOrNull { it.roleId == roleId }?.setPreviewing(true)
        val started = VoiceLoungePreviewClip.play(context, roleId) {
            if (previewingRoleId == roleId) stopPreview()
        }
        if (!started) stopPreview()
    }

    private fun stopPreview() {
        if (previewingRoleId.isEmpty()) return
        previewingRoleId = ""
        cards.forEach { it.setPreviewing(false) }
        VoiceLoungePreviewClip.stop()
    }

    override fun release() {
        stopPreview()
        cards = emptyList()
    }

    /** 立绘卡面固定宽高比，三卡等宽横排时高度跟随卡宽。 */
    private class RatioFrame(context: Context) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val height = (width * CARD_RATIO).toInt()
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        }
    }

    /**
     * 单张卡：立绘（右上皇冠、左下试听）+ 卡下两行。
     * 未选中立绘为灰框；选中仅立绘改为白框，底部加紫色柔光。
     * 卡下第一行由角色名切换为金币价，第二行由金币价切换为「赠送」。
     */
    private class CardView(context: Context, val roleId: String, private val skin: VoiceLoungeSkin) {
        var onTrial: ((String) -> Unit)? = null
        var onSelect: ((String) -> Unit)? = null
        var onSend: ((Gift) -> Unit)? = null
        private var gift: Gift? = null
        private var chosen = false
        private var isReceptionPaused = false
        private var hasActiveCard = false
        private val role = VoiceChangerData.ROLES.firstOrNull { it.id == roleId }
        private val premium = role?.locked == true
        private val sendRadius = ScreenUtil.dip2px(SEND_ROW_DP / 2).toFloat()
        private val activeSendBackground =
            gradientDrawable(if (premium) GOLD else intArrayOf(skin.deep, skin.mid, skin.light), sendRadius)
        private val pausedSendBackground = roundedDrawable(0xFF34363D.toInt(), sendRadius)
        private val radius = ScreenUtil.dip2px(16f).toFloat()
        private val faceBorderWidth = ScreenUtil.dip2px(2f)
        private val faceBackground = roundedDrawable(Color.parseColor("#1a1520"), radius)
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(0f, 0f, 1f, 0x887E56CE.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        private val glowHeight = ScreenUtil.dip2px(20f).toFloat()

        private val face = RatioFrame(context).apply {
            background = faceBackground
            setPadding(faceBorderWidth, faceBorderWidth, faceBorderWidth, faceBorderWidth)
        }
        private val portrait = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radius - faceBorderWidth)
                }
            }
        }
        private val crown = ImageView(context).apply {
            setImageResource(R.drawable.livekit_voicelounge_voice_crown)
            imageTintList = ColorStateList.valueOf(CROWN_COLOR)
            elevation = ScreenUtil.dip2px(1f).toFloat()
        }
        private val trial = voiceLoungeText(context, LiveTheme.TextRole.CAPTION, gravity = Gravity.CENTER).apply {
            setPadding(ScreenUtil.dip2px(9f), 0, ScreenUtil.dip2px(9f), 0)
            setPressAlpha()
        }
        private val sendButton = voiceLoungeText(
            context, LiveTheme.TextRole.ACTION, gravity = Gravity.CENTER, emphasized = true, sizeOffset = -1f,
        ).apply {
            text = context.getString(R.string.livekit_voicelounge_card_send)
            background = activeSendBackground
            setTextColor(if (premium) Color.parseColor("#3b2408") else Color.WHITE)
            maxLines = 1
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                this, 9, 12, 1, TypedValue.COMPLEX_UNIT_SP,
            )
            setPressAlpha()
        }
        private val name = voiceLoungeText(context, LiveTheme.TextRole.ITEM_TITLE, gravity = Gravity.CENTER).apply {
            setTextColor(whiteAlpha(0.6f))
            maxLines = 1
        }
        private val coin = View(context).apply {
            background = context.getDrawable(R.drawable.livekit_gift_price_coin)
        }
        private val price = voiceLoungeText(context, LiveTheme.TextRole.CAPTION)
        private val priceRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val root = object : LinearLayout(context) {
            override fun dispatchDraw(canvas: Canvas) {
                if (chosen && face.width > 0) {
                    val save = canvas.save()
                    canvas.translate(face.left + face.width / 2f, face.bottom.toFloat())
                    canvas.scale(face.width * 0.62f, glowHeight)
                    canvas.drawCircle(0f, 0f, 1f, glowPaint)
                    canvas.restoreToCount(save)
                }
                super.dispatchDraw(canvas)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            val inset = ScreenUtil.dip2px(CARD_INSET_DP)
            setPadding(inset, inset, inset, inset)
        }

        init {
            root.addView(face, linearParams(MATCH, WRAP))
            face.addView(portrait, FrameLayout.LayoutParams(MATCH, MATCH))
            if (premium) {
                face.addView(
                    crown,
                    frameParams(
                        ScreenUtil.dip2px(18f), ScreenUtil.dip2px(18f), Gravity.TOP or Gravity.END,
                        end = ScreenUtil.dip2px(6f), top = ScreenUtil.dip2px(6f),
                    ),
                )
            }
            face.addView(
                trial,
                frameParams(
                    WRAP, ScreenUtil.dip2px(22f), Gravity.BOTTOM or Gravity.START,
                    start = ScreenUtil.dip2px(4f), bottom = ScreenUtil.dip2px(4f),
                ),
            )
            // 卡下两行放在同一个定高容器：第一行名字，第二行是「赠送」槽；金币价在两行之间切换。
            val rows = FrameLayout(context)
            root.addView(
                rows,
                linearParams(
                    MATCH, ScreenUtil.dip2px(NAME_ROW_DP + ROW_GAP_DP + SEND_ROW_DP),
                    top = ScreenUtil.dip2px(6f), bottom = ScreenUtil.dip2px(2f),
                ),
            )
            rows.addView(name, frameParams(MATCH, ScreenUtil.dip2px(NAME_ROW_DP), Gravity.TOP))
            rows.addView(
                sendButton,
                frameParams(
                    MATCH, ScreenUtil.dip2px(SEND_ROW_DP), Gravity.BOTTOM,
                    start = ScreenUtil.dip2px(4f), end = ScreenUtil.dip2px(4f),
                ),
            )
            rows.addView(priceRow)
            priceRow.addView(
                coin, linearParams(ScreenUtil.dip2px(10f), ScreenUtil.dip2px(10f), end = ScreenUtil.dip2px(4f))
            )
            priceRow.addView(price, linearParams(WRAP, WRAP))

            role?.let {
                portrait.setImageResource(it.image)
                name.text = it.name
            }
            setPreviewing(false)
            setChosen(false)
            bind(null)
            root.setOnClickListener { if (!chosen) onSelect?.invoke(roleId) }
            trial.setOnClickListener { onTrial?.invoke(roleId) }
            sendButton.setOnClickListener {
                if (!isReceptionPaused) gift?.let { onSend?.invoke(it) }
            }
        }

        fun bind(gift: Gift?) {
            this.gift = gift
            price.text = gift?.coins?.toString().orEmpty()
            updateSendButton()
        }

        fun setCardSendState(paused: Boolean, hasActiveCard: Boolean) {
            isReceptionPaused = paused
            this.hasActiveCard = hasActiveCard
            updateSendButton()
        }

        private fun updateSendButton() {
            sendButton.setText(
                when {
                    isReceptionPaused -> R.string.livekit_voicelounge_card_reception_paused
                    hasActiveCard -> R.string.livekit_voicelounge_card_queue_button
                    else -> R.string.livekit_voicelounge_card_send
                },
            )
            sendButton.isEnabled = !isReceptionPaused && gift != null
            sendButton.background = if (isReceptionPaused) pausedSendBackground else activeSendBackground
            sendButton.setTextColor(
                when {
                    isReceptionPaused -> LiveTheme.Color.text(LiveTheme.TextTone.SECONDARY)
                    premium -> Color.parseColor("#3b2408")
                    else -> Color.WHITE
                },
            )
            sendButton.alpha = if (!isReceptionPaused && gift == null) 0.5f else 1f
        }

        fun setChosen(chosen: Boolean) {
            this.chosen = chosen
            faceBackground.setStroke(faceBorderWidth, if (chosen) Color.WHITE else 0xFF45454D.toInt())
            root.invalidate() // 重绘选中立绘下方的柔光。
            name.visibility = if (chosen) View.INVISIBLE else View.VISIBLE
            sendButton.visibility = if (chosen) View.VISIBLE else View.GONE
            price.isEmphasized = chosen
            price.setTextSize(TypedValue.COMPLEX_UNIT_SP, VoiceLoungeFont.size(if (chosen) 14f else 12f))
            price.setTextColor(if (chosen) Color.WHITE else whiteAlpha(0.35f))
            priceRow.layoutParams = if (chosen) {
                frameParams(MATCH, ScreenUtil.dip2px(NAME_ROW_DP), Gravity.TOP)
            } else {
                frameParams(MATCH, ScreenUtil.dip2px(SEND_ROW_DP), Gravity.BOTTOM)
            }
        }

        fun setPreviewing(previewing: Boolean) {
            trial.setText(
                if (previewing) R.string.livekit_voicelounge_card_trial_stop else R.string.livekit_voicelounge_card_trial
            )
            trial.setTextColor(if (previewing) Color.WHITE else skin.textStrong)
            trial.background = roundedDrawable(
                if (previewing) skin.mid.withAlpha(0.82f) else Color.BLACK.withAlpha(0.42f),
                ScreenUtil.dip2px(11f).toFloat(), ScreenUtil.dip2px(1f),
                skin.textStrong.withAlpha(if (previewing) 0.85f else 0.65f),
            )
        }
    }

    private companion object {
        const val EXTRA_ID = "livekit_voicelounge_voice_card"
        const val HOT_ID = "livekit_voicelounge_voice_card_hot"
        const val PAGE_HEIGHT_DP = 228f
        const val CARD_RATIO = 1.3f
        const val CARD_INSET_DP = 4f
        const val NAME_ROW_DP = 20f
        const val ROW_GAP_DP = 2f
        const val SEND_ROW_DP = 22f
        val CROWN_COLOR = Color.parseColor("#ffd23f")

        /** 卡片顺序固定为设计稿给定的三张：撒娇女、男主播、霸道总裁。 */
        val CARD_ROLE_IDS = listOf("sajiaonv", "nanzhubo", "badaozongcai")
        val GOLD = intArrayOf(Color.parseColor("#ffe2a1"), Color.parseColor("#e0b25e"))
    }
}
