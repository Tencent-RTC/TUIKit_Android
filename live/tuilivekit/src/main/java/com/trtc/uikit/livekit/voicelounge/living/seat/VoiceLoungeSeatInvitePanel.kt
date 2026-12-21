package com.trtc.uikit.livekit.voicelounge.living.seat

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.log.LiveKitLog
import com.trtc.uikit.livekit.common.theme.BottomSheetView
import com.trtc.uikit.livekit.common.theme.LiveSwitch
import com.trtc.uikit.livekit.common.theme.LiveTheme
import com.trtc.uikit.livekit.common.theme.LiveToast
import com.trtc.uikit.livekit.common.theme.ScreenUtil
import com.trtc.uikit.livekit.voicelounge.MATCH
import com.trtc.uikit.livekit.voicelounge.voiceLoungeActivity
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeBag
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeMain
import com.trtc.uikit.livekit.voicelounge.WRAP
import com.trtc.uikit.livekit.voicelounge.addTo
import com.trtc.uikit.livekit.voicelounge.blackAlpha
import com.trtc.uikit.livekit.voicelounge.clipOval
import com.trtc.uikit.livekit.voicelounge.dp
import com.trtc.uikit.livekit.voicelounge.frameParams
import com.trtc.uikit.livekit.voicelounge.linearParams
import com.trtc.uikit.livekit.voicelounge.living.coguest.VoiceLoungeCoGuestStore
import com.trtc.uikit.livekit.voicelounge.living.coguest.VoiceLoungeErrorText
import com.trtc.uikit.livekit.voicelounge.loadUrl
import com.trtc.uikit.livekit.voicelounge.ovalDrawable
import com.trtc.uikit.livekit.voicelounge.roundedDrawable
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeColor
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeSkin
import com.trtc.uikit.livekit.voicelounge.singleLineEnd
import com.trtc.uikit.livekit.voicelounge.tint
import com.trtc.uikit.livekit.voicelounge.voiceLoungeAppContext
import com.trtc.uikit.livekit.voicelounge.voiceLoungeText
import com.trtc.uikit.livekit.voicelounge.whiteAlpha
import com.trtc.uikit.livekit.voicelounge.withAlpha
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.live.CoGuestStore
import io.trtc.tuikit.atomicxcore.api.live.LiveAudienceStore
import io.trtc.tuikit.atomicxcore.api.live.LiveSeatStore
import io.trtc.tuikit.atomicxcore.api.live.LiveUserInfo
import io.trtc.tuikit.atomicxcore.api.live.SeatInfo
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

