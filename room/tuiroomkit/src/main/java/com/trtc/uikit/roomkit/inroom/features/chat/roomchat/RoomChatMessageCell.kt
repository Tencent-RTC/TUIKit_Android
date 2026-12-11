package com.trtc.uikit.roomkit.inroom.features.chat.roomchat

import android.graphics.Outline
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.avatar.RoomAvatar
import com.trtc.uikit.roomkit.base.util.dpF
import io.trtc.tuikit.atomicxcore.api.message.ImageMessagePayload
import io.trtc.tuikit.atomicxcore.api.message.MessageInfo
import io.trtc.tuikit.atomicxcore.api.message.MessageSenderInfo
import io.trtc.tuikit.atomicxcore.api.message.MessageStatus
import io.trtc.tuikit.atomicxcore.api.message.TextMessagePayload
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipant
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class RoomChatAdapter(
    private val onRetry: (MessageInfo) -> Unit,
    private val onLongPress: (MessageInfo, View) -> Unit,
    private val onImageClick: (ImageMessagePayload) -> Unit,
    private val onReedit: (String) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private var messages: List<MessageInfo> = emptyList()
    private var participants: Map<String, RoomParticipant> = emptyMap()

    fun updateData(list: List<MessageInfo>, participantMap: Map<String, RoomParticipant>) {
        messages = list
        participants = participantMap
        notifyDataSetChanged()
    }

    internal fun applyTheme(recyclerView: RecyclerView) {
        for (index in 0 until recyclerView.childCount) {
            when (val holder = recyclerView.getChildViewHolder(recyclerView.getChildAt(index))) {
                is RoomChatMessageCell -> holder.applyTheme()
                is RoomChatRevokedCell -> holder.applyTheme()
            }
        }
    }

    override fun getItemViewType(position: Int): Int {
        return if (messages[position].status == MessageStatus.REVOKED) TYPE_REVOKED else TYPE_MESSAGE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_REVOKED) {
            RoomChatRevokedCell(inflater.inflate(R.layout.roomkit_chat_revoked_item, parent, false))
        } else {
            RoomChatMessageCell(inflater.inflate(R.layout.roomkit_chat_message_item, parent, false))
        }
    }

    override fun getItemCount(): Int = messages.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val message = messages[position]
        val participant = participants[message.from.userID]
        if (holder is RoomChatRevokedCell) {
            holder.bind(message, participant, onReedit)
            return
        }
        val previous = if (position > 0) messages[position - 1] else null
        (holder as RoomChatMessageCell).bind(message, previous, participant, onRetry, onLongPress, onImageClick)
    }

    private companion object {
        const val TYPE_MESSAGE = 0
        const val TYPE_REVOKED = 1
    }
}

class RoomChatMessageCell(itemView: View) : RecyclerView.ViewHolder(itemView) {

    private val root: LinearLayout = itemView.findViewById(R.id.message_root)
    private val leftAvatar: RoomAvatar = itemView.findViewById(R.id.left_avatar)
    private val rightAvatar: RoomAvatar = itemView.findViewById(R.id.right_avatar)
    private val contentColumn: LinearLayout = itemView.findViewById(R.id.content_column)
    private val header: LinearLayout = itemView.findViewById(R.id.message_header)
    private val nameText: TextView = itemView.findViewById(R.id.name_text)
    private val timeText: TextView = itemView.findViewById(R.id.time_text)
    private val bubble: LinearLayout = itemView.findViewById(R.id.message_bubble)
    private val messageText: TextView = itemView.findViewById(R.id.message_text)
    private val contentImage: ImageView = itemView.findViewById(R.id.content_image)
    private val statusText: TextView = itemView.findViewById(R.id.status_text)
    private val failureButton: TextView = itemView.findViewById(R.id.failure_button)
    private var isSentBySelf = false

