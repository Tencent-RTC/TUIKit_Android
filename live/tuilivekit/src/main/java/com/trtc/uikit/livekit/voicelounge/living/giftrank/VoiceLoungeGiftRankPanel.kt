package com.trtc.uikit.livekit.voicelounge.living.giftrank

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.core.view.isVisible
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.theme.BottomSheetView
import com.trtc.uikit.livekit.common.theme.LiveTheme
import com.trtc.uikit.livekit.voicelounge.MATCH
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeBag
import com.trtc.uikit.livekit.voicelounge.WRAP
import com.trtc.uikit.livekit.voicelounge.addTo
import com.trtc.uikit.livekit.voicelounge.clipOval
import com.trtc.uikit.livekit.voicelounge.dp
import com.trtc.uikit.livekit.voicelounge.frameParams
import com.trtc.uikit.livekit.voicelounge.linearParams
import com.trtc.uikit.livekit.voicelounge.loadUrl
import com.trtc.uikit.livekit.voicelounge.ovalDrawable
import com.trtc.uikit.livekit.voicelounge.rgb
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeColor
import com.trtc.uikit.livekit.voicelounge.singleLineEnd
import com.trtc.uikit.livekit.voicelounge.tint
import com.trtc.uikit.livekit.voicelounge.voiceLoungeText
import com.trtc.uikit.livekit.voicelounge.whiteAlpha
import io.trtc.tuikit.atomicxcore.api.login.LoginStore

/**
 * 送礼榜单浮层：前三名领奖台 + 第 4 名起的滚动列表；自己未上榜时，底部吸附一条自身名次。
 */
