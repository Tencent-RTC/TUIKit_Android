package com.trtc.uikit.roomkit.inroom.features.transcription.captionoverlay

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.TouchDelegate
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.avatar.RoomAvatar
import com.trtc.uikit.roomkit.base.error.ErrorLocalized
import com.trtc.uikit.roomkit.base.theme.RoomLoadingDotsView
import com.trtc.uikit.roomkit.base.theme.RoomShadowDrawable
import com.trtc.uikit.roomkit.base.util.dp
import com.trtc.uikit.roomkit.base.util.dpF
import com.trtc.uikit.roomkit.base.util.translatedText
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.ai.AITranscriberStore
import io.trtc.tuikit.atomicxcore.api.ai.AITranscriberStoreListener
import io.trtc.tuikit.atomicxcore.api.ai.TranscriberMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class CaptionOverlay @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    var onShowTranscriptList: (() -> Unit)? = null

    private val shadowDrawable = RoomShadowDrawable(
        color = ContextCompat.getColor(context, R.color.roomkit_caption_overlay_shadow),
        cornerRadius = context.dpF(12f),
        blurRadius = context.dpF(20f),
        offsetX = 0f,
        offsetY = context.dpF(8f),
    )
    private val rowsContainer: LinearLayout
    private val closeButton: View
    private val rowViews = mutableListOf<CaptionRowView>()
    private var subscribeJob: Job? = null
    private var roomID = ""
    private var isTranscriptionRunning = false

    init {
        background = shadowDrawable
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        LayoutInflater.from(context).inflate(R.layout.roomkit_caption_overlay, this, true)
        rowsContainer = findViewById(R.id.caption_rows)
        closeButton = findViewById(R.id.caption_close)
        closeButton.setOnClickListener { stopTranscription() }
        setOnClickListener { showTranscript() }
        repeat(2) {
            val row = CaptionRowView(context) { hiddenRow -> hideRow(hiddenRow) }
            rowViews.add(row)
            rowsContainer.addView(row)
        }
        visibility = GONE
    }

    fun init(roomID: String) {
        this.roomID = roomID
        subscribe()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        subscribe()
    }

    override fun onDetachedFromWindow() {
        subscribeJob?.cancel()
        subscribeJob = null
        super.onDetachedFromWindow()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        shadowDrawable.setContentInsets(paddingLeft, paddingTop, paddingRight, paddingBottom)
        val hitRect = Rect()
        closeButton.getHitRect(hitRect)
        hitRect.offset(paddingLeft, paddingTop)
        hitRect.inset(-context.dp(6), -context.dp(6))
        touchDelegate = TouchDelegate(hitRect, closeButton)
    }

    private fun subscribe() {
        val transcriber = AITranscriberStore.create(roomID)
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main).launch {
            combine(
                transcriber.transcriberState.realtimeMessageList,
                transcriber.transcriberState.isTranscriptionRunning,
            ) { messages, running -> messages to running }.collect { (messages, running) ->
                isTranscriptionRunning = running
                showMessages(messages)
            }
        }
    }

    private fun stopTranscription() {
        AITranscriberStore.create(roomID).stopTranscription(object : CompletionHandler {
            override fun onSuccess() {}

            override fun onFailure(code: Int, desc: String) {
                post { ErrorLocalized.showError(context, code, desc) }
            }
        })
    }

    private fun showTranscript() {
        onShowTranscriptList?.invoke()
    }

    private fun showMessages(messages: List<TranscriberMessage>) {
        val latestMessages = messages.reversed()
            .distinctBy { it.speakerUserId }
            .take(2)
        latestMessages.forEach { message ->
            val boundRow = rowViews.firstOrNull { it.speakerUserId == message.speakerUserId }
            val emptyRow = rowViews.firstOrNull { !it.hasMessage }
            val earliestRow = rowViews.minByOrNull { it.messageTimestamp ?: Long.MIN_VALUE }
            (boundRow ?: emptyRow ?: earliestRow)?.bind(message, roomID)
        }
        updateVisibility()
    }

    private fun updateVisibility() {
        isVisible = isTranscriptionRunning && rowViews.any { it.hasMessage }
    }

    private fun hideRow(row: CaptionRowView) {
        row.hide()
        updateVisibility()
    }

    private class CaptionRowView(
        context: Context,
        private val onTimeout: (CaptionRowView) -> Unit,
    ) : LinearLayout(context) {
        var speakerUserId: String? = null
            private set
        val hasMessage: Boolean
            get() = boundMessage != null
        val messageTimestamp: Long?
            get() = boundMessage?.timestamp

        private val timeoutRunnable = Runnable { onTimeout(this) }
        private var boundMessage: TranscriberMessage? = null
        private val avatar: RoomAvatar
        private val name: TextView
        private val source: TextView
        private val translation: TextView
        private val loading: RoomLoadingDotsView

        init {
            orientation = HORIZONTAL
            gravity = Gravity.TOP
            LayoutInflater.from(context).inflate(R.layout.roomkit_caption_overlay_item, this, true)
            avatar = findViewById(R.id.caption_avatar)
            name = findViewById(R.id.caption_name)
            source = findViewById(R.id.caption_source)
            translation = findViewById(R.id.caption_translation)
            loading = findViewById(R.id.caption_transcribing)
            TextViewCompat.setLineHeight(name, context.dp(16))
            TextViewCompat.setLineHeight(source, context.dp(22))
            TextViewCompat.setLineHeight(translation, context.dp(18))
            loading.setDotColor(ContextCompat.getColor(context, R.color.roomkit_caption_transcribing))
            isVisible = false
        }

        fun bind(message: TranscriberMessage, roomID: String) {
            if (boundMessage == message) return
            removeCallbacks(timeoutRunnable)
            val userId = message.speakerUserId
            speakerUserId = userId
            val speakerName = message.speakerUserName.ifBlank { userId }
            avatar.text = speakerName
            name.text = speakerName
            source.text = message.sourceText
            val translatedText = translatedText(message, roomID)
            val showTranslation = translatedText.isNotBlank()
            translation.isVisible = showTranslation
            translation.text = translatedText
            loading.isVisible = !message.isCompleted
            boundMessage = message.copy(translationTexts = message.translationTexts.toMutableMap())
            isVisible = true
            postDelayed(timeoutRunnable, 5000L)
        }

        fun hide() {
            removeCallbacks(timeoutRunnable)
            boundMessage = null
            speakerUserId = null
            loading.isVisible = false
            isVisible = false
        }

        override fun onDetachedFromWindow() {
            hide()
            super.onDetachedFromWindow()
        }
    }
}