    init {
        contentImage.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, view.context.dpF(IMAGE_CORNER_RADIUS_DP))
            }
        }
        contentImage.clipToOutline = true
    }

    fun bind(
        message: MessageInfo,
        previousMessage: MessageInfo?,
        participant: RoomParticipant?,
        onRetry: (MessageInfo) -> Unit,
        onLongPress: (MessageInfo, View) -> Unit,
        onImageClick: (ImageMessagePayload) -> Unit,
    ) {
        isSentBySelf = message.isSentBySelf
        itemView.setOnLongClickListener {
            onLongPress(message, bubble)
            true
        }
        contentImage.setOnLongClickListener {
            onLongPress(message, bubble)
            true
        }
        val displayName = message.from.roomChatDisplayName(participant)
        val stacked = previousMessage?.let {
            it.from.userID == message.from.userID && it.isSentBySelf == message.isSentBySelf &&
                it.status != MessageStatus.REVOKED
        } == true
        configureAlignment(message.isSentBySelf, stacked)
        configureAvatar(leftAvatar, displayName, message, participant)
        configureAvatar(rightAvatar, displayName, message, participant)
        nameText.text = displayName
        timeText.text = timeFormatter.format(Date((message.timestamp ?: 0L) * 1000L))
        header.visibility = if (stacked) View.GONE else View.VISIBLE
        statusText.visibility = if (message.status == MessageStatus.SENDING) View.VISIBLE else View.GONE
        val failed = message.isSentBySelf &&
            (message.status == MessageStatus.SEND_FAIL || message.status == MessageStatus.VIOLATION)
        failureButton.visibility = if (failed) View.VISIBLE else View.GONE
        failureButton.setOnClickListener { onRetry(message) }
        applyTheme()
        configurePayload(message, onImageClick)
    }

    internal fun applyTheme() {
        val tertiary = ContextCompat.getColor(itemView.context, R.color.roomkit_fg_tertiary)
        nameText.setTextColor(tertiary)
        timeText.setTextColor(tertiary)
        statusText.setTextColor(tertiary)
        failureButton.setTextColor(ContextCompat.getColor(itemView.context, R.color.roomkit_fg_on_danger))
        failureButton.background = AppCompatResources.getDrawable(itemView.context, R.drawable.roomkit_bg_chat_failure)
        bubble.background = AppCompatResources.getDrawable(
            itemView.context,
            if (isSentBySelf) R.drawable.roomkit_bg_chat_own_bubble else R.drawable.roomkit_bg_chat_other_bubble,
        )
        messageText.setTextColor(
            ContextCompat.getColor(
                itemView.context,
                if (isSentBySelf) R.color.roomkit_bubble_self_fg else R.color.roomkit_bubble_other_fg,
            ),
        )
        leftAvatar.invalidate()
        rightAvatar.invalidate()
    }

    private fun configureAlignment(isSelf: Boolean, stacked: Boolean) {
        root.gravity = if (isSelf) Gravity.END else Gravity.START
        contentColumn.gravity = if (isSelf) Gravity.END else Gravity.START
        header.gravity = if (isSelf) Gravity.END else Gravity.START
        leftAvatar.visibility = if (isSelf) View.GONE else if (stacked) View.INVISIBLE else View.VISIBLE
        rightAvatar.visibility = if (!isSelf) View.GONE else if (stacked) View.INVISIBLE else View.VISIBLE
    }

    private fun configureAvatar(
        avatar: RoomAvatar,
        displayName: String,
        message: MessageInfo,
        participant: RoomParticipant?,
    ) {
        avatar.text = displayName
        avatar.url = participant?.avatarURL?.takeIf { it.isNotBlank() } ?: message.from.avatarURL
    }

    private fun configurePayload(message: MessageInfo, onImageClick: (ImageMessagePayload) -> Unit) {
        messageText.visibility = View.GONE
        contentImage.visibility = View.GONE
        contentImage.setOnClickListener(null)
        Glide.with(contentImage).clear(contentImage)
        when (val payload = message.messagePayload) {
            is TextMessagePayload -> {
                messageText.text = payload.text
                messageText.visibility = View.VISIBLE
            }
            is ImageMessagePayload -> {
                contentImage.visibility = View.VISIBLE
                contentImage.setOnClickListener { onImageClick(payload) }
                configureImage(payload)
            }
            else -> {
                messageText.text = ""
                messageText.visibility = View.VISIBLE
            }
        }
    }

    private fun configureImage(payload: ImageMessagePayload) {
        val sourceWidth = max(payload.originalImageWidth, 1)
        val sourceHeight = max(payload.originalImageHeight, 1)
        val isLongImage = sourceWidth * 16 < sourceHeight * 9
        val scale = min(MAX_IMAGE_WIDTH_DP / sourceWidth, MAX_IMAGE_HEIGHT_DP / sourceHeight)
        val displayWidth = if (isLongImage) LONG_IMAGE_WIDTH_DP else max(sourceWidth * scale, 1f)
        val displayHeight = if (isLongImage) LONG_IMAGE_HEIGHT_DP else max(sourceHeight * scale, 1f)
        contentImage.layoutParams = contentImage.layoutParams.apply {
            width = itemView.context.dpF(displayWidth).roundToInt()
            height = itemView.context.dpF(displayHeight).roundToInt()
        }
        val localPath = listOfNotNull(payload.thumbImagePath, payload.largeImagePath, payload.originalImagePath)
            .firstOrNull { File(it).exists() }
        val source = localPath ?: payload.thumbImageURL ?: payload.largeImageURL ?: payload.originalImageURL
        val request = Glide.with(contentImage).load(source)
        if (isLongImage) request.centerCrop() else request.fitCenter()
        request.into(contentImage)
    }

    private companion object {
        const val IMAGE_CORNER_RADIUS_DP = 8f
        const val MAX_IMAGE_WIDTH_DP = 190f
        const val MAX_IMAGE_HEIGHT_DP = 150f
        const val LONG_IMAGE_WIDTH_DP = 84.375f
        const val LONG_IMAGE_HEIGHT_DP = 150f
        val timeFormatter = SimpleDateFormat("HH:mm", Locale.getDefault())
    }
}

class RoomChatRevokedCell(itemView: View) : RecyclerView.ViewHolder(itemView) {
    private val messageText: TextView = itemView.findViewById(R.id.revoked_text)
    private val reeditButton: TextView = itemView.findViewById(R.id.reedit_button)

    fun bind(message: MessageInfo, participant: RoomParticipant?, onReedit: (String) -> Unit) {
        val displayName = message.from.roomChatDisplayName(participant)
        messageText.text = if (message.isSentBySelf) {
            itemView.context.getString(R.string.roomkit_room_chat_you_recalled)
        } else {
            itemView.context.getString(R.string.roomkit_room_chat_recalled, displayName)
        }
        val originalText = (message.messagePayload as? TextMessagePayload)?.text.orEmpty()
        reeditButton.visibility = if (message.isSentBySelf && originalText.isNotEmpty()) View.VISIBLE else View.GONE
        reeditButton.setOnClickListener { onReedit(originalText) }
        applyTheme()
    }

    internal fun applyTheme() {
        messageText.setTextColor(ContextCompat.getColor(itemView.context, R.color.roomkit_fg_tertiary))
        reeditButton.setTextColor(ContextCompat.getColor(itemView.context, R.color.roomkit_accent))
    }
}

fun MessageSenderInfo.roomChatDisplayName(participant: RoomParticipant?): String {
    return listOfNotNull(
        participant?.nameCard,
        participant?.userName,
        nameCard,
        nickname,
        friendRemark,
        userID,
    ).firstOrNull { it.isNotBlank() }.orEmpty()
}
