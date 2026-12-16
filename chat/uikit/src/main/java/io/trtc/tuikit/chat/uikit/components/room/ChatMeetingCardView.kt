package io.trtc.tuikit.chat.uikit.components.room

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.updateLayoutParams
import io.trtc.tuikit.atomicxcore.api.message.MessageStatus
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.expandTouchTarget
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics
import io.trtc.tuikit.atomicx.R as AtomicXR
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.applyChatFont
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.MessageContentRenderer
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.MessageRenderConfig
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.MessageRenderContext
import io.trtc.tuikit.chat.uikit.components.widgets.Avatar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

internal class ChatMeetingCardRenderer : MessageContentRenderer {
    override val renderConfig = MessageRenderConfig(useDefaultBubble = false)
    override fun createView(context: Context, parent: ViewGroup): View = ChatMeetingCardView(context)
    override fun bindView(view: View, context: MessageRenderContext) = (view as ChatMeetingCardView).bind(context)
    override fun onViewRecycled(view: View) = (view as ChatMeetingCardView).unbind()
}

internal class ChatMeetingCardView(context: Context) : LinearLayout(context) {
    private val theme = ChatThemeStore.shared(context)
    private val header = FrameLayout(context)
    private val footer = FrameLayout(context)
    private val camera = ImageView(context)
    private val status = label()
    private val title = label()
    private val avatarScrollView = HorizontalScrollView(context)
    private val avatars = LinearLayout(context)
    private val inviteButton = ImageButton(context)
    private val detail = label()
    private val join = label()
    private val centered = LinearLayout(context)
    private val centeredLabel = label()
    private val spinner = ProgressBar(context)
    private var renderContext: MessageRenderContext? = null
    private var message: ChatMeetingMessage? = null
    private var subscriptions: CoroutineScope? = null
    private var renderedPeople = emptyList<ChatMeetingPerson>()
    private var renderedAvatarStatuses = emptyMap<String, ChatRoomParticipantStatus>()

