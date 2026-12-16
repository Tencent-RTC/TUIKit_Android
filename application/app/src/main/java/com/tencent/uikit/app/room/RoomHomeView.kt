package com.tencent.uikit.app.room

import android.content.Context
import android.content.Intent
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import com.tencent.uikit.app.R
import com.trtc.uikit.roomkit.base.avatar.RoomAvatar
import com.trtc.uikit.roomkit.base.util.getDisplayName
import com.trtc.uikit.roomkit.preroom.schedule.RoomScheduleActivity
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.login.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class RoomHomeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val avatar: RoomAvatar
    private val titleText: AppCompatTextView
    private var loginJob: Job? = null
    private var profilePopup: RoomHomeProfilePopup? = null

    var onQuickStart: (() -> Unit)? = null
    var onJoin: (() -> Unit)? = null
    var onOpenSettings: (() -> Unit)? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.app_home_view, this, true)
        avatar = findViewById(R.id.avatar)
        titleText = findViewById(R.id.home_title)
        findViewById<View>(R.id.quick_meeting_button).setOnClickListener {
            onQuickStart?.invoke()
        }
        findViewById<View>(R.id.join_button).setOnClickListener {
            onJoin?.invoke()
        }
        findViewById<View>(R.id.schedule_button).setOnClickListener {
            context.startActivity(Intent(context, RoomScheduleActivity::class.java))
        }
        avatar.setOnClickListener { showProfilePopup() }
    }

    private fun showProfilePopup() {
        if (profilePopup != null) return
        val popup = RoomHomeProfilePopup(context)
        popup.onSettings = {
            closeProfilePopup()
            onOpenSettings?.invoke()
        }
        popup.onDismiss = { profilePopup = null }
        profilePopup = popup
        popup.show()
    }

    private fun closeProfilePopup() {
        profilePopup?.dismiss()
        profilePopup = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        observeUserInfo()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        loginJob?.cancel()
        loginJob = null
    }

    internal fun applyTheme() {
        val primary = ContextCompat.getColor(context, R.color.app_fg_primary)
        getChildAt(0).background = AppCompatResources.getDrawable(context, R.drawable.app_bg_page)
        listOf(
            titleText,
            findViewById<TextView>(R.id.quick_meeting_label),
            findViewById<TextView>(R.id.join_label),
            findViewById<TextView>(R.id.schedule_label),
            findViewById<TextView>(R.id.schedule_title),
        ).forEach { it.setTextColor(primary) }
        findViewById<View>(R.id.quick_meeting_button).background =
            AppCompatResources.getDrawable(context, R.drawable.app_bg_home_entry_icon)
        findViewById<View>(R.id.join_button).background =
            AppCompatResources.getDrawable(context, R.drawable.app_bg_home_entry_icon)
        findViewById<View>(R.id.join_well).background =
            AppCompatResources.getDrawable(context, R.drawable.app_bg_home_icon_tile)
        findViewById<View>(R.id.schedule_button).background =
            AppCompatResources.getDrawable(context, R.drawable.app_bg_home_entry_icon)
        findViewById<View>(R.id.schedule_panel).background =
            AppCompatResources.getDrawable(context, R.drawable.app_bg_home_card)
        findViewById<View>(R.id.schedule_bar).background =
            AppCompatResources.getDrawable(context, R.drawable.app_bg_home_primary_pill)
        findViewById<ImageView>(R.id.quick_meeting_icon).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.app_icon_quick_meeting),
        )
        findViewById<ImageView>(R.id.join_icon).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.app_icon_plus),
        )
        findViewById<ImageView>(R.id.schedule_icon).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.app_icon_calendar),
        )
    }

    private fun observeUserInfo() {
        loginJob?.cancel()
        loginJob = CoroutineScope(Dispatchers.Main).launch {
            LoginStore.shared.loginState.loginUserInfo.collect { userInfo ->
                updateUserInfo(userInfo)
            }
        }
    }

    private fun updateUserInfo(userInfo: UserProfile?) {
        if (userInfo == null) return
        val displayName = userInfo.getDisplayName()
        titleText.text = displayName
        avatar.text = displayName
        avatar.url = userInfo.avatarURL
    }
}
