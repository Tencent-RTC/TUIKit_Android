package com.trtc.uikit.roomkit.inroom.features.roomview

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.trtc.uikit.roomkit.R

class RoomPageIndicatorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    var onPreviousPage: (() -> Unit)? = null
    var onNextPage: (() -> Unit)? = null

    private val pageIndicator: TextView by lazy { findViewById(R.id.page_indicator_label) }
    private val previousPageButton: ImageView by lazy { findViewById(R.id.page_previous_icon) }
    private val nextPageButton: ImageView by lazy { findViewById(R.id.page_next_icon) }

    private var isVisible = false
    private var currentPage = 0
    private var pageCount = 0

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_room_page_indicator_view, this, true)
        previousPageButton.setOnClickListener { onPreviousPage?.invoke() }
        nextPageButton.setOnClickListener { onNextPage?.invoke() }
    }

    fun update(currentPage: Int, pageCount: Int) {
        this.currentPage = currentPage
        this.pageCount = pageCount
        pageIndicator.text = context.getString(R.string.roomkit_room_view_page_number, currentPage + 1, pageCount)
        val hasPrevious = currentPage > 0
        val hasNext = currentPage < pageCount - 1
        previousPageButton.isEnabled = hasPrevious
        nextPageButton.isEnabled = hasNext
        if (!isVisible) return
        previousPageButton.alpha = if (hasPrevious) 1f else DISABLED_ALPHA
        nextPageButton.alpha = if (hasNext) 1f else DISABLED_ALPHA
    }

    fun show() {
        if (pageCount <= 1) return
        isVisible = true
        listOf(previousPageButton, nextPageButton, pageIndicator).forEach { view ->
            view.visibility = VISIBLE
            view.animate().cancel()
        }
        update(currentPage, pageCount)
        pageIndicator.animate().alpha(1f).setDuration(ANIMATION_DURATION).start()
        previousPageButton.animate()
            .alpha(if (previousPageButton.isEnabled) 1f else DISABLED_ALPHA)
            .setDuration(ANIMATION_DURATION)
            .start()
        nextPageButton.animate()
            .alpha(if (nextPageButton.isEnabled) 1f else DISABLED_ALPHA)
            .setDuration(ANIMATION_DURATION)
            .start()
        scheduleAutoHide()
    }

    fun hide() {
        cancelAutoHide()
        isVisible = false
        listOf(previousPageButton, nextPageButton, pageIndicator).forEach { view ->
            view.animate().cancel()
            view.animate().alpha(0f).setDuration(ANIMATION_DURATION)
                .withEndAction { view.visibility = GONE }
                .start()
        }
    }

    fun handleStageTap() {
        if (isVisible) hide() else show()
    }

    override fun onDetachedFromWindow() {
        cancelAutoHide()
        super.onDetachedFromWindow()
    }

    private fun scheduleAutoHide() {
        cancelAutoHide()
        postDelayed(hideRunnable, AUTO_HIDE_DELAY)
    }

    private fun cancelAutoHide() {
        removeCallbacks(hideRunnable)
    }

    private val hideRunnable = Runnable { hide() }

    companion object {
        private const val ANIMATION_DURATION = 160L
        private const val DISABLED_ALPHA = 0.22f
        private const val AUTO_HIDE_DELAY = 2500L
    }
}