internal class VoiceLoungeSeatInvitePanel(
    context: Context,
    private val store: VoiceLoungeSeatStore,
) : BottomSheetView(context) {
    private val liveID get() = store.liveID
    private val coGuest get() = store.coGuest
    private val profileCard = FrameLayout(context)
    private val profileIconBackground = FrameLayout(context)
    private val profileMicIcon = ImageView(context)
    private val profileLockIcon = ImageView(context)
    private val profileTitle = voiceLoungeText(context, LiveTheme.TextRole.ACTION)
    private val profileMeta = voiceLoungeText(context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY)
    private val lockCard = FrameLayout(context)
    private val lockLabel = voiceLoungeText(context, LiveTheme.TextRole.BODY, LiveTheme.TextTone.SECONDARY)
    private val lockSwitch = LiveSwitch(context)
    private val card = FrameLayout(context)
    private val cardTitle = voiceLoungeText(context, LiveTheme.TextRole.ACTION)
    private val divider = View(context)
    private val scrollView = ScrollView(context)
    private val listView = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val emptyLabel = voiceLoungeText(
        context, LiveTheme.TextRole.BODY, LiveTheme.TextTone.TERTIARY, Gravity.CENTER_HORIZONTAL,
    )

    private var seatIndex = -1
    private var audienceList: List<LiveUserInfo> = emptyList()
    private var pendingLock: Boolean? = null
    private var moveInFlight = false

    private var tappedLocked: Boolean = false
    private var skin = VoiceLoungeSkin.defaultSkin
    private var scope: CoroutineScope? = null
    private val bag = VoiceLoungeBag()
    private val logger = LiveKitLog.getVoiceRoomLogger("VoiceLoungeSeatInvitePanel")

    override val sheetHeight: Int
        get() {
            if (!isLocked) return context.dp(InviteStyle.UNLOCKED_HEIGHT)
            val content =
                InviteStyle.CONTENT_TOP + InviteStyle.PROFILE_HEIGHT + InviteStyle.CARD_GAP + InviteStyle.LOCK_HEIGHT + InviteStyle.LOCKED_BOTTOM_PADDING
            return context.dp(content) + navigationBottom()
        }

    init {
        setupViews()
        setupStyles()
        lockSwitch.onCheckedChange = { toggleLock(it) }
    }

    private fun setupViews() {
        val inset = context.dp(InviteStyle.HORIZONTAL_INSET)
        contentView.addView(
            profileCard,
            frameParams(
                MATCH, context.dp(InviteStyle.PROFILE_HEIGHT), Gravity.TOP,
                start = inset, end = inset, top = context.dp(InviteStyle.CONTENT_TOP),
            ),
        )
        val iconSize = context.dp(InviteStyle.PROFILE_ICON_SIZE)
        profileCard.addView(
            profileIconBackground, frameParams(iconSize, iconSize, Gravity.CENTER_VERTICAL, start = context.dp(16)),
        )
        profileIconBackground.addView(profileMicIcon, frameParams(context.dp(26), context.dp(26), Gravity.CENTER))
        profileIconBackground.addView(profileLockIcon, frameParams(iconSize, iconSize, Gravity.CENTER))
        val textStart = context.dp(16) + iconSize + context.dp(16)
        val profileHeight = context.dp(InviteStyle.PROFILE_HEIGHT)
        profileCard.addView(
            profileTitle,
            frameParams(
                MATCH, WRAP, Gravity.BOTTOM, start = textStart, end = context.dp(16),
                bottom = profileHeight / 2 + context.dp(2)
            ),
        )
        profileCard.addView(
            profileMeta,
            frameParams(
                MATCH, WRAP, Gravity.TOP, start = textStart, end = context.dp(16),
                top = profileHeight / 2 + context.dp(4)
            ),
        )

        val lockTop = InviteStyle.CONTENT_TOP + InviteStyle.PROFILE_HEIGHT + InviteStyle.CARD_GAP
        contentView.addView(
            lockCard,
            frameParams(
                MATCH, context.dp(InviteStyle.LOCK_HEIGHT), Gravity.TOP,
                start = inset, end = inset, top = context.dp(lockTop),
            ),
        )
        lockCard.addView(lockLabel, frameParams(WRAP, WRAP, Gravity.CENTER_VERTICAL, start = context.dp(16)))
        lockCard.addView(
            lockSwitch,
            frameParams(context.dp(51), context.dp(31), Gravity.CENTER_VERTICAL or Gravity.END, end = context.dp(16)),
        )

        val cardTop = lockTop + InviteStyle.LOCK_HEIGHT + InviteStyle.CARD_GAP
        contentView.addView(
            card,
            frameParams(
                MATCH, MATCH, Gravity.TOP,
                start = inset, end = inset, top = context.dp(cardTop), bottom = context.dp(12),
            ),
        )
        card.addView(cardTitle, frameParams(WRAP, WRAP, Gravity.TOP, start = context.dp(16), top = context.dp(16)))
        card.addView(
            divider,
            frameParams(
                MATCH, context.dp(1), Gravity.TOP, start = context.dp(16), end = context.dp(16), top = context.dp(46),
            ),
        )
        card.addView(scrollView, frameParams(MATCH, MATCH, Gravity.TOP, top = context.dp(51)))
        scrollView.addView(listView, FrameLayout.LayoutParams(MATCH, WRAP))
        card.addView(
            emptyLabel,
            frameParams(MATCH, WRAP, Gravity.TOP, start = context.dp(20), end = context.dp(20), top = context.dp(87)),
        )
    }

    private fun setupStyles() {
        sheetTitle = context.getString(R.string.livekit_voicelounge_seat_sheet_title)
        lockLabel.text = context.getString(R.string.livekit_voicelounge_seat_lock_toggle)
        listOf(profileCard, lockCard, card).forEach {
            it.background = roundedDrawable(
                blackAlpha(0.25f), context.dp(16).toFloat(), context.dp(1), VoiceLoungeColor.overlayHair
            )
        }
        profileIconBackground.background = ovalDrawable(VoiceLoungeColor.overlaySoft)
        profileMicIcon.setImageDrawable(
            ContextCompat.getDrawable(context, R.drawable.livekit_coguest_seat_mic)?.mutate()?.apply {
                setTint(InviteStyle.profileIconTint)
            },
        )
        profileMicIcon.scaleType = ImageView.ScaleType.FIT_CENTER
        profileLockIcon.setImageResource(R.drawable.livekit_voicelounge_empty_seat_lock)
        profileLockIcon.tint(InviteStyle.profileIconTint)
        profileTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        profileTitle.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        profileTitle.singleLineEnd()
        profileMeta.singleLineEnd()
        divider.setBackgroundColor(VoiceLoungeColor.overlaySoft)
        scrollView.isVerticalScrollBarEnabled = false
        scrollView.clipToPadding = false
        scrollView.setPadding(0, 0, 0, context.dp(12))
    }

    fun show(seatIndex: Int, isLocked: Boolean, skin: VoiceLoungeSkin) {
        this.seatIndex = seatIndex
        this.skin = skin
        this.tappedLocked = isLocked
        pendingLock = null
        moveInFlight = false
        scrollView.scrollTo(0, 0)
        lockSwitch.onTrackColor = skin.mid
        (card.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.bottomMargin = context.dp(12) + navigationBottom()
            card.layoutParams = it
        }
        renderProfile(isLocked)
        card.visibility = if (isLocked) View.GONE else View.VISIBLE
        show()
    }

    override fun sheetWillPresent() = subscribe()

    override fun sheetWillDismiss() = unsubscribe()

    override fun sheetDidDismiss() {
        unsubscribe()
        audienceList = emptyList()
        pendingLock = null
        tappedLocked = false
    }

    private fun subscribe() {
        unsubscribe()
        val activeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = activeScope
        val audienceStore = LiveAudienceStore.create(liveID)
        activeScope.launch {
            audienceStore.liveAudienceState.audienceList.collect {
                audienceList = it
                render()
            }
        }
        val liveID = liveID
        audienceStore.fetchAudienceList(object : CompletionHandler {
            override fun onSuccess() = Unit
            override fun onFailure(code: Int, desc: String) {
                logger.warn("refresh audience list failed liveID=$liveID code=$code message=$desc")
            }
        })
        activeScope.launch { LiveSeatStore.create(liveID).liveSeatState.seatList.collect { applySeatList(it) } }
        coGuest.changes.subscribe { render() }.addTo(bag)
        render()
    }

    private fun unsubscribe() {
        scope?.cancel()
        scope = null
        bag.clear()
    }

    private fun applySeatList(list: List<SeatInfo>) {
        val seat = list.firstOrNull { it.index == seatIndex }
        if (seat != null && seat.userInfo.userID.isNotEmpty()) {
            dismiss()
            return
        }
        if (pendingLock == sdkLocked) pendingLock = null
        render()
    }

    private val sdkLocked: Boolean
        get() {
            val seat = LiveSeatStore.create(liveID).liveSeatState.seatList.value.firstOrNull { it.index == seatIndex }
            return seat?.isLocked ?: tappedLocked
        }

    private val isLocked: Boolean get() = pendingLock ?: sdkLocked

    private val candidates: List<LiveUserInfo>
        get() {
            val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
            val onSeatIDs = LiveSeatStore.create(liveID).liveSeatState.seatList.value.map { it.userInfo.userID }
                .filter { it.isNotEmpty() }.toSet()
            val seen = HashSet<String>()
            return audienceList.filter {
                it.userID.isNotEmpty() && it.userID != selfID && it.userID !in onSeatIDs && seen.add(it.userID)
            }
        }

    private fun toggleLock(locked: Boolean) {
        if (seatIndex < 0) return
        if (coGuest.isSeatInviting(seatIndex)) {
            LiveToast.show(
                voiceLoungeAppContext, context.getString(R.string.livekit_voicelounge_seat_lock_invite_in_progress),
            )
            render()
            return
        }
        pendingLock = locked
        render()
        val store = LiveSeatStore.create(liveID)
        val completion = object : CompletionHandler {
            override fun onSuccess() = Unit
            override fun onFailure(code: Int, desc: String) {
                VoiceLoungeMain.post {
                    LiveToast.show(voiceLoungeAppContext, VoiceLoungeErrorText.coGuest(code))
                    pendingLock = null
                    render()
                }
            }
        }
        if (locked) {
            store.lockSeat(seatIndex, completion)
            dismiss()
        } else {
            store.unlockSeat(seatIndex, completion)
        }
    }

    private fun render() {
        val locked = isLocked
        lockSwitch.setChecked(locked, animate = false)
        lockSwitch.isEnabled = pendingLock == null && !moveInFlight
        val alpha = if (coGuest.isSeatInviting(seatIndex) || !lockSwitch.isEnabled) 0.4f else 1f
        lockLabel.alpha = alpha
        lockSwitch.alpha = alpha
        renderProfile(locked)
        renderSeatActions(locked)
        if (isShowing) updateSheetHeight(animated = true)
    }

    private fun renderSeatActions(locked: Boolean) {
        card.visibility = if (locked) View.GONE else View.VISIBLE
        listView.removeAllViews()
        if (locked) return
        val audience = candidates
        val moveCandidates = if (pendingLock == null) store.moveCandidates(seatIndex) else emptyList()
        val inviteTitle = context.getString(R.string.livekit_voicelounge_seat_invitable, audience.size.toString())
        cardTitle.text = if (moveCandidates.isEmpty()) inviteTitle else {
            context.getString(R.string.livekit_voicelounge_seat_move_title, moveCandidates.size)
        }
        emptyLabel.text = context.getString(R.string.livekit_voicelounge_comic_invite_empty)
        emptyLabel.visibility = if (audience.isEmpty() && moveCandidates.isEmpty()) View.VISIBLE else View.GONE
        moveCandidates.forEach { seat ->
            val user = seat.userInfo
            val name = user.userName.ifEmpty { user.userID }
            addActionRow {
                bindMove(name, user.avatarURL, seat.index, seatIndex, enabled = !moveInFlight)
                onTap = { moveUser(seat) }
            }
        }
        if (moveCandidates.isNotEmpty() && audience.isNotEmpty()) {
            val title = voiceLoungeText(context, LiveTheme.TextRole.ACTION, text = inviteTitle)
            val inset = ScreenUtil.dip2px(16f)
            listView.addView(title, linearParams(MATCH, WRAP, start = inset, end = inset, top = inset))
        }
        audience.forEach { user ->
            addActionRow {
                bind(
                    user,
                    hasReceivedApplication = hasReceivedApplication(user.userID),
                    hasSentInvitation = hasSentInvitation(user.userID),
                    isHostActionInFlight = moveInFlight || coGuest.isHostActionInFlight(user.userID),
                    skin = skin,
                )
                onTap = { handleCoGuestAction(user) }
            }
        }
    }

    private fun addActionRow(bind: InviteRow.() -> Unit) {
        listView.addView(
            InviteRow(context).apply(bind), linearParams(MATCH, ScreenUtil.dip2px(InviteRow.HEIGHT.toFloat()))
        )
    }

    private fun moveUser(seat: SeatInfo) {
        val activeScope = scope ?: return
        if (moveInFlight || pendingLock != null) return
        moveInFlight = true
        val completion = object : CompletionHandler {
            override fun onSuccess() = VoiceLoungeMain.post {
                if (scope === activeScope) dismiss()
            }

            override fun onFailure(code: Int, desc: String) = VoiceLoungeMain.post {
                if (scope !== activeScope) return@post
                moveInFlight = false
                LiveToast.show(voiceLoungeAppContext, VoiceLoungeErrorText.coGuest(code))
                render()
            }
        }
        if (store.moveUserToSeat(seat.userInfo.userID, seat.index, seatIndex, completion)) {
            if (scope === activeScope) render()
        } else {
            moveInFlight = false
            render()
        }
    }

    private fun renderProfile(locked: Boolean) {
        val status = context.getString(
            if (locked) R.string.livekit_voicelounge_seat_locked_seat else R.string.livekit_voicelounge_seat_empty_seat,
        )
        profileMicIcon.visibility = if (locked) View.GONE else View.VISIBLE
        profileLockIcon.visibility = if (locked) View.VISIBLE else View.GONE
        profileTitle.text = status
        profileMeta.text = context.getString(R.string.livekit_voicelounge_seat_seat_meta, seatIndex, status)
    }

    private fun handleCoGuestAction(user: LiveUserInfo) {
        when {
            hasReceivedApplication(user.userID) -> {
                coGuest.acceptApplication(user.userID)
                dismiss()
            }

            hasSentInvitation(user.userID) -> coGuest.cancelInvitation(user.userID)
            else -> {
                val name = user.userName.ifEmpty { user.userID }
                val text = context.getString(R.string.livekit_voicelounge_comic_invited, name)
                dismiss { LiveToast.show(voiceLoungeAppContext, text) }
                coGuest.inviteToSeat(user.userID, seatIndex)
            }
        }
    }

    private fun hasReceivedApplication(userID: String): Boolean =
        CoGuestStore.create(liveID).coGuestState.applicants.value.any { it.userID == userID }

    private fun hasSentInvitation(userID: String): Boolean =
        CoGuestStore.create(liveID).coGuestState.invitees.value.any { it.userID == userID }

    private fun navigationBottom(): Int {
        val insets = context.voiceLoungeActivity()?.window?.decorView?.rootWindowInsets ?: contentView.rootWindowInsets
        ?: return 0
        return WindowInsetsCompat.toWindowInsetsCompat(insets)
            .getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
    }

    private class InviteRow(context: Context) : FrameLayout(context) {
        var onTap: (() -> Unit)? = null

        private val avatarView = ImageView(context)
        private val nameLabel = voiceLoungeText(context, LiveTheme.TextRole.BODY, LiveTheme.TextTone.SECONDARY)
        private val sourceLabel = voiceLoungeText(context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY)
        private val button = TextView(context)

        init {
            avatarView.scaleType = ImageView.ScaleType.CENTER_CROP
            avatarView.background = ovalDrawable(VoiceLoungeColor.overlayBase)
            avatarView.clipOval()
            addView(avatarView, frameParams(dp(40), dp(40), Gravity.CENTER_VERTICAL, start = dp(16)))
            val identity = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            nameLabel.singleLineEnd()
            identity.addView(nameLabel, linearParams(WRAP, WRAP, 1f))
            sourceLabel.singleLineEnd()
            val padding = ScreenUtil.dip2px(6f)
            val verticalPadding = ScreenUtil.dip2px(2f)
            sourceLabel.background = roundedDrawable(VoiceLoungeColor.overlaySoft, ScreenUtil.dip2px(10f).toFloat())
            sourceLabel.setPadding(padding, verticalPadding, padding, verticalPadding)
            identity.addView(sourceLabel, linearParams(WRAP, WRAP, start = padding))
            addView(
                identity, frameParams(MATCH, WRAP, Gravity.CENTER_VERTICAL, start = dp(68), end = dp(16 + 76 + 12)),
            )
            button.gravity = Gravity.CENTER
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            button.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            button.includeFontPadding = false
            button.setOnClickListener { onTap?.invoke() }
            addView(button, frameParams(dp(76), dp(40), Gravity.CENTER_VERTICAL or Gravity.END, end = dp(16)))
        }

        fun bind(
            user: LiveUserInfo, hasReceivedApplication: Boolean, hasSentInvitation: Boolean,
            isHostActionInFlight: Boolean, skin: VoiceLoungeSkin
        ) {
            bindIdentity(user.userName.ifEmpty { user.userID }, user.avatarURL)
            sourceLabel.visibility = View.GONE
            val useCancelStyle = hasSentInvitation && !hasReceivedApplication
            val title = when {
                hasReceivedApplication -> R.string.livekit_voicelounge_comic_connect
                hasSentInvitation -> R.string.livekit_voicelounge_comic_cancel_invite
                else -> R.string.livekit_voicelounge_comic_invite
            }
            bindAction(title, neutral = useCancelStyle, accent = skin.mid, enabled = !isHostActionInFlight)
        }

        fun bindMove(name: String, avatarURL: String, sourceIndex: Int, targetIndex: Int, enabled: Boolean) {
            bindIdentity(name, avatarURL)
            sourceLabel.text = context.getString(R.string.livekit_voicelounge_seat_move_source, sourceIndex)
            sourceLabel.visibility = View.VISIBLE
            bindAction(R.string.livekit_voicelounge_seat_move, neutral = true, accent = 0, enabled = enabled)
            button.contentDescription = context.getString(
                R.string.livekit_voicelounge_seat_move_accessibility, name, targetIndex,
            )
        }

        private fun bindIdentity(name: String, avatarURL: String) {
            avatarView.loadUrl(avatarURL, R.drawable.livekit_livelist_default_avatar)
            nameLabel.text = name
        }

        private fun bindAction(title: Int, neutral: Boolean, accent: Int, enabled: Boolean) {
            button.setText(title)
            button.setTextColor(whiteAlpha(if (neutral) 0.7f else 0.9f))
            button.background = roundedDrawable(
                if (neutral) VoiceLoungeColor.overlaySoft else accent.withAlpha(0.35f),
                ScreenUtil.dip2px(10f).toFloat(), ScreenUtil.dip2px(1f),
                if (neutral) whiteAlpha(0.15f) else accent,
            )
            button.isEnabled = enabled
            button.alpha = if (enabled) 1f else 0.5f
        }

        companion object {
            const val HEIGHT = 64
        }
    }
}

private object InviteStyle {
    const val HORIZONTAL_INSET = 16
    const val CONTENT_TOP = 66
    const val PROFILE_HEIGHT = 88
    const val PROFILE_ICON_SIZE = 52
    const val CARD_GAP = 12
    const val LOCK_HEIGHT = 56
    const val LOCKED_BOTTOM_PADDING = 28
    const val UNLOCKED_HEIGHT = 520
    val profileIconTint = whiteAlpha(0.8f)
}
