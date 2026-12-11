package com.trtc.uikit.roomkit.inroom.features.chat.chatbutton

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import androidx.exifinterface.media.ExifInterface
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.toast.RoomToast
import com.trtc.uikit.roomkit.inroom.features.chat.roomchat.RoomChatPopup
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.conversation.ConversationInfo
import io.trtc.tuikit.atomicxcore.api.conversation.ConversationListStore
import io.trtc.tuikit.atomicxcore.api.conversation.GetConversationInfoCompletionHandler
import io.trtc.tuikit.atomicxcore.api.message.MessageEvent
import io.trtc.tuikit.atomicxcore.api.message.MessageListStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

class RoomChatButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val iconView: ImageView
    private val unreadDot: View
    private val conversationStore = ConversationListStore.create()
    private val imagePickerLauncher: ActivityResultLauncher<String>? =
        (context as? ComponentActivity)?.registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) handleImageSelection(uri)
        }
    private var messageListStore: MessageListStore? = null
    private var chatView: RoomChatPopup? = null
    private var roomID = ""
    private var conversationID = ""
    private var subscribeJob: Job? = null
    private var imageJob: Job? = null
    private var unreadRequestID = 0
    private var unreadCount = 0
    private var isChatPresented = false
    private var presentationGeneration = 0
    private var imageSelectionGeneration = -1

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_chat_button, this, true)
        iconView = findViewById(R.id.icon)
        unreadDot = findViewById(R.id.unread_dot)
        setOnClickListener { toggleChat() }
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        updateUnreadDot()
    }

    fun bind(roomID: String) {
        if (this.roomID != roomID) {
            this.roomID = roomID
            conversationID = "group_$roomID"
            messageListStore = MessageListStore.create(conversationID)
            chatView = null
            unreadCount = 0
            updateUnreadDot()
        }
        if (isAttachedToWindow) observeMessages()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (roomID.isNotBlank()) observeMessages()
    }

    override fun onDetachedFromWindow() {
        subscribeJob?.cancel()
        subscribeJob = null
        imageJob?.cancel()
        imageJob = null
        if (isChatPresented) {
            chatView?.dismiss()
            handleChatClosed()
        }
        super.onDetachedFromWindow()
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        val scale = if (pressed) PRESSED_SCALE else 1f
        animate().setDuration(PRESSED_DURATION.toLong()).scaleX(scale).scaleY(scale)
    }

    private fun observeMessages() {
        subscribeJob?.cancel()
        val store = messageListStore ?: return
        subscribeJob = CoroutineScope(Dispatchers.Main).launch {
            store.messageEventFlow.collect { event ->
                if (event is MessageEvent.OnReceiveNewMessage) {
                    if (isChatPresented) clearUnreadCount() else refreshUnreadCount()
                }
            }
        }
        refreshUnreadCount()
    }

    private fun refreshUnreadCount() {
        if (conversationID.isBlank()) return
        if (isChatPresented) {
            clearUnreadCount()
            return
        }
        unreadRequestID += 1
        val requestID = unreadRequestID
        conversationStore.getConversationInfo(
            conversationID,
            object : GetConversationInfoCompletionHandler {
                override fun onSuccess(conversationInfo: ConversationInfo) {
                    post {
                        if (unreadRequestID != requestID || isChatPresented) return@post
                        unreadCount = conversationInfo.unreadCount
                        updateUnreadDot()
                    }
                }

                override fun onFailure(code: Int, desc: String) = Unit
            },
        )
    }

    private fun clearUnreadCount() {
        if (conversationID.isBlank()) return
        unreadRequestID += 1
        val requestID = unreadRequestID
        conversationStore.clearConversationUnreadCount(
            conversationID,
            object : CompletionHandler {
                override fun onSuccess() {
                    post {
                        if (unreadRequestID != requestID) return@post
                        unreadCount = 0
                        updateUnreadDot()
                    }
                }

                override fun onFailure(code: Int, desc: String) = Unit
            },
        )
    }

    private fun toggleChat() {
        if (roomID.isBlank()) return
        if (isChatPresented) {
            chatView?.dismiss()
            handleChatClosed()
            return
        }
        val view = chatView ?: RoomChatPopup(context).also {
            it.onPickImage = {
                imageSelectionGeneration = presentationGeneration
                imagePickerLauncher?.launch("image/*")
            }
            it.onDismiss = { handleChatClosed() }
            chatView = it
        }
        presentationGeneration++
        isChatPresented = true
        applyActiveState()
        clearUnreadCount()
        view.show(roomID)
    }

    private fun handleChatClosed() {
        presentationGeneration++
        imageJob?.cancel()
        imageJob = null
        isChatPresented = false
        applyActiveState()
        refreshUnreadCount()
    }

    private fun applyTheme() {
        iconView.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_chat))
        applyActiveState()
    }

    private fun applyActiveState() {
        background = AppCompatResources.getDrawable(
            context,
            if (isChatPresented) R.drawable.roomkit_bg_toolbar_button_active else R.drawable.roomkit_bg_toolbar_button,
        )
        val iconColor = if (isChatPresented) R.color.roomkit_accent else R.color.roomkit_fg_primary
        ImageViewCompat.setImageTintList(iconView, ColorStateList.valueOf(ContextCompat.getColor(context, iconColor)))
    }

    private fun updateUnreadDot() {
        unreadDot.visibility = if (unreadCount > 0) VISIBLE else GONE
    }

    private fun handleImageSelection(uri: Uri) {
        val generation = imageSelectionGeneration
        if (!isChatPresented || generation != presentationGeneration) return
        imageJob?.cancel()
        imageJob = CoroutineScope(Dispatchers.Main).launch {
            val image = withContext(Dispatchers.IO) { copyImageToCache(uri) }
            if (!isActive || generation != presentationGeneration) {
                image?.let { File(it.path).delete() }
                return@launch
            }
            if (image == null) {
                RoomToast.show(context, context.getString(R.string.roomkit_room_chat_send_failed))
            } else if (isChatPresented) {
                chatView?.sendImage(image.path, image.width, image.height)
            }
        }
    }

    private fun copyImageToCache(uri: Uri): SelectedImage? {
        val file = File(context.cacheDir, "room-chat-${UUID.randomUUID()}")
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { source ->
                file.outputStream().use { target -> copyImage(source, target) }
            }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) {
                file.delete()
                return null
            }
            val dimensions = imageDimensions(file, options.outWidth, options.outHeight)
            SelectedImage(file.absolutePath, dimensions.first, dimensions.second)
        } catch (error: Exception) {
            file.delete()
            null
        }
    }

    private fun copyImage(source: java.io.InputStream, target: OutputStream) {
        val buffer = ByteArray(COPY_BUFFER_SIZE)
        var totalBytes = 0L
        while (true) {
            val count = source.read(buffer)
            if (count < 0) break
            totalBytes += count
            if (totalBytes > MAX_IMAGE_BYTES) throw IOException("Image exceeds size limit")
            target.write(buffer, 0, count)
        }
    }

    private fun imageDimensions(file: File, width: Int, height: Int): Pair<Int, Int> {
        val orientation = try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } catch (error: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val swapsDimensions = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE
        return if (swapsDimensions) Pair(height, width) else Pair(width, height)
    }

    private data class SelectedImage(val path: String, val width: Int, val height: Int)

    private companion object {
        const val PRESSED_SCALE = 0.92f
        const val PRESSED_DURATION = 80
        const val COPY_BUFFER_SIZE = 16 * 1024
        const val MAX_IMAGE_BYTES = 20L * 1024 * 1024
    }
}