    init {
        orientation = VERTICAL
        background = rounded(theme.themeState.value.colors.bgColorOperate, resources.getDimension(AtomicXR.dimen.radius_8))
        clipToOutline = true
        addView(header, LayoutParams(-1, dp(108)))
        addView(footer, LayoutParams(-1, dp(52)))
        camera.setImageResource(R.drawable.demo_meeting_camera_shared)
        camera.scaleType = ImageView.ScaleType.FIT_CENTER
        header.addView(camera, FrameLayout.LayoutParams(dp(16), dp(ChatMetrics.CHAT_BUBBLE_PADDING_H)).apply {
            leftMargin = dp(ChatMetrics.CHAT_BUBBLE_PADDING_H); topMargin = dp(14)
        })
        header.addView(status, FrameLayout.LayoutParams(-2, dp(16)).apply {
            leftMargin = dp(32); rightMargin = dp(ChatMetrics.CHAT_BUBBLE_PADDING_H); topMargin = dp(ChatMetrics.CHAT_BUBBLE_PADDING_H)
        })
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        title.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateTitle() }
        header.addView(title, FrameLayout.LayoutParams(-1, dp(24)).apply {
            leftMargin = dp(ChatMetrics.CHAT_BUBBLE_PADDING_H); rightMargin = dp(ChatMetrics.CHAT_BUBBLE_PADDING_H); topMargin = dp(32)
        })
        avatars.orientation = HORIZONTAL
        avatars.gravity = Gravity.CENTER_VERTICAL
        avatarScrollView.isHorizontalScrollBarEnabled = false
        avatarScrollView.isFillViewport = true
        avatars.setOnClickListener { performClick() }
        avatars.setOnLongClickListener { performLongClick() }
        avatarScrollView.addView(avatars, FrameLayout.LayoutParams(-2, -1))
        inviteButton.apply {
            visibility = GONE
            setPadding(0, 0, 0, 0)
            contentDescription = context.getString(R.string.demo_meeting_invite)
            setOnClickListener {
                val current = message ?: return@setOnClickListener
                if (renderContext?.isMultiSelectMode != true) {
                    ChatMeetingCoordinator.getActivity(context)?.let { ChatMeetingCoordinator.invite(current, it) }
                }
            }
        }
        val avatarRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(avatarScrollView, LayoutParams(-2, -1, 1f))
            addView(inviteButton, LayoutParams(dp(32), dp(32)).apply { marginStart = dp(ChatMetrics.GROUP_GAP) })
        }
        header.addView(avatarRow, FrameLayout.LayoutParams(-2, dp(32), Gravity.START or Gravity.TOP).apply {
            marginStart = dp(ChatMetrics.CHAT_BUBBLE_PADDING_H); marginEnd = dp(ChatMetrics.CHAT_BUBBLE_PADDING_H); topMargin = dp(64)
        })
        detail.maxLines = 2
        detail.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        footer.addView(detail, FrameLayout.LayoutParams(-1, -2, Gravity.START or Gravity.CENTER_VERTICAL).apply {
            marginStart = dp(ChatMetrics.CHAT_BUBBLE_PADDING_H); marginEnd = dp(112)
        })
        join.gravity = Gravity.CENTER
        join.maxLines = 1
        join.setPadding(dp(ChatMetrics.CHAT_BUBBLE_PADDING_H), 0, dp(ChatMetrics.CHAT_BUBBLE_PADDING_H), 0)
        footer.addView(join, FrameLayout.LayoutParams(-2, dp(32), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = dp(ChatMetrics.CHAT_BUBBLE_PADDING_H)
        })
        join.expandTouchTarget()
        join.setOnClickListener { openMeeting() }
        centered.orientation = HORIZONTAL
        centered.gravity = Gravity.CENTER
        centered.addView(spinner, LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(ChatMetrics.GROUP_GAP) })
        centeredLabel.maxLines = 2
        centered.addView(centeredLabel, LayoutParams(-2, -2))
        footer.addView(centered, FrameLayout.LayoutParams(-1, -1).apply {
            leftMargin = dp(ChatMetrics.CHAT_BUBBLE_PADDING_H); rightMargin = dp(ChatMetrics.CHAT_BUBBLE_PADDING_H)
        })
        setOnClickListener {
            val current = renderContext ?: return@setOnClickListener
            if (current.isMultiSelectMode) current.actions.toggleSelection(current.message) else openMeeting()
        }
        setOnLongClickListener {
            renderContext?.let { it.actions.showLongPressMenu(it.message, this) }
            true
        }
    }

    private fun label() = TextView(context).apply {
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        isClickable = false
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun rounded(color: Int, radiusPx: Float) = GradientDrawable().apply {
        setColor(color); cornerRadius = radiusPx
    }

    private fun updateTitle() {
        val meeting = message ?: return
        val fullTitle = meeting.title
        val availableWidth = title.width - title.compoundPaddingLeft - title.compoundPaddingRight
        val name = meeting.creatorName
        val nameStart = if (name.isNotEmpty()) fullTitle.indexOf(name) else -1
        val displayTitle = if (availableWidth > 0 && nameStart >= 0) {
            val prefix = fullTitle.substring(0, nameStart)
            val suffix = fullTitle.substring(nameStart + name.length)
            val nameWidth = (availableWidth - title.paint.measureText(prefix) - title.paint.measureText(suffix)).coerceAtLeast(0f)
            prefix + TextUtils.ellipsize(name, title.paint, nameWidth, TextUtils.TruncateAt.END).toString() + suffix
        } else fullTitle
        if (title.text.toString() != displayTitle) title.text = displayTitle
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val screen = resources.displayMetrics.widthPixels
        val requested = minOf(dp(280), (screen * 5f / 8f).toInt())
        val available = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) requested
            else MeasureSpec.getSize(widthMeasureSpec)
        super.onMeasure(MeasureSpec.makeMeasureSpec(minOf(requested, available), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(160), MeasureSpec.EXACTLY))
    }

    fun bind(context: MessageRenderContext) {
        unbind()
        renderContext = context
        message = ChatMeetingCoordinator.decodeMeetingCard(context.message, context.conversationID)
        render()
        if (isAttachedToWindow) observe()
    }

    fun unbind() {
        subscriptions?.cancel()
        subscriptions = null
        renderContext = null
        message = null
        avatars.removeAllViews()
        renderedPeople = emptyList()
        renderedAvatarStatuses = emptyMap()
        inviteButton.visibility = GONE
        avatarScrollView.scrollTo(0, 0)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        observe()
    }
    override fun onDetachedFromWindow() {
        subscriptions?.cancel()
        subscriptions = null
        super.onDetachedFromWindow()
    }

    private fun observe() {
        subscriptions?.cancel()
        val meeting = message ?: return
        val observer = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        subscriptions = observer
        observer.launch { ChatMeetingCoordinator.changes.collect { render() } }
        observer.launch { theme.themeState.collect { render() } }
        observer.launch {
            ChatMeetingCoordinator.refresh(meeting, true)
            while (true) { delay(20000); ChatMeetingCoordinator.refresh(meeting) }
        }
    }

    private fun render() {
        val state = theme.themeState.value
        val colors = state.colors
        val fonts = state.fonts
        background = rounded(colors.bgColorOperate, resources.getDimension(AtomicXR.dimen.radius_8))
        status.applyChatFont(fonts.regular12)
        title.applyChatFont(fonts.medium16)
        detail.applyChatFont(fonts.regular14)
        join.applyChatFont(fonts.regular14)
        centeredLabel.applyChatFont(fonts.regular14)
        title.setTextColor(colors.textColorPrimary)
        detail.setTextColor(colors.textColorSecondary)
        footer.setBackgroundColor(colors.bgColorOperate)
        val meeting = message
        if (meeting == null) {
            header.setBackgroundColor(colors.bgColorEntryCard)
            status.text = context.getString(R.string.demo_meeting_meeting)
            status.setTextColor(colors.textColorSecondary)
            camera.imageTintList = ColorStateList.valueOf(colors.textColorSecondary)
            title.setText(R.string.demo_meeting_invalid)
            showCentered(R.string.demo_meeting_invalid, false, colors)
            return
        }
        val snapshot = ChatMeetingCoordinator.snapshot(meeting)
        val finished = snapshot.status == ChatMeetingStatus.ENDED
        val running = !finished && (snapshot.status == ChatMeetingStatus.RUNNING || snapshot.joined)
        val raw = renderContext?.message
        val failed = raw?.isSentBySelf == true && raw.status == MessageStatus.SEND_FAIL
        val sending = raw?.isSentBySelf == true && raw.status == MessageStatus.SENDING
        val starting = snapshot.status == ChatMeetingStatus.STARTING || (sending && !running)
        val loading = !finished && !failed && (starting || snapshot.busy)
        header.setBackgroundColor(if (running)
            androidx.core.graphics.ColorUtils.setAlphaComponent(colors.tagColorLevel1, (255 * 0.1f + 0.5f).toInt())
            else colors.bgColorEntryCard)
        val statusColor = when { finished -> colors.textColorSecondary; running -> colors.textColorSuccess; else -> colors.tagColorLevel1 }
        status.text = context.getString(R.string.demo_meeting_meeting) +
            if (running) " · " + context.getString(R.string.demo_meeting_running) else ""
        status.setTextColor(statusColor)
        camera.imageTintList = ColorStateList.valueOf(statusColor)
        updateTitle()
        when {
            finished -> showCentered(R.string.demo_meeting_ended, false, colors)
            loading -> showCentered(if (starting) R.string.demo_meeting_starting else R.string.demo_meeting_joining, true, colors)
            else -> {
                centered.visibility = GONE
                join.visibility = VISIBLE
                val count = snapshot.participantCount
                detail.text = when {
                    failed -> context.getString(R.string.demo_meeting_invitation_failed)
                    snapshot.status == ChatMeetingStatus.UNAVAILABLE -> null
                    snapshot.joined && count == 1 -> context.getString(R.string.demo_meeting_waiting)
                    count != null && count > 0 -> context.getString(R.string.demo_meeting_count_format, count)
                    snapshot.joined -> context.getString(R.string.demo_meeting_waiting)
                    snapshot.status == ChatMeetingStatus.RUNNING -> context.getString(R.string.demo_meeting_count_unavailable)
                    else -> context.getString(R.string.demo_meeting_checking)
                }
                detail.visibility = if (detail.text.isNullOrEmpty()) GONE else VISIBLE
                join.setText(when { snapshot.joined -> R.string.demo_meeting_joined; failed -> R.string.demo_meeting_retry; else -> R.string.demo_meeting_join })
                join.setTextColor(if (snapshot.joined) colors.textColorSecondary else colors.textColorButton)
                val joinBackground = when {
                    snapshot.joined -> colors.buttonColorSecondaryDefault
                    failed -> state.primaryColor
                    else -> colors.tagColorLevel1
                }
                join.background = rounded(joinBackground, ChatMetrics.pxF(ChatMetrics.BUTTON_RADIUS))
                join.isEnabled = renderContext?.isMultiSelectMode != true
                join.measure(MeasureSpec.makeMeasureSpec(width.coerceAtLeast(dp(200)), MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(dp(32), MeasureSpec.EXACTLY))
                detail.updateLayoutParams<FrameLayout.LayoutParams> {
                    marginStart = dp(ChatMetrics.CHAT_BUBBLE_PADDING_H)
                    marginEnd = join.measuredWidth + dp(20)
                }
            }
        }
        val people = snapshot.participants.ifEmpty {
            if (finished || ChatMeetingCoordinator.rosterSync.hasLeft(meeting.meetingID)) emptyList()
            else listOf(ChatMeetingPerson(meeting.creatorID, meeting.creatorName))
        }
        val invite = !finished && ChatMeetingCoordinator.canInvite(meeting)
        val participantIDs = people.map { it.id }.toSet()
        val calling = ChatMeetingCoordinator.callingPeople(meeting).filterNot { it.id in participantIDs }
        val inactive = ChatMeetingCoordinator.inactivePeople(meeting).filterNot { it.id in participantIDs }
        val statuses = inactive.associate { it.id to ChatRoomParticipantStatus.DISCONNECTED } +
            calling.associate { it.id to ChatRoomParticipantStatus.CALLING }
        val displayed = ChatMeetingCoordinator.displayPeople(people + calling + inactive)
        val displayedStatuses = displayed.mapNotNull { person -> statuses[person.id]?.let { person.id to it } }.toMap()
        if (displayed != renderedPeople || displayedStatuses != renderedAvatarStatuses || avatars.childCount == 0) {
            avatars.removeAllViews()
            displayed.forEachIndexed { index, person ->
                val avatar = Avatar(context).apply {
                    setSize(Avatar.AvatarSize.S)
                    setShape(Avatar.AvatarShape.RoundRectangle)
                    val fallback = if (person.id == meeting.creatorID) meeting.creatorName else ""
                    setContent(Avatar.AvatarContent.Image(person.avatar, person.displayName(fallback)))
                    isClickable = false
                }
                val item = displayedStatuses[person.id]?.let { status ->
                    FrameLayout(context).apply {
                        addView(avatar, FrameLayout.LayoutParams(-1, -1))
                        val overlay = ChatMeetingParticipantStatusOverlay(
                            context, status, ChatMetrics.pxF(ChatMetrics.SMALL_BUTTON_RADIUS),
                        )
                        addView(overlay, FrameLayout.LayoutParams(-1, -1))
                    }
                } ?: avatar
                avatars.addView(item, LayoutParams(dp(32), dp(32)).apply {
                    if (index < displayed.lastIndex) marginEnd = dp(ChatMetrics.GROUP_GAP)
                })
            }
            renderedPeople = displayed
            renderedAvatarStatuses = displayedStatuses
        }
        inviteButton.visibility = if (invite) VISIBLE else GONE
        if (invite) inviteButton.apply {
            setImageDrawable(PlusDrawable(colors.textColorLinkDisabled, resources.displayMetrics.density))
            background = rounded(colors.bgColorEntryCard, ChatMetrics.pxF(ChatMetrics.SMALL_BUTTON_RADIUS))
            isEnabled = renderContext?.isMultiSelectMode != true
        }
        contentDescription = listOf(status.text, meeting.title, if (centered.visibility == VISIBLE) centeredLabel.text else detail.text)
            .filterNot { it.isNullOrBlank() }
            .joinToString(", ")
    }

    private fun showCentered(resource: Int, loading: Boolean, colors: ChatColorTokens) {
        detail.visibility = GONE
        join.visibility = GONE
        centered.visibility = VISIBLE
        spinner.visibility = if (loading) VISIBLE else GONE
        spinner.indeterminateTintList = ColorStateList.valueOf(colors.textColorSummary)
        centeredLabel.setText(resource)
        centeredLabel.setTextColor(if (resource == R.string.demo_meeting_ended) colors.textColorSummary else colors.textColorSecondary)
    }

    private fun openMeeting() {
        val current = renderContext ?: return
        val meeting = message ?: return
        if (current.isMultiSelectMode || ChatMeetingCoordinator.snapshot(meeting).busy) return
        val activity = ChatMeetingCoordinator.getActivity(context) ?: return
        ChatMeetingCoordinator.join(meeting, activity)
    }
}

private class PlusDrawable(color: Int, private val density: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = 1.4f * density; strokeCap = Paint.Cap.ROUND
    }
    override fun draw(canvas: Canvas) {
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        val half = 9f * density
        canvas.drawLine(x - half, y, x + half, y, paint)
        canvas.drawLine(x, y - half, x, y + half, paint)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
