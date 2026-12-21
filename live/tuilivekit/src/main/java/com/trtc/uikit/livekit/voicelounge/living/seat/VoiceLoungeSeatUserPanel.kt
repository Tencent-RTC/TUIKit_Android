package com.trtc.uikit.livekit.voicelounge.living.seat

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.theme.BottomSheetView
import com.trtc.uikit.livekit.common.theme.LiveSwitch
import com.trtc.uikit.livekit.common.theme.LiveText
import com.trtc.uikit.livekit.common.theme.LiveTheme
import com.trtc.uikit.livekit.common.theme.LiveToast
import com.trtc.uikit.livekit.common.theme.ScreenUtil
import com.trtc.uikit.livekit.voicelounge.MATCH
import com.trtc.uikit.livekit.voicelounge.voiceLoungeActivity
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeBag
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeMain
import com.trtc.uikit.livekit.voicelounge.WRAP
import com.trtc.uikit.livekit.voicelounge.addTo
import com.trtc.uikit.livekit.voicelounge.clipOval
import com.trtc.uikit.livekit.voicelounge.dp
import com.trtc.uikit.livekit.voicelounge.frameParams
import com.trtc.uikit.livekit.voicelounge.linearParams
import com.trtc.uikit.livekit.voicelounge.living.coguest.VoiceLoungeCoGuestStore
import com.trtc.uikit.livekit.voicelounge.living.coguest.VoiceLoungeErrorText
import com.trtc.uikit.livekit.voicelounge.loadUrl
import com.trtc.uikit.livekit.voicelounge.ovalDrawable
import com.trtc.uikit.livekit.voicelounge.rgb
import com.trtc.uikit.livekit.voicelounge.roundedDrawable
import com.trtc.uikit.livekit.voicelounge.setPressAlpha
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeColor
import com.trtc.uikit.livekit.voicelounge.singleLineEnd
import com.trtc.uikit.livekit.voicelounge.vlString
import com.trtc.uikit.livekit.voicelounge.voiceLoungeAppContext
import com.trtc.uikit.livekit.voicelounge.voiceLoungeText
import com.trtc.uikit.livekit.voicelounge.whiteAlpha
import com.trtc.uikit.livekit.voicelounge.withAlpha
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.live.DeviceControlPolicy
import io.trtc.tuikit.atomicxcore.api.live.LiveAudienceStore
import io.trtc.tuikit.atomicxcore.api.live.LiveSeatStore
import io.trtc.tuikit.atomicxcore.api.live.MoveSeatPolicy

