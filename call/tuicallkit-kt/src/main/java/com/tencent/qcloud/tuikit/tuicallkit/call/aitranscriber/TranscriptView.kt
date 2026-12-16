package com.tencent.qcloud.tuikit.tuicallkit.call.aitranscriber

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.tencent.qcloud.tuikit.tuicallkit.R
import com.tencent.qcloud.tuikit.tuicallkit.call.CallKitConfig
import com.tencent.qcloud.tuikit.tuicallkit.common.dp
import io.trtc.tuikit.atomicxcore.api.ai.AITranscriberStore
import io.trtc.tuikit.atomicxcore.api.ai.TranscriberMessage
import io.trtc.tuikit.atomicxcore.api.ai.TranslationLanguage
import io.trtc.tuikit.atomicxcore.api.call.CallStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

internal class TranscriptView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    var onTap: (() -> Unit)? = null

    var availableMaxHeight: Int? = null
        set(value) {
            if (field == value) return
            field = value
            commitLayout()
        }

    val hasContent: Boolean
        get() = isHintVisible || groups.isNotEmpty()

    private val hintLabel = TextView(context).apply {
        text = context.getString(R.string.tuicallkit_cc_enabled_hint)
        setTextColor(HINT_TEXT_COLOR)
        includeFontPadding = false
        gravity = Gravity.CENTER
        setPadding(0, HINT_VERTICAL_PADDING_DP.dp(context), 0, HINT_VERTICAL_PADDING_DP.dp(context))
    }
    private var subscribeJob: Job? = null
    private var transcriberJob: Job? = null
    private var subscribedCallId = ""
    private var latestMessages: List<TranscriberMessage> = emptyList()
    private val groups = mutableListOf<CaptionGroup>()
    private val rowViews = mutableMapOf<String, CaptionRow>()
    private val retiredSegmentIds = mutableSetOf<String>()
    private val silenceTimers = mutableMapOf<String, Runnable>()
    private val hintRunnable = Runnable { endHint() }
    private var isHintVisible = false
    private var needsInitialSnapshot = true
    private var heightAnimator: ValueAnimator? = null
    private val motionInterpolator = PathInterpolator(0.22f, 0.61f, 0.36f, 1f)
    private val listLayout = LinearLayout(context).apply { orientation = VERTICAL }
    private val scrollView = CaptionScrollView(context)

    private val animationsEnabled: Boolean
        get() = isAttachedToWindow && isShown
            && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())

    init {
        orientation = VERTICAL
        gravity = Gravity.BOTTOM
        background = GradientDrawable().apply {
            setColor(CARD_COLOR)
            cornerRadius = 12f.dp(context).toFloat()
        }
        setPadding(12.dp(context), 10.dp(context), 12.dp(context), 10.dp(context))
        clipToPadding = true
        clipChildren = true
        alpha = 0f
        isClickable = false

        scrollView.overScrollMode = OVER_SCROLL_NEVER
        scrollView.isFillViewport = false
        scrollView.onTap = { if (hasContent) onTap?.invoke() }
        scrollView.addView(listLayout, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        return hasContent && super.dispatchTouchEvent(ev)
    }

    fun showEnabledHint() {
        removeCallbacks(hintRunnable)
        rowViews.values.forEach { listLayout.removeView(it.root) }
        rowViews.clear()
        isHintVisible = true
        styleHint()
        if (hintLabel.parent == null) {
            listLayout.addView(hintLabel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            prepareEntering(hintLabel)
        }
        commitLayout()
        postDelayed(hintRunnable, HINT_DURATION_MS)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        subscribeState()
    }

    override fun onDetachedFromWindow() {
        subscribeJob?.cancel()
        subscribeJob = null
        transcriberJob?.cancel()
        transcriberJob = null
        subscribedCallId = ""
        resetStream(retireCurrent = false)
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val max = availableMaxHeight
        val spec = if (max != null && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) {
            MeasureSpec.makeMeasureSpec(max.coerceAtLeast(0), MeasureSpec.AT_MOST)
        } else {
            heightMeasureSpec
        }
        super.onMeasure(widthMeasureSpec, spec)
    }

    private fun subscribeState() {
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main + SupervisorJob()).launch {
            launch {
                CallStore.shared.observerState.activeCall
                    .distinctUntilChanged { old, new -> old.callId == new.callId }
                    .collect { subscribeTranscriber(it.callId) }
            }
            launch {
                CallKitConfig.shared.transcriptionChanged.collect { applyConfigChange() }
            }
        }
    }

    private fun subscribeTranscriber(callId: String) {
        if (callId == subscribedCallId) return
        subscribedCallId = callId
        transcriberJob?.cancel()
        transcriberJob = null
        resetStream(retireCurrent = false)
        latestMessages = emptyList()
        retiredSegmentIds.clear()
        needsInitialSnapshot = true
        if (callId.isEmpty()) return
        val store = AITranscriberStore.create(callId)
        transcriberJob = CoroutineScope(Dispatchers.Main + SupervisorJob()).launch {
            store.transcriberState.realtimeMessageList.collect { applyMessages(it) }
        }
    }

    private fun applyConfigChange() {
        if (!CallKitConfig.shared.enableAITranscriber) {
            resetStream(retireCurrent = true)
            return
        }
        groups.forEach { rowViews[it.speakerId]?.bind(it.message) }
        if (isHintVisible) styleHint()
        commitLayout()
    }

    private fun styleHint() {
        val size = CallKitConfig.shared.transcriptFontSize
        hintLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, size.textSizeSp)
        hintLabel.applyFixedLineHeight(size.textLineHeightDp)
    }

    private fun applyMessages(list: List<TranscriberMessage>) {
        latestMessages = list
        if (needsInitialSnapshot) {
            needsInitialSnapshot = false
            list.filter { it.isCompleted }.forEach { retiredSegmentIds.add(it.segmentId) }
        }
        if (!CallKitConfig.shared.enableAITranscriber) {
            list.forEach { retiredSegmentIds.add(it.segmentId) }
            return
        }

        val latest = mutableMapOf<String, TranscriberMessage>()
        val order = mutableListOf<String>()
        for (message in list) {
            if (message.segmentId in retiredSegmentIds) continue
            val speaker = message.speakerUserId
            order.remove(speaker)
            order.add(speaker)
            latest[speaker] = message
        }

        for (group in groups) {
            val message = latest[group.speakerId] ?: continue
            if (hasUpdate(group.message, message)) {
                cancelSilence(group.speakerId)
            }
            group.message = message
        }
        val shown = groups.map { it.speakerId }.toSet()
        for (speaker in order) {
            if (speaker in shown) continue
            val message = latest[speaker] ?: continue
            groups.add(CaptionGroup(speaker, message))
        }
        while (groups.size > MAX_GROUPS) {
            retireSpeaker(groups.removeAt(0).speakerId)
        }
        groups.forEach { updateSilenceTimer(it) }
        if (isHintVisible && groups.isNotEmpty()) {
            removeCallbacks(hintRunnable)
            endHint()
            return
        }
        render()
    }

    private fun updateSilenceTimer(group: CaptionGroup) {
        val speaker = group.speakerId
        if (silenceTimers.containsKey(speaker)) return
        val runnable = Runnable { expireGroup(speaker) }
        silenceTimers[speaker] = runnable
        postDelayed(runnable, SILENCE_DELAY_MS)
    }

    private fun hasUpdate(old: TranscriberMessage, new: TranscriberMessage): Boolean =
        old.segmentId != new.segmentId || old.sourceText != new.sourceText ||
            old.translationTexts != new.translationTexts || old.isCompleted != new.isCompleted

    private fun cancelSilence(speaker: String) {
        silenceTimers.remove(speaker)?.let { removeCallbacks(it) }
    }

    private fun expireGroup(speaker: String) {
        silenceTimers.remove(speaker)
        groups.removeAll { it.speakerId == speaker }
        retireSpeaker(speaker)
        render()
    }

    private fun retireSpeaker(speaker: String) {
        cancelSilence(speaker)
        latestMessages.filter { it.speakerUserId == speaker }.forEach { retiredSegmentIds.add(it.segmentId) }
    }

    private fun resetStream(retireCurrent: Boolean) {
        silenceTimers.values.forEach { removeCallbacks(it) }
        silenceTimers.clear()
        removeCallbacks(hintRunnable)
        isHintVisible = false
        heightAnimator?.cancel()
        heightAnimator = null
        groups.clear()
        rowViews.clear()
        listLayout.removeAllViews()
        scrollView.resetFollow()
        scrollView.scrollTo(0, 0)
        if (retireCurrent) {
            latestMessages.forEach { retiredSegmentIds.add(it.segmentId) }
        }
        alpha = 0f
        isClickable = false
        layoutParams?.let {
            it.height = LayoutParams.WRAP_CONTENT
            layoutParams = it
        }
    }

    private fun endHint() {
        isHintVisible = false
        listLayout.removeView(hintLabel)
        render()
    }

    private fun render() {
        if (isHintVisible) {
            commitLayout()
            return
        }
        val wanted = groups.map { it.speakerId }.toSet()
        val stale = rowViews.keys.filter { it !in wanted }
        for (speaker in stale) {
            rowViews.remove(speaker)?.let { retire(it.root) }
        }
        for (group in groups) {
            val existing = rowViews[group.speakerId]
            if (existing != null) {
                existing.bind(group.message)
            } else {
                val row = CaptionRow(context)
                row.bind(group.message)
                rowViews[group.speakerId] = row
                listLayout.addView(row.root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                prepareEntering(row.root)
            }
        }
        commitLayout()
    }

    private fun prepareEntering(view: View) {
        if (!animationsEnabled || width == 0) return
        view.alpha = 0f
        view.translationY = 10f.dp(context).toFloat()
        view.animate().alpha(1f).translationY(0f)
            .setDuration(MOTION_DURATION_MS)
            .setInterpolator(motionInterpolator)
            .start()
    }

    private fun retire(view: View) {
        if (!animationsEnabled || view.parent !== listLayout || view.height == 0) {
            listLayout.removeView(view)
            return
        }
        view.animate().cancel()
        view.alpha = 1f
        view.animate().alpha(0f).translationY(-8f.dp(context).toFloat())
            .setDuration(MOTION_DURATION_MS)
            .setInterpolator(motionInterpolator)
            .withEndAction {
                listLayout.removeView(view)
                commitLayout()
            }
            .start()
    }

    private fun commitLayout() {
        for (index in 0 until listLayout.childCount) {
            val params = listLayout.getChildAt(index).layoutParams as? LayoutParams ?: continue
            val margin = if (index == 0) 0 else GROUP_GAP_DP.dp(context)
            if (params.topMargin != margin) {
                params.topMargin = margin
                listLayout.getChildAt(index).layoutParams = params
            }
        }
        val visible = hasContent
        isClickable = visible
        val targetAlpha = if (visible) 1f else 0f
        if (animationsEnabled) {
            animate().alpha(targetAlpha).setDuration(MOTION_DURATION_MS).setInterpolator(motionInterpolator).start()
        } else {
            animate().cancel()
            alpha = targetAlpha
        }
        animateHeight(visible)
    }

    private fun animateHeight(visible: Boolean) {
        val params = layoutParams ?: return
        heightAnimator?.cancel()
        heightAnimator = null
        if (!visible || width == 0 || !animationsEnabled) {
            if (params.height != LayoutParams.WRAP_CONTENT) {
                params.height = LayoutParams.WRAP_CONTENT
                layoutParams = params
            }
            return
        }
        val target = measureTargetHeight()
        val start = height
        if (start == target || start == 0) {
            params.height = target
            layoutParams = params
            return
        }
        heightAnimator = ValueAnimator.ofInt(start, target).apply {
            duration = MOTION_DURATION_MS
            interpolator = motionInterpolator
            addUpdateListener {
                params.height = it.animatedValue as Int
                layoutParams = params
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (heightAnimator === animation) heightAnimator = null
                }
            })
            start()
        }
    }

    private fun measureTargetHeight(): Int {
        val max = availableMaxHeight ?: Int.MAX_VALUE / 2
        measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(max.coerceAtLeast(0), MeasureSpec.AT_MOST)
        )
        return measuredHeight
    }

    private class CaptionScrollView(context: Context) : ScrollView(context) {

        var onTap: (() -> Unit)? = null

        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var downY = 0f
        private var moved = false
        private var followLatest = true
        private var selfScroll = false

        fun resetFollow() {
            followLatest = true
            selfScroll = false
        }

        fun scrollToLatest() {
            val target = maxOf(0, (getChildAt(0)?.height ?: 0) - height)
            if (scrollY == target) return
            selfScroll = true
            scrollTo(0, target)
            selfScroll = false
        }

        private fun isAtBottom(): Boolean {
            val child = getChildAt(0) ?: return true
            return scrollY >= child.height - height - BOTTOM_TOLERANCE_PX
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            if (followLatest) {
                scrollToLatest()
            }
        }

        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            super.onScrollChanged(l, t, oldl, oldt)
            if (selfScroll) return
            followLatest = isAtBottom()
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.y
                    moved = false
                }

                MotionEvent.ACTION_MOVE -> {
                    if (!moved && abs(ev.y - downY) > touchSlop) {
                        moved = true
                    }
                }

                MotionEvent.ACTION_UP -> {
                    if (!moved) onTap?.invoke()
                }

                MotionEvent.ACTION_CANCEL -> moved = true
            }
            return super.onTouchEvent(ev)
        }

        companion object {
            private const val BOTTOM_TOLERANCE_PX = 2
        }
    }

    private fun TextView.applyFixedLineHeight(heightDp: Int) {
        androidx.core.widget.TextViewCompat.setLineHeight(this, heightDp.dp(context))
    }

    private class CaptionGroup(val speakerId: String, var message: TranscriberMessage)

    private class CaptionRow(context: Context) {
        val root = LinearLayout(context).apply { orientation = VERTICAL }
        private val nameLabel = TextView(context)
        private val textLabel = TextView(context)
        private val sourceLabel = TextView(context)
        private val sourceContainer = LinearLayout(context)

        init {
            nameLabel.includeFontPadding = false
            textLabel.includeFontPadding = false
            sourceLabel.includeFontPadding = false
            nameLabel.setTextColor(AUX_TEXT_COLOR)
            textLabel.setTextColor(ContextCompat.getColor(context, android.R.color.white))
            sourceLabel.setTextColor(AUX_TEXT_COLOR)
            sourceContainer.orientation = HORIZONTAL
            sourceContainer.addView(
                View(context).apply { setBackgroundColor(SOURCE_BAR_COLOR) },
                LayoutParams(SOURCE_BAR_WIDTH_DP.dp(context).coerceAtLeast(1), LayoutParams.MATCH_PARENT)
            )
            sourceContainer.addView(sourceLabel, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = SOURCE_BAR_GAP_DP.dp(context)
            })
            root.addView(nameLabel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            root.addView(textLabel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = LINE_GAP_DP.dp(context)
            })
            root.addView(sourceContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = LINE_GAP_DP.dp(context)
            })
        }

        fun bind(message: TranscriberMessage) {
            val config = CallKitConfig.shared
            val size = config.transcriptFontSize
            nameLabel.text = message.speakerUserName.ifEmpty { message.speakerUserId }
            nameLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, size.auxSizeSp)
            androidx.core.widget.TextViewCompat.setLineHeight(nameLabel, size.auxLineHeightDp.dp(root.context))
            val display = displayText(message)
            textLabel.text = display
            textLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, size.textSizeSp)
            androidx.core.widget.TextViewCompat.setLineHeight(textLabel, size.textLineHeightDp.dp(root.context))
            val showSource = config.showOriginalTranscript
                && message.sourceText.isNotEmpty()
                && display != message.sourceText
            sourceContainer.visibility = if (showSource) View.VISIBLE else View.GONE
            if (showSource) {
                sourceLabel.text = message.sourceText
                sourceLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, size.auxSizeSp)
                androidx.core.widget.TextViewCompat.setLineHeight(sourceLabel, size.auxLineHeightDp.dp(root.context))
            }
        }

        private fun displayText(message: TranscriberMessage): String {
            val target = when (CallKitConfig.shared.transcriptionTargetLanguage) {
                "zh" -> TranslationLanguage.CHINESE
                "en" -> TranslationLanguage.ENGLISH
                "ko" -> TranslationLanguage.KOREAN
                "ja" -> TranslationLanguage.JAPANESE
                else -> null
            }
            val text = target?.let { message.translationTexts[it] }
            return if (text.isNullOrEmpty()) message.sourceText else text
        }
    }

    private companion object {
        const val MAX_GROUPS = 2
        const val SILENCE_DELAY_MS = 3000L
        const val HINT_DURATION_MS = 3000L
        const val MOTION_DURATION_MS = 300L
        const val GROUP_GAP_DP = 8
        const val CARD_COLOR = 0x8F343842.toInt()
        const val LINE_GAP_DP = 4
        const val AUX_TEXT_COLOR = 0x9EFFFFFF.toInt()
        const val HINT_TEXT_COLOR = 0xDBFFFFFF.toInt()
        const val HINT_VERTICAL_PADDING_DP = 12
        const val SOURCE_BAR_COLOR = 0x47FFFFFF
        const val SOURCE_BAR_WIDTH_DP = 2.5f
        const val SOURCE_BAR_GAP_DP = 8
    }
}
