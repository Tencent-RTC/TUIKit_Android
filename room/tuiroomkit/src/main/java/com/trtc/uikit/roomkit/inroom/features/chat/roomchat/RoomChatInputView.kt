package com.trtc.uikit.roomkit.inroom.features.chat.roomchat

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.error.ErrorLocalized
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.util.dp
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.message.ImageMessagePayload
import io.trtc.tuikit.atomicxcore.api.message.MessageActionStore
import io.trtc.tuikit.atomicxcore.api.message.MessageInfo
import io.trtc.tuikit.atomicxcore.api.message.MessageInputStore
import io.trtc.tuikit.atomicxcore.api.message.SendMessagePayload
import io.trtc.tuikit.atomicxcore.api.message.TextMessagePayload
import io.trtc.tuikit.atomicxcore.api.room.ParticipantRole
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantStore
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

class RoomChatInputView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    var onPickImage: (() -> Unit)? = null
    var onLayoutChange: (() -> Unit)? = null
    var onSendStateChange: ((Boolean) -> Unit)? = null

    private val messageInput: EditText
    private val sendButton: ImageButton
    private val emojiButton: ImageButton
    private val attachmentButton: ImageButton
    private val emojiView: RoomChatEmojiView
    private var roomID = ""
    private var messageInputStore: MessageInputStore? = null
    private var participantStore: RoomParticipantStore? = null
    private var muteSubscribeJob: Job? = null
    private var isLocallyMuted = false
    private var isAllMuted = false
    private var localRole: ParticipantRole? = null
    var isSending = false
        private set
    private var insetsRootView: View? = null
    private var insetsAnimationCallback: WindowInsetsAnimationCompat.Callback? = null

    val isChatMuted: Boolean
        get() {
            val isPrivileged = localRole == ParticipantRole.OWNER || localRole == ParticipantRole.ADMIN
            return isLocallyMuted || (isAllMuted && !isPrivileged)
        }

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_chat_input_view, this, true)
        messageInput = findViewById(R.id.message_input)
        sendButton = findViewById(R.id.send_button)
        emojiButton = findViewById(R.id.emoji_button)
        attachmentButton = findViewById(R.id.attachment_button)
        emojiView = findViewById(R.id.emoji_view)
        setupBindings()
        updateSendState()
        RoomTheme.bind(this, ::applyTheme)
    }

    fun bind(roomID: String) {
        if (this.roomID != roomID) {
            this.roomID = roomID
            messageInputStore = MessageInputStore.create("group_$roomID")
            participantStore = RoomParticipantStore.create(roomID)
            isLocallyMuted = false
            isAllMuted = false
            localRole = null
            updateMuteState()
        }
        if (isAttachedToWindow) observeMuteState()
    }

    private fun observeMuteState() {
        muteSubscribeJob?.cancel()
        val participants = participantStore ?: return
        muteSubscribeJob = CoroutineScope(Dispatchers.Main).launch {
            launch {
                participants.state.localParticipant.collect { local ->
                    isLocallyMuted = local?.isMessageDisabled == true
                    localRole = local?.role
                    updateMuteState()
                }
            }
            launch {
                RoomStore.shared().state.currentRoom.collect { room ->
                    isAllMuted = room?.takeIf { it.roomID == roomID }?.isAllMessageDisabled == true
                    updateMuteState()
                }
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyTheme()
        if (roomID.isNotBlank()) observeMuteState()
        val insetsRoot = rootView
        insetsRootView = insetsRoot
        val callback = object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onProgress(
                insets: WindowInsetsCompat,
                runningAnimations: MutableList<WindowInsetsAnimationCompat>,
            ): WindowInsetsCompat {
                updateKeyboardOverlap(insets)
                return insets
            }

            override fun onEnd(animation: WindowInsetsAnimationCompat) {
                ViewCompat.getRootWindowInsets(insetsRoot)?.let { updateKeyboardOverlap(it) }
            }
        }
        insetsAnimationCallback = callback
        ViewCompat.setWindowInsetsAnimationCallback(insetsRoot, callback)
        ViewCompat.getRootWindowInsets(insetsRoot)?.let { updateKeyboardOverlap(it) }
        ViewCompat.requestApplyInsets(insetsRoot)
    }

    override fun onDetachedFromWindow() {
        muteSubscribeJob?.cancel()
        muteSubscribeJob = null
        insetsRootView?.let { ViewCompat.setWindowInsetsAnimationCallback(it, null) }
        insetsAnimationCallback = null
        insetsRootView = null
        updateKeyboardOverlap(0)
        super.onDetachedFromWindow()
    }

    private fun applyTheme() {
        messageInput.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_chat_input)
        messageInput.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
        messageInput.setHintTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_tertiary))
        emojiButton.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_emoji))
        attachmentButton.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_paperclip))
        sendButton.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_chat_send)
        sendButton.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_send))
    }

    private fun updateMuteState() {
        val isPrivileged = localRole == ParticipantRole.OWNER || localRole == ParticipantRole.ADMIN
        val allMuted = isAllMuted && !isPrivileged
        messageInput.isEnabled = !isChatMuted
        messageInput.hint = context.getString(
            when {
                !isChatMuted -> R.string.roomkit_room_chat_input_placeholder
                allMuted -> R.string.roomkit_room_chat_muted_all_placeholder
                else -> R.string.roomkit_room_chat_muted_placeholder
            },
        )
        alpha = if (isChatMuted) 0.6f else 1f
        if (isChatMuted) {
            hideEmoji()
            hideKeyboard()
            messageInput.clearFocus()
        }
        updateInteractionState()
        updateSendState()
    }

    fun sendImage(path: String, width: Int, height: Int) {
        send(SendMessagePayload.ImageSendMessagePayload(path, width, height))
    }

    fun resend(message: MessageInfo) {
        val payload = sendPayload(message) ?: return
        if (isSending || isChatMuted) return
        beginSending()
        MessageActionStore.create(message).delete(completion { code, desc ->
            if (code == null) {
                performSend(payload)
            } else {
                finishSending()
                ErrorLocalized.showError(context, code, desc.orEmpty())
            }
        })
    }

    private fun send(payload: SendMessagePayload) {
        if (isSending || isChatMuted) return
        beginSending()
        performSend(payload)
    }

    private fun beginSending() {
        isSending = true
        updateInteractionState()
        updateSendState()
        onSendStateChange?.invoke(true)
    }

    private fun performSend(payload: SendMessagePayload) {
        val store = messageInputStore ?: run {
            finishSending()
            return
        }
        store.sendMessage(payload, null, completion { code, desc ->
            finishSending()
            if (code != null) ErrorLocalized.showError(context, code, desc.orEmpty())
        })
    }

    private fun finishSending() {
        isSending = false
        updateInteractionState()
        updateSendState()
        onSendStateChange?.invoke(false)
    }

    private fun sendPayload(message: MessageInfo): SendMessagePayload? {
        return when (val payload = message.messagePayload) {
            is TextMessagePayload -> SendMessagePayload.TextSendMessagePayload(payload.text)
            is ImageMessagePayload -> {
                val path = payload.originalImagePath?.takeIf { File(it).exists() } ?: return null
                SendMessagePayload.ImageSendMessagePayload(path, payload.originalImageWidth, payload.originalImageHeight)
            }
            else -> null
        }
    }

    private fun completion(callback: (Int?, String?) -> Unit): CompletionHandler {
        return object : CompletionHandler {
            override fun onSuccess() {
                post { callback(null, null) }
            }

            override fun onFailure(code: Int, desc: String) {
                post { callback(code, desc) }
            }
        }
    }

    fun setDraft(text: String) {
        if (isChatMuted || isSending) return
        messageInput.setText(text)
        messageInput.setSelection(text.length)
        hideEmoji()
        messageInput.requestFocus()
        showKeyboard()
        updateSendState()
    }

    private fun setupBindings() {
        sendButton.setOnClickListener { sendCurrentText() }
        emojiButton.setOnClickListener { toggleEmoji() }
        attachmentButton.setOnClickListener {
            if (isChatMuted || isSending) return@setOnClickListener
            hideEmoji()
            hideKeyboard()
            messageInput.clearFocus()
            onPickImage?.invoke()
        }
        emojiView.onSelect = { emoji -> insertEmoji(emoji) }
        messageInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                updateSendState()
                onLayoutChange?.invoke()
            }
        })
        messageInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) hideEmoji()
        }
        messageInput.setOnEditorActionListener { _, actionId, event ->
            val isEnter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_SEND || isEnter) {
                sendCurrentText()
                true
            } else {
                false
            }
        }
    }

    private fun updateInteractionState() {
        attachmentButton.isEnabled = !isChatMuted && !isSending
        emojiButton.isEnabled = !isChatMuted && !isSending
        messageInput.isEnabled = !isChatMuted && !isSending
    }

    private fun updateSendState() {
        val hasText = messageInput.text?.toString()?.trim()?.isNotEmpty() == true
        sendButton.isEnabled = hasText && !isChatMuted && !isSending
        sendButton.alpha = if (sendButton.isEnabled) 1f else 0.38f
    }

    private fun sendCurrentText() {
        val text = messageInput.text?.toString()?.trim().orEmpty()
        if (text.isEmpty() || isChatMuted || isSending) return
        messageInput.setText("")
        hideEmoji()
        updateSendState()
        send(SendMessagePayload.TextSendMessagePayload(text))
    }

    private fun insertEmoji(emoji: String) {
        if (isChatMuted || isSending) return
        val start = messageInput.selectionStart.coerceAtLeast(0)
        val end = messageInput.selectionEnd.coerceAtLeast(0)
        messageInput.text?.replace(minOf(start, end), maxOf(start, end), emoji)
        updateSendState()
        onLayoutChange?.invoke()
    }

    private fun toggleEmoji() {
        if (isChatMuted || isSending) return
        val show = emojiView.visibility != VISIBLE
        emojiView.visibility = if (show) VISIBLE else GONE
        if (show) {
            hideKeyboard()
            messageInput.clearFocus()
        } else {
            messageInput.requestFocus()
            showKeyboard()
        }
        onLayoutChange?.invoke()
    }

    private fun hideEmoji() {
        if (emojiView.visibility == GONE) return
        emojiView.visibility = GONE
        onLayoutChange?.invoke()
    }

    private fun updateKeyboardOverlap(insets: WindowInsetsCompat) {
        val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
        val navigationBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        updateKeyboardOverlap(maxOf(imeBottom - navigationBottom - context.dp(10), 0))
    }

    private fun updateKeyboardOverlap(keyboardOverlap: Int) {
        val params = layoutParams as? LinearLayout.LayoutParams ?: return
        if (params.bottomMargin == keyboardOverlap) return
        params.bottomMargin = keyboardOverlap
        layoutParams = params
        onLayoutChange?.invoke()
    }

    private fun showKeyboard() {
        messageInput.post {
            val manager = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            manager?.showSoftInput(messageInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun hideKeyboard() {
        val manager = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        manager?.hideSoftInputFromWindow(messageInput.windowToken, 0)
    }
}