internal class VoiceLoungeSeatUserPanel(
    context: Context,
    private val store: VoiceLoungeSeatStore,
) : BottomSheetView(context) {
    var onConfirm: ((title: String, message: String, confirmTitle: String, action: () -> Unit) -> () -> Unit)? = null

    private val liveID: String get() = store.liveID
    private val coGuest: VoiceLoungeCoGuestStore get() = store.coGuest

    private val profileCard = LinearLayout(context)
    private val avatarView = ImageView(context)
    private val nameLabel = voiceLoungeText(context, LiveTheme.TextRole.ACTION, LiveTheme.TextTone.PRIMARY)
    private val subtitleLabel = voiceLoungeText(context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY)
    private val badgeRow = LinearLayout(context)
    private val mutedBadge = BadgeLabel(context)
    private val adminBadge = BadgeLabel(context)

    private val cardStack = LinearLayout(context)
    private val togglesCard = LinearLayout(context)
    private val muteRow = ToggleRow(
        context, R.drawable.livekit_voicelounge_seat_mic, vlString(R.string.livekit_voicelounge_seat_mute_mic),
    )
    private val adminRow = ToggleRow(
        context, R.drawable.livekit_voicelounge_seat_admin, vlString(R.string.livekit_voicelounge_admin_set),
    )
    private val featuredHostRow = ToggleRow(
        context, R.drawable.livekit_voicelounge_seat_featured_host,
        vlString(R.string.livekit_voicelounge_featured_host_set),
    )
    private val leaveCard = FrameLayout(context)
    private val leaveRow = ActionRow(context, R.drawable.livekit_voicelounge_seat_kick, PanelStyle.DESTRUCTIVE_TINT)

    private var currentUserID = ""
    private var currentSeat: VoiceLoungeSeat? = null
    private var isMuteRequestInFlight = false
    private var pendingAdmin: Boolean? = null
    private val bag = VoiceLoungeBag()
    private val replaceConfirmBag = VoiceLoungeBag()

    override val sheetHeight: Int
        get() {
            var content = 0
            if (togglesCard.visibility == View.VISIBLE) content += PanelStyle.CARD_SPACING + PanelStyle.ROW_HEIGHT * toggleRowCount
            content += PanelStyle.CARD_SPACING + PanelStyle.ROW_HEIGHT
            val total = PanelStyle.PROFILE_TOP + PanelStyle.PROFILE_HEIGHT + content + PanelStyle.BOTTOM_PADDING
            return context.dp(total) + navigationBarHeight()
        }

    private val toggleRowCount: Int get() = if (featuredHostRow.visibility == View.VISIBLE) 3 else 2

    init {
        setupViews()
        setupStyles()
        setupBindings()
    }

    fun show(seat: VoiceLoungeSeat) {
        if (seat.userID.isEmpty() || seat.state != VoiceLoungeSeat.State.OCCUPIED) return
        currentUserID = seat.userID
        isMuteRequestInFlight = false
        pendingAdmin = null
        if (!render()) return
        avatarView.loadUrl(seat.avatarURL, R.drawable.livekit_livelist_default_avatar)
        show()
    }

    override fun sheetWillPresent() {
        bag.clear()
        store.changes.subscribe { render() }.addTo(bag)
    }

    override fun sheetDidDismiss() {
        bag.clear()
        currentSeat = null
        currentUserID = ""
    }

    private fun setupViews() {
        val inset = context.dp(PanelStyle.HORIZONTAL_INSET)
        contentView.addView(
            profileCard,
            frameParams(
                MATCH, context.dp(PanelStyle.PROFILE_HEIGHT), Gravity.TOP,
                start = inset, end = inset, top = context.dp(PanelStyle.PROFILE_TOP),
            ),
        )
        profileCard.orientation = LinearLayout.HORIZONTAL
        profileCard.gravity = Gravity.CENTER_VERTICAL
        profileCard.setPadding(context.dp(16), 0, context.dp(16), 0)
        val avatarSize = context.dp(PanelStyle.AVATAR_SIZE)
        profileCard.addView(avatarView, linearParams(avatarSize, avatarSize))
        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dp(16), 0, 0)
        }
        profileCard.addView(textColumn, linearParams(0, MATCH, 1f, start = context.dp(14)))
        textColumn.addView(nameLabel, linearParams(WRAP, WRAP))
        textColumn.addView(subtitleLabel, linearParams(WRAP, WRAP, top = context.dp(4)))
        badgeRow.orientation = LinearLayout.HORIZONTAL
        badgeRow.gravity = Gravity.CENTER_VERTICAL
        badgeRow.addView(mutedBadge, linearParams(WRAP, WRAP))
        badgeRow.addView(adminBadge, linearParams(WRAP, WRAP, start = context.dp(6)))
        profileCard.addView(badgeRow, linearParams(WRAP, WRAP, start = context.dp(8)))

        cardStack.orientation = LinearLayout.VERTICAL
        contentView.addView(
            cardStack,
            frameParams(
                MATCH, WRAP, Gravity.TOP, start = inset, end = inset,
                top = context.dp(PanelStyle.PROFILE_TOP + PanelStyle.PROFILE_HEIGHT),
            ),
        )
        togglesCard.orientation = LinearLayout.VERTICAL
        val rowHeight = context.dp(PanelStyle.ROW_HEIGHT)
        togglesCard.addView(muteRow, linearParams(MATCH, rowHeight))
        togglesCard.addView(adminRow, linearParams(MATCH, rowHeight))
        togglesCard.addView(featuredHostRow, linearParams(MATCH, rowHeight))
        adminRow.showsTopDivider = true
        featuredHostRow.showsTopDivider = true
        leaveCard.addView(leaveRow, frameParams(MATCH, MATCH))
        val spacing = context.dp(PanelStyle.CARD_SPACING)
        cardStack.addView(togglesCard, linearParams(MATCH, WRAP, top = spacing))
        cardStack.addView(leaveCard, linearParams(MATCH, rowHeight, top = spacing))
    }

    private fun setupStyles() {
        sheetTitle = vlString(R.string.livekit_voicelounge_seat_sheet_title)
        val radius = context.dp(PanelStyle.CARD_RADIUS).toFloat()
        profileCard.background = roundedDrawable(VoiceLoungeColor.overlayHair, radius)
        listOf<View>(togglesCard, leaveCard).forEach { card ->
            card.background = roundedDrawable(VoiceLoungeColor.overlayHair, radius)
            card.clipToOutline = true
        }
        avatarView.scaleType = ImageView.ScaleType.CENTER_CROP
        avatarView.background = ovalDrawable(VoiceLoungeColor.overlaySoft)
        avatarView.clipOval()
        nameLabel.singleLineEnd()
        subtitleLabel.singleLineEnd()
        adminBadge.text = vlString(R.string.livekit_voicelounge_seat_badge_admin)
        mutedBadge.text = vlString(R.string.livekit_voicelounge_seat_badge_muted)
        mutedBadge.apply(PanelStyle.DESTRUCTIVE_TINT)
    }

    private fun setupBindings() {
        muteRow.onToggle = { handleMuteToggle(it) }
        adminRow.onToggle = { handleAdmin(it) }
        featuredHostRow.onToggle = { handleFeaturedHost(it) }
        featuredHostRow.onLockedTap = {
            LiveToast.show(voiceLoungeAppContext, vlString(R.string.livekit_voicelounge_featured_host_locked))
        }
        leaveRow.setOnClickListener { handleKick() }
    }

    private fun render(): Boolean {
        val userID = currentUserID
        val seat = store.seats.firstOrNull {
            it.userID == userID && it.state == VoiceLoungeSeat.State.OCCUPIED
        }
        if (userID.isEmpty() || seat == null) {
            if (isShowing) dismiss()
            return false
        }
        currentSeat = seat
        nameLabel.text = seat.name
        adminBadge.apply(store.skin.mid)
        subtitleLabel.text = seatMeta(seat.index, R.string.livekit_voicelounge_seat_status_on_mic)
        adminBadge.visibility = if (seat.isAdmin) View.VISIBLE else View.GONE
        mutedBadge.visibility = if (seat.isMuted) View.VISIBLE else View.GONE
        if (seat.isMuted) {
            muteRow.title = vlString(R.string.livekit_voicelounge_seat_unmute_mic)
            muteRow.setIcon(R.drawable.livekit_voicelounge_seat_muted)
        } else {
            muteRow.title = vlString(R.string.livekit_voicelounge_seat_mute_mic)
            muteRow.setIcon(R.drawable.livekit_voicelounge_seat_mic)
        }
        if (!isMuteRequestInFlight) muteRow.setOn(seat.isMuted)
        val headlinerSeatIndex = store.layout.headlinerSeatIndex
        if (pendingAdmin == seat.isAdmin) pendingAdmin = null
        adminRow.setOn(pendingAdmin ?: seat.isAdmin)
        featuredHostRow.setOn(seat.index == headlinerSeatIndex)
        featuredHostRow.isLocked =
            store.seats.firstOrNull { it.index == headlinerSeatIndex }?.state == VoiceLoungeSeat.State.LOCKED
        togglesCard.visibility = View.VISIBLE
        featuredHostRow.visibility = if (headlinerSeatIndex != null) View.VISIBLE else View.GONE
        leaveRow.title = vlString(R.string.livekit_voicelounge_comic_kick)
        (adminBadge.layoutParams as LinearLayout.LayoutParams).marginStart =
            if (mutedBadge.visibility == View.VISIBLE) context.dp(6) else 0
        badgeRow.visibility =
            if (adminBadge.visibility == View.GONE && mutedBadge.visibility == View.GONE) View.GONE else View.VISIBLE
        updateSheetHeight(animated = isShowing)
        return true
    }

    private fun seatMeta(index: Int, statusRes: Int): String =
        vlString(R.string.livekit_voicelounge_seat_seat_meta, index, vlString(statusRes))

    private fun handleMuteToggle(isOn: Boolean) {
        val userID = currentUserID
        val seatList = LiveSeatStore.create(liveID).liveSeatState.seatList.value
        val user = seatList.firstOrNull { it.userInfo.userID == userID }?.userInfo
        if (userID.isEmpty() || isMuteRequestInFlight || user == null) {
            muteRow.setOn(!isOn)
            return
        }
        if (!user.allowOpenMicrophone) {
            performSeatAction(onSuccess = { coGuest.requestOpenMicrophone(userID) }) { seatStore, c ->
                seatStore.openRemoteMicrophone(userID, DeviceControlPolicy.UNLOCK_ONLY, c)
            }
            return
        }
        if (user.microphoneStatus != DeviceStatus.ON) {
            muteRow.setOn(!isOn)
            LiveToast.show(voiceLoungeAppContext, vlString(R.string.livekit_voicelounge_seat_mic_manual_open))
            return
        }
        performSeatAction { seatStore, c -> seatStore.closeRemoteMicrophone(userID, c) }
    }

    private fun handleAdmin(isOn: Boolean) {
        val seat = currentSeat ?: return
        val userID = seat.userID
        val audienceStore = LiveAudienceStore.create(liveID)
        pendingAdmin = isOn
        val completion = completion { success ->
            if (currentUserID != userID) return@completion
            if (!success) pendingAdmin = null
            render()
        }
        if (isOn) audienceStore.setAdministrator(userID, completion) else audienceStore.revokeAdministrator(
            userID, completion
        )
    }

    private fun handleFeaturedHost(isOn: Boolean) {
        val seat = currentSeat ?: return
        val headlinerSeatIndex = store.layout.headlinerSeatIndex ?: return
        val userID = seat.userID
        val seatList = LiveSeatStore.create(liveID).liveSeatState.seatList.value
        dismiss()
        if (!isOn) {
            val freeIndex =
                seatList.filter { it.index > headlinerSeatIndex && it.userInfo.userID.isEmpty() && !it.isLocked }
                    .minOfOrNull { it.index }
            if (freeIndex == null) {
                LiveSeatStore.create(liveID).kickUserOutOfSeat(userID, completion())
                return
            }
            moveUser(userID, freeIndex, MoveSeatPolicy.ABORT_WHEN_OCCUPIED)
            return
        }
        val occupantID = seatList.firstOrNull { it.index == headlinerSeatIndex }?.userInfo?.userID.orEmpty()
        if (occupantID.isEmpty() || occupantID == userID) {
            moveUser(userID, headlinerSeatIndex, MoveSeatPolicy.ABORT_WHEN_OCCUPIED)
            return
        }
        val occupantName = store.seats.firstOrNull { it.index == headlinerSeatIndex }?.name ?: occupantID
        VoiceLoungeMain.postDelayed(ACTION_DELAY_MS) {
            replaceConfirmBag.clear()
            val dismissConfirm = onConfirm?.invoke(
                vlString(R.string.livekit_voicelounge_featured_host_replace_title),
                vlString(R.string.livekit_voicelounge_featured_host_replace_message, occupantName),
                vlString(R.string.livekit_voicelounge_featured_host_replace_confirm),
            ) {
                replaceConfirmBag.clear()
                moveUser(userID, headlinerSeatIndex, MoveSeatPolicy.SWAP_POSITION)
            } ?: return@postDelayed
            store.changes.subscribe {
                if (store.seats.firstOrNull { it.index == headlinerSeatIndex }?.userID == occupantID) return@subscribe
                replaceConfirmBag.clear()
                dismissConfirm()
            }.addTo(replaceConfirmBag)
        }
    }

    private fun moveUser(userID: String, index: Int, policy: MoveSeatPolicy) {
        LiveSeatStore.create(liveID).moveUserToSeat(userID, index, policy, completion())
    }

    private fun handleKick() {
        val userID = currentUserID
        if (userID.isEmpty()) return
        dismiss()
        val seatStore = LiveSeatStore.create(liveID)
        VoiceLoungeMain.postDelayed(ACTION_DELAY_MS) { seatStore.kickUserOutOfSeat(userID, completion()) }
    }

    private fun performSeatAction(onSuccess: () -> Unit = {}, action: (LiveSeatStore, CompletionHandler) -> Unit) {
        isMuteRequestInFlight = true
        val completion = completion { success ->
            isMuteRequestInFlight = false
            if (success) onSuccess()
            render()
        }
        action(LiveSeatStore.create(liveID), completion)
    }

    private fun completion(onFinish: ((Boolean) -> Unit)? = null): CompletionHandler = object : CompletionHandler {
        override fun onSuccess() {
            VoiceLoungeMain.post { onFinish?.invoke(true) }
        }

        override fun onFailure(code: Int, desc: String) {
            VoiceLoungeMain.post {
                LiveToast.show(voiceLoungeAppContext, VoiceLoungeErrorText.coGuest(code))
                onFinish?.invoke(false)
            }
        }
    }

    private fun navigationBarHeight(): Int {
        val insets = context.voiceLoungeActivity()?.window?.decorView?.rootWindowInsets ?: return 0
        return androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(insets)
            .getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom
    }

    private companion object {
        const val ACTION_DELAY_MS = 220L
    }
}

