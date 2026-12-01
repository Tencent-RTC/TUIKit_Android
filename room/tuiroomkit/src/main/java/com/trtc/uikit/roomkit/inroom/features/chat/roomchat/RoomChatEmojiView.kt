package com.trtc.uikit.roomkit.inroom.features.chat.roomchat

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.trtc.uikit.roomkit.R

class RoomChatEmojiView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    var onSelect: ((String) -> Unit)? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_chat_emoji_view, this, true)
        val recyclerView = findViewById<RecyclerView>(R.id.emoji_recycler)
        recyclerView.layoutManager = GridLayoutManager(context, EMOJI_COLUMN_COUNT)
        recyclerView.adapter = EmojiAdapter { emoji -> onSelect?.invoke(emoji) }
    }

    private class EmojiAdapter(
        private val onSelect: (String) -> Unit,
    ) : RecyclerView.Adapter<EmojiViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EmojiViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.roomkit_chat_emoji_item, parent, false)
            return EmojiViewHolder(view)
        }

        override fun getItemCount(): Int = supportedEmojis.size

        override fun onBindViewHolder(holder: EmojiViewHolder, position: Int) {
            holder.bind(supportedEmojis[position], onSelect)
        }
    }

    private class EmojiViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val emojiText: TextView = itemView.findViewById(R.id.emoji_text)

        fun bind(emoji: String, onSelect: (String) -> Unit) {
            emojiText.text = emoji
            itemView.setOnClickListener { onSelect(emoji) }
        }
    }

    companion object {
        val supportedEmojis = listOf(
            "😀", "😂", "🤣", "😊", "😍", "🥰", "😘", "😜", "🤔", "😎", "🥳", "😢", "😱", "🤗", "🙌", "💪",
            "👍", "👏", "❤️", "🔥", "⭐", "🎉", "🎊", "💯", "😇", "🤩", "😋", "🤭", "😏", "🥺", "😤", "🫡",
            "👋", "✌️", "🤝", "💐", "🌹", "🏆", "🎵", "💡",
        )
        private const val EMOJI_COLUMN_COUNT = 8
    }
}
