package com.trtc.uikit.livekit.voicelounge.living.end

import android.content.Context
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.theme.imageloader.ImageLoader
import com.trtc.uikit.livekit.voicelounge.rgb
import io.trtc.tuikit.atomicxcore.api.live.LoungeInfo

internal class VoiceLoungeAudienceEndView(context: Context) : FrameLayout(context) {
    var onBack: (() -> Unit)? = null
    var onSwipeUp: (() -> Unit)? = null

    private val titleView: TextView
    private val avatarView: ImageView
    private val nameView: TextView

    private val swipeDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (velocityY >= -SWIPE_VELOCITY_THRESHOLD) return false
                onSwipeUp?.invoke()
                return true
            }
        },
    )

    init {
        setBackgroundColor(rgb(0.06f, 0.07f, 0.10f))
        visibility = View.GONE
        isClickable = true
        isFocusable = true
        LayoutInflater.from(context).inflate(R.layout.livekit_voicelounge_audience_end, this, true)
        titleView = findViewById(R.id.tv_voicelounge_end_title)
        avatarView = findViewById(R.id.iv_voicelounge_end_avatar)
        nameView = findViewById(R.id.tv_voicelounge_end_name)
        val backButton = findViewById<AppCompatImageButton>(R.id.btn_voicelounge_end_back)
        backButton.setOnClickListener { onBack?.invoke() }
        val backTopMargin = (backButton.layoutParams as LayoutParams).topMargin
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val safeTop =
                insets.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()).top
            val params = backButton.layoutParams as LayoutParams
            val topMargin = safeTop + backTopMargin
            if (params.topMargin != topMargin) {
                params.topMargin = topMargin
                backButton.layoutParams = params
            }
            insets
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (onSwipeUp != null) swipeDetector.onTouchEvent(ev)
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onSwipeUp != null) swipeDetector.onTouchEvent(event)
        return super.onTouchEvent(event)
    }

    fun show(lounge: LoungeInfo, reason: String? = null) {
        titleView.text = reason?.takeIf { it.isNotEmpty() } ?: context.getString(R.string.livelist_live_ended)
        nameView.text = lounge.ownerInfo.userName.ifEmpty { lounge.ownerInfo.userID }
        ImageLoader.loadAvatar(avatarView, lounge.ownerInfo.avatarURL, R.drawable.livekit_livelist_default_avatar)
        visibility = View.VISIBLE
        bringToFront()
    }

    fun hide() {
        visibility = View.GONE
    }

    private companion object {
        const val SWIPE_VELOCITY_THRESHOLD = 600f
    }
}