internal class VoiceLoungeSelfSeatPanel(context: Context, private val store: VoiceLoungeSeatStore) :
    BottomSheetView(context) {
    private val root = android.view.LayoutInflater.from(context)
        .inflate(R.layout.livekit_voicelounge_self_seat_panel, contentView, false)
    private val mute = root.findViewById<View>(R.id.livekit_voicelounge_self_seat_mute_row)
    private val muteIcon = root.findViewById<ImageView>(R.id.livekit_voicelounge_self_seat_mic_icon)
    private val muteLabel = root.findViewById<LiveText>(R.id.livekit_voicelounge_self_seat_mute)
    private val bag = VoiceLoungeBag()
    private var acceptsActions = false

    init {
        contentView.addView(root)
        muteIcon.background = ovalDrawable(whiteAlpha(0.08f))
        muteLabel.tone = LiveTheme.TextTone.SECONDARY
        mute.setPressAlpha()
        mute.setOnClickListener {
            if (!acceptsActions || !store.coGuest.isOnSeat) return@setOnClickListener
            if (!store.handleSelfMicButtonClick()) {
                LiveToast.showScoped(context, context.getString(R.string.livekit_voicelounge_seat_muted_by_host))
            }
            syncSeat()
        }
        root.findViewById<View>(R.id.livekit_voicelounge_self_seat_leave_icon).background =
            ovalDrawable(PanelStyle.DESTRUCTIVE_TINT)
        root.findViewById<LiveText>(R.id.livekit_voicelounge_self_seat_leave_label)
            .setTextColor(PanelStyle.DESTRUCTIVE_TINT)
        root.findViewById<View>(R.id.livekit_voicelounge_self_seat_leave).apply {
            setPressAlpha()
            setOnClickListener {
                if (!acceptsActions || !store.coGuest.isOnSeat) return@setOnClickListener
                dismiss()
                store.coGuest.leaveSeat()
            }
        }
    }

    fun show(bottomInset: Int) {
        if (isShowing || !render()) return
        val bottomPadding = ScreenUtil.dip2px(22f) + bottomInset
        root.setPaddingRelative(root.paddingStart, root.paddingTop, root.paddingEnd, bottomPadding)
        show()
    }

    override fun sheetWillPresent() {
        acceptsActions = true
        store.changes.subscribe(::syncSeat).addTo(bag)
        store.coGuest.changes.subscribe(::syncSeat).addTo(bag)
    }

    override fun sheetWillDismiss() {
        acceptsActions = false
        bag.clear()
    }

    override fun sheetDidDismiss() {
        acceptsActions = false
        bag.clear()
    }

    private fun syncSeat() {
        if (!render()) dismiss()
    }

    private fun render(): Boolean {
        if (!store.coGuest.isOnSeat) return false
        val muted = store.isSelfMicOff
        muteIcon.setImageResource(
            if (muted) R.drawable.livekit_voicelounge_bar_muted else R.drawable.livekit_voicelounge_bar_mic
        )
        muteLabel.setText(
            if (muted) R.string.livekit_voicelounge_living_unmute else R.string.livekit_voicelounge_living_mute
        )
        mute.contentDescription = muteLabel.text
        return true
    }
}