internal class VoiceLoungeGiftRankPanel(
    context: Context,
    private val store: VoiceLoungeGiftRankStore,
) : BottomSheetView(context) {
    private val scale = widthScale(context)
    private val rowHeight = context.dp(RankCell.HEIGHT * scale)
    private val selfBarHeight = context.dp((RankCell.HEIGHT + 12) * scale)
    private val scrollView = ScrollView(context)
    private val listView = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val podium = PodiumView(context, scale)
    private val selfRow = RankCell(context, scale)
    private val selfBar = FrameLayout(context)
    private var selfListIndex = NO_SELF_INDEX
    private val emptyLabel =
        voiceLoungeText(context, LiveTheme.TextRole.BODY, LiveTheme.TextTone.TERTIARY, Gravity.CENTER)
    private val bag = VoiceLoungeBag()

    override val sheetHeight: Int
        get() {
            val design = context.dp(460)
            val screen = context.resources.displayMetrics.heightPixels
            return if (screen > 0) minOf(design, screen) else design
        }

    init {
        val contentTop = context.dp(60)
        val podiumHeight = context.dp(176 * scale)

        contentView.addView(
            emptyLabel,
            frameParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL, top = context.dp(120)),
        )
        contentView.addView(podium, frameParams(MATCH, podiumHeight, Gravity.TOP, top = contentTop))
        contentView.addView(scrollView, frameParams(MATCH, MATCH, Gravity.TOP, top = contentTop + podiumHeight))

        scrollView.addView(listView, FrameLayout.LayoutParams(MATCH, WRAP))
        scrollView.isVerticalScrollBarEnabled = false
        scrollView.setOnScrollChangeListener { _, _, _, _, _ -> updateSelfBar() }
        scrollView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateSelfBar() }

        selfBar.addView(selfRow, frameParams(MATCH, rowHeight, Gravity.TOP))
        selfBar.setBackgroundColor(whiteAlpha(0.06f))
        selfBar.visibility = View.INVISIBLE
        contentView.addView(selfBar, frameParams(MATCH, selfBarHeight, Gravity.BOTTOM))

        sheetTitle = context.getString(R.string.livekit_voicelounge_room_gift_rank)
        emptyLabel.text = context.getString(R.string.livekit_voicelounge_rank_empty)
        emptyLabel.visibility = View.GONE
    }

    override fun show() {
        render(store.ranking)
        super.show()
        store.refresh()
    }

    override fun sheetWillPresent() {
        bag.clear()
        store.changes.subscribe { render(store.ranking) }.addTo(bag)
    }

    override fun sheetDidDismiss() = bag.clear()

    private fun render(ranking: List<VoiceLoungeGiftRankStore.Entry>) {
        val isEmpty = ranking.isEmpty()
        emptyLabel.isVisible = isEmpty
        scrollView.isVisible = !isEmpty
        podium.isVisible = !isEmpty
        listView.removeAllViews()
        podium.bind(ranking.take(PODIUM_COUNT))
        ranking.drop(PODIUM_COUNT).forEachIndexed { index, entry ->
            val cell = RankCell(context, scale)
            cell.bind(index + PODIUM_COUNT + 1, entry)
            listView.addView(cell, linearParams(MATCH, rowHeight))
        }
        bindSelf(ranking)
    }

    private fun bindSelf(ranking: List<VoiceLoungeGiftRankStore.Entry>) {
        val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
        val position = if (selfID.isEmpty()) NO_SELF_INDEX else ranking.indexOfFirst { it.userID == selfID }
        selfListIndex = if (position >= PODIUM_COUNT) position - PODIUM_COUNT else NO_SELF_INDEX
        val inList = selfListIndex != NO_SELF_INDEX

        val params = scrollView.layoutParams as FrameLayout.LayoutParams
        val reservedBottom = if (inList) selfBarHeight else 0
        if (params.bottomMargin != reservedBottom) {
            params.bottomMargin = reservedBottom
            scrollView.layoutParams = params
        }
        scrollView.setPadding(0, 0, 0, if (inList) 0 else context.dp(24 * scale))
        if (inList) selfRow.bind(position + 1, ranking[position])
        updateSelfBar()
    }

    private fun updateSelfBar() {
        val cell = listView.getChildAt(selfListIndex)
        val fullyVisible =
            cell != null && scrollView.height > 0 && cell.top >= scrollView.scrollY && cell.bottom <= scrollView.scrollY + scrollView.height
        val visibility = if (selfListIndex == NO_SELF_INDEX || fullyVisible) View.INVISIBLE else View.VISIBLE
        if (selfBar.visibility != visibility) selfBar.visibility = visibility
    }

    private class PodiumView(context: Context, scale: Float) : FrameLayout(context) {
        private val slots = listOf(
            PodiumSlot(context, scale, 1),
            PodiumSlot(context, scale, 2),
            PodiumSlot(context, scale, 3),
        )

        init {
            clipChildren = false
            val sideWidth = dp(100 * scale)
            val sideTop = dp(52 * scale)
            val sideShift = dp(104 * scale).toFloat()
            addSlot(slots[1], sideWidth, sideTop, -sideShift)
            addSlot(slots[0], dp(110 * scale), dp((10 + CROWN_HEIGHT + 2) * scale), 0f)
            addSlot(slots[2], sideWidth, sideTop, sideShift)
        }

        fun bind(top3: List<VoiceLoungeGiftRankStore.Entry>) {
            slots.forEachIndexed { index, slot -> slot.bind(top3.getOrNull(index)) }
        }

        private fun addSlot(slot: View, width: Int, top: Int, shift: Float) {
            addView(slot, frameParams(width, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL, top = top))
            slot.translationX = shift
        }
    }

    private class PodiumSlot(
        context: Context,
        private val scale: Float,
        private val rank: Int,
    ) : LinearLayout(context) {
        private val avatarView = ImageView(context)
        private val nameLabel = TextView(context)
        private val coinsLabel = TextView(context)
        private val accentColor = rankColor(rank)
        private val ringStroke = dp(2.5f * scale)
        private val avatarSize = dp((if (rank == 1) 72 else 60) * scale)
        private val ringSize = avatarSize + 2 * ringStroke - 1

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            addView(createRing(), linearParams(MATCH, ringSize))

            nameLabel.applyRankText(14f, Color.WHITE, Gravity.CENTER).singleLineEnd()
            addView(
                nameLabel,
                linearParams(avatarSize, WRAP, top = dp(8 * scale), gravity = Gravity.CENTER_HORIZONTAL),
            )

            coinsLabel.applyRankText(12f, whiteAlpha(0.55f), Gravity.CENTER, medium = false)
            addView(coinsLabel, linearParams(MATCH, WRAP, top = dp(2 * scale)))
        }

        fun bind(entry: VoiceLoungeGiftRankStore.Entry?) {
            if (entry == null) {
                visibility = View.INVISIBLE
                return
            }
            avatarView.loadUrl(entry.avatarURL, R.drawable.livekit_livelist_default_avatar)
            nameLabel.text = entry.name
            coinsLabel.text = entry.coins.toString()
            visibility = View.VISIBLE
        }

        private fun createRing(): FrameLayout {
            val ring = FrameLayout(context).apply {
                background = ovalDrawable(Color.TRANSPARENT, ringStroke, accentColor)
                clipChildren = false
            }
            avatarView.apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ovalDrawable(VoiceLoungeColor.overlayBase)
                clipOval()
            }
            ring.addView(avatarView, frameParams(avatarSize, avatarSize, Gravity.CENTER))

            val badgeSize = dp((if (rank == 1) 28 else 24) * scale)
            val badgeGap = dp(2 * scale)
            ring.addView(
                createBadge(badgeSize),
                frameParams(
                    badgeSize + 2 * badgeGap,
                    badgeSize + 2 * badgeGap,
                    Gravity.BOTTOM or Gravity.END,
                    end = -(dp(4 * scale) + badgeGap),
                    bottom = dp(6 * scale) - badgeGap,
                ),
            )

            val holder = FrameLayout(context).apply { clipChildren = false }
            holder.addView(ring, frameParams(ringSize, ringSize, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            if (rank == 1) {
                holder.addView(
                    ImageView(context).apply {
                        setImageResource(R.drawable.livekit_voicelounge_crown)
                        scaleType = ImageView.ScaleType.FIT_XY
                        tint(rankColor(1))
                    },
                    frameParams(
                        dp(CROWN_WIDTH * scale),
                        dp(CROWN_HEIGHT * scale),
                        Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                        top = -dp(14 * scale),
                    ),
                )
            }
            return holder
        }

        private fun createBadge(size: Int): View = FrameLayout(context).apply {
            background = ovalDrawable(Color.rgb(24, 22, 32))
            addView(
                TextView(context).apply {
                    text = rank.toString()
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (rank == 1) 14f else 12f)
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    background = ovalDrawable(accentColor)
                },
                frameParams(size, size, Gravity.CENTER),
            )
        }
    }

    /** 榜单第 4 名起的一行，也是底部吸附行复用的样式。 */
    private class RankCell(context: Context, scale: Float) : FrameLayout(context) {
        private val rankLabel = TextView(context)
        private val avatar = ImageView(context)
        private val nameLabel = TextView(context)
        private val coinsLabel = TextView(context)

        init {
            val inset = dp(20 * scale)
            val avatarSize = dp(44 * scale)
            val avatarStart = inset + dp((RANK_WIDTH + 10) * scale)

            rankLabel.applyRankText(TEXT_SIZE, whiteAlpha(0.5f), Gravity.CENTER)
            addView(rankLabel, frameParams(dp(RANK_WIDTH * scale), WRAP, Gravity.CENTER_VERTICAL, start = inset))

            avatar.apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ovalDrawable(VoiceLoungeColor.overlayBase)
                clipOval()
            }
            addView(avatar, frameParams(avatarSize, avatarSize, Gravity.CENTER_VERTICAL, start = avatarStart))

            coinsLabel.applyRankText(TEXT_SIZE, whiteAlpha(0.8f), Gravity.END)
            addView(coinsLabel, frameParams(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.END, end = inset))

            nameLabel.applyRankText(TEXT_SIZE, Color.WHITE).singleLineEnd()
            addView(
                nameLabel,
                frameParams(
                    MATCH, WRAP, Gravity.CENTER_VERTICAL,
                    start = avatarStart + avatarSize + dp(12 * scale),
                    end = dp(100 * scale),
                ),
            )

            addView(
                View(context).apply { setBackgroundColor(VoiceLoungeColor.overlayHair) },
                frameParams(MATCH, 1, Gravity.BOTTOM, start = inset, end = inset),
            )
        }

        fun bind(rank: Int, entry: VoiceLoungeGiftRankStore.Entry) {
            rankLabel.text = rank.toString()
            nameLabel.text = entry.name
            coinsLabel.text = entry.coins.toString()
            avatar.loadUrl(entry.avatarURL, R.drawable.livekit_livelist_default_avatar)
        }

        companion object {
            const val HEIGHT = 68
            private const val RANK_WIDTH = 24
            private const val TEXT_SIZE = 14f
        }
    }

    private companion object {
        const val PODIUM_COUNT = 3
        const val NO_SELF_INDEX = -1
        const val CROWN_WIDTH = 34
        const val CROWN_HEIGHT = 16

        fun widthScale(context: Context): Float {
            val metrics = context.resources.displayMetrics
            if (metrics.density <= 0f) return 1f
            val widthDp = minOf(metrics.widthPixels, metrics.heightPixels) / metrics.density
            return (widthDp / 430f).coerceIn(0.8f, 1f)
        }

        fun rankColor(rank: Int): Int = when (rank) {
            1 -> rgb(1.0f, 0.82f, 0.3f)
            2 -> rgb(0.78f, 0.82f, 0.9f)
            else -> rgb(0.84f, 0.6f, 0.4f)
        }
    }
}

private fun TextView.applyRankText(
    sizeSp: Float,
    @ColorInt color: Int,
    align: Int? = null,
    medium: Boolean = true,
): TextView = apply {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    setTextColor(color)
    align?.let { gravity = it }
}