private object PanelStyle {
    const val HORIZONTAL_INSET = 16
    const val PROFILE_TOP = 62
    const val PROFILE_HEIGHT = 80
    const val CARD_SPACING = 12
    const val CARD_RADIUS = 16
    const val AVATAR_SIZE = 48
    const val ROW_HEIGHT = 56
    const val ROW_INSET = 16
    const val ICON_SIZE = 22
    const val BOTTOM_PADDING = 24
    const val LOCKED_ALPHA = 0.4f
    val DESTRUCTIVE_TINT = rgb(1.0f, 0.36f, 0.42f)
    val TOGGLE_ON_TINT = rgb(0.46f, 0.78f, 1f)
    val ROW_TINT = whiteAlpha(0.85f)
}

private class BadgeLabel(context: Context) : TextView(context) {
    init {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
        maxLines = 1
        setPadding(context.dp(6), context.dp(2), context.dp(6), context.dp(2))
    }

    fun apply(tint: Int) {
        setTextColor(tint)
        background = roundedDrawable(
            tint.withAlpha(0.16f), context.dp(4).toFloat(), maxOf(1, context.dp(0.5f)), tint.withAlpha(0.5f),
        )
    }
}

private class ActionRow(context: Context, @DrawableRes iconRes: Int, tint: Int = PanelStyle.ROW_TINT) :
    FrameLayout(context) {
    var title: CharSequence?
        get() = titleLabel.text
        set(value) {
            titleLabel.text = value
        }

    private val titleLabel = TextView(context)

    init {
        val iconView = ImageView(context).apply { setImageDrawable(tintedIcon(context, iconRes, tint)) }
        val iconSize = context.dp(PanelStyle.ICON_SIZE)
        val inset = context.dp(PanelStyle.ROW_INSET)
        addView(iconView, frameParams(iconSize, iconSize, Gravity.CENTER_VERTICAL or Gravity.START, start = inset))
        titleLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        val isDestructive = tint == PanelStyle.DESTRUCTIVE_TINT
        titleLabel.typeface = Typeface.create(if (isDestructive) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        titleLabel.setTextColor(tint)
        titleLabel.includeFontPadding = false
        titleLabel.maxLines = 1
        addView(
            titleLabel,
            frameParams(
                WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.START, start = inset + iconSize + context.dp(14),
                end = inset
            ),
        )
        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> alpha = 0.6f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> alpha = 1f
            }
            false
        }
    }
}

private class ToggleRow(context: Context, @DrawableRes iconRes: Int, title: String) : FrameLayout(context) {
    var onToggle: ((Boolean) -> Unit)? = null
    var onLockedTap: (() -> Unit)? = null
    var isLocked: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            toggleSwitch.isEnabled = !value
            val alpha = if (value) PanelStyle.LOCKED_ALPHA else 1f
            listOf(iconView, titleLabel, toggleSwitch).forEach { it.alpha = alpha }
        }
    var showsTopDivider: Boolean = false
        set(value) {
            field = value
            divider.visibility = if (value) View.VISIBLE else View.GONE
        }
    var title: CharSequence?
        get() = titleLabel.text
        set(value) {
            titleLabel.text = value
        }

    private val toggleSwitch = LiveSwitch(context)
    private val divider = View(context)
    private val titleLabel = TextView(context)
    private val iconView = ImageView(context)

    init {
        val inset = context.dp(PanelStyle.ROW_INSET)
        val iconSize = context.dp(PanelStyle.ICON_SIZE)
        setIcon(iconRes)
        addView(iconView, frameParams(iconSize, iconSize, Gravity.CENTER_VERTICAL or Gravity.START, start = inset))
        titleLabel.apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(PanelStyle.ROW_TINT)
            includeFontPadding = false
            maxLines = 1
        }
        toggleSwitch.onTrackColor = PanelStyle.TOGGLE_ON_TINT
        addView(toggleSwitch, frameParams(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.END, end = inset))
        addView(
            titleLabel,
            frameParams(
                WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.START,
                start = inset + iconSize + context.dp(14), end = inset + context.dp(51 + 10),
            ),
        )
        divider.setBackgroundColor(whiteAlpha(0.08f))
        divider.visibility = View.GONE
        addView(divider, frameParams(MATCH, maxOf(1, context.dp(0.5f)), Gravity.TOP, start = inset, end = inset))
        toggleSwitch.onCheckedChange = { onToggle?.invoke(it) }
        setOnClickListener { if (isLocked) onLockedTap?.invoke() }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = isLocked || super.onInterceptTouchEvent(ev)

    fun setOn(isOn: Boolean) = toggleSwitch.setChecked(isOn, animate = false)

    fun setIcon(@DrawableRes resId: Int) = iconView.setImageDrawable(tintedIcon(context, resId, PanelStyle.ROW_TINT))
}

private fun tintedIcon(context: Context, @DrawableRes resId: Int, tint: Int): Drawable? =
    ContextCompat.getDrawable(context, resId)?.mutate()?.apply { setTint(tint) }
