package com.trtc.uikit.roomkit.inroom.features.transcription.transcriptlist

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.LayerDrawable
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.format.DateFormat
import android.text.style.BackgroundColorSpan
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.avatar.RoomAvatar
import com.trtc.uikit.roomkit.base.popup.RoomPopup
import com.trtc.uikit.roomkit.base.theme.RoomLoadingDotsView
import com.trtc.uikit.roomkit.base.theme.RoomShadowDrawable
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.toast.RoomToast
import com.trtc.uikit.roomkit.base.util.dpF
import com.trtc.uikit.roomkit.base.util.translatedText
import io.trtc.tuikit.atomicxcore.api.ai.AITranscriberStore
import io.trtc.tuikit.atomicxcore.api.ai.TranscriberMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class TranscriptListView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val transcriptContent: View
    private val titleText: TextView
    private val searchInput: EditText
    private val recyclerView: RecyclerView
    private lateinit var adapter: TranscriptAdapter
    private val emptyView: View
    private val emptyIcon: ImageView
    private val emptyText: TextView
    private val jumpButton: ImageView
    private val copyButton: ImageView
    private val settingsButton: ImageView
    private val settingsPopup = RoomPopup(context)
    private var settingsContent: TranscriptSettingsView? = null
    private var subscribeJob: Job? = null
    private var roomID = ""
    private var messages: List<TranscriberMessage> = emptyList()
    private var displayedMessages: List<TranscriberMessage> = emptyList()
    private var searchWords = ""

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_transcript_list, this, true)
        transcriptContent = getChildAt(0)
        titleText = (transcriptContent as ViewGroup).getChildAt(0) as TextView
        searchInput = findViewById(R.id.transcript_search)
        recyclerView = findViewById(R.id.transcript_recycler)
        emptyView = findViewById(R.id.transcript_empty)
        emptyIcon = (emptyView as ViewGroup).getChildAt(0) as ImageView
        emptyText = findViewById(R.id.transcript_empty_text)
        jumpButton = findViewById(R.id.transcript_jump)
        applyJumpTheme()
        copyButton = findViewById(R.id.transcript_copy)
        settingsButton = findViewById(R.id.transcript_settings)
        recyclerView.layoutManager = LinearLayoutManager(context)
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                updateJumpVisibility()
            }
        })
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                searchWords = s?.toString()?.trim().orEmpty()
                updateMessages(scrollToTop = true)
            }
        })
        copyButton.setOnClickListener { copyTranscript() }
        settingsButton.setOnClickListener { showSettings() }
        jumpButton.setOnClickListener { scrollToLatest() }
    }

    fun init(roomID: String) {
        this.roomID = roomID
        adapter = TranscriptAdapter(roomID)
        recyclerView.adapter = adapter
        subscribe()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        subscribe()
    }

    override fun onDetachedFromWindow() {
        settingsPopup.dismiss()
        subscribeJob?.cancel()
        subscribeJob = null
        super.onDetachedFromWindow()
    }

    private fun applyTheme() {
        val primary = ContextCompat.getColor(context, R.color.roomkit_fg_primary)
        val secondary = ContextCompat.getColor(context, R.color.roomkit_fg_secondary)
        val tertiary = ContextCompat.getColor(context, R.color.roomkit_fg_tertiary)
        transcriptContent.setBackgroundColor(ContextCompat.getColor(context, R.color.roomkit_bg_surface))
        titleText.setTextColor(primary)
        searchInput.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_input_search_bg)
        searchInput.setTextColor(primary)
        searchInput.setHintTextColor(tertiary)
        searchInput.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.roomkit_icon_search, 0, 0, 0)
        copyButton.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_copy))
        ImageViewCompat.setImageTintList(copyButton, ColorStateList.valueOf(secondary))
        settingsButton.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_settings))
        ImageViewCompat.setImageTintList(settingsButton, ColorStateList.valueOf(secondary))
        emptyIcon.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_caption))
        ImageViewCompat.setImageTintList(emptyIcon, ColorStateList.valueOf(tertiary))
        emptyText.setTextColor(tertiary)
        jumpButton.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_collapse))
        applyJumpTheme()
        if (::adapter.isInitialized) adapter.applyTheme(recyclerView)
    }

    private fun applyJumpTheme() {
        val jumpShadow = RoomShadowDrawable(
            color = ContextCompat.getColor(context, R.color.roomkit_transcript_jump_shadow),
            cornerRadius = context.dpF(14f),
            blurRadius = context.dpF(4f),
            offsetX = 0f,
            offsetY = context.dpF(2f),
            clipToBounds = false,
        )
        val jumpBackground = requireNotNull(ContextCompat.getDrawable(context, R.drawable.roomkit_bg_transcript_jump))
        jumpButton.background = LayerDrawable(arrayOf(jumpShadow, jumpBackground))
        jumpButton.setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    private fun subscribe() {
        val transcriber = AITranscriberStore.create(roomID)
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main).launch {
            transcriber.transcriberState.realtimeMessageList.collect { list ->
                messages = list
                updateMessages()
            }
        }
    }

    private fun updateMessages(scrollToTop: Boolean = false) {
        val wasAtBottom = !recyclerView.canScrollVertically(1)
        displayedMessages = if (searchWords.isEmpty()) {
            messages
        } else {
            messages.filter { message ->
                message.sourceText.contains(searchWords, ignoreCase = true)
                        || message.translationTexts.values.any { it.contains(searchWords, ignoreCase = true) }
            }
        }
        val isEmpty = displayedMessages.isEmpty()
        recyclerView.visibility = if (isEmpty) GONE else VISIBLE
        emptyView.visibility = if (isEmpty) VISIBLE else GONE
        val emptyTextRes = if (searchWords.isNotEmpty()) {
            R.string.roomkit_transcription_no_match
        } else {
            R.string.roomkit_transcription_empty_hint
        }
        emptyText.setText(emptyTextRes)
        val copyDescriptionRes = if (searchWords.isEmpty()) {
            R.string.roomkit_transcription_copy_all
        } else {
            R.string.roomkit_transcription_copy_results
        }
        copyButton.contentDescription = context.getString(copyDescriptionRes)
        adapter.updateData(displayedMessages, searchWords) {
            recyclerView.post {
                when {
                    isEmpty -> Unit
                    scrollToTop -> recyclerView.scrollToPosition(0)
                    searchWords.isEmpty() && wasAtBottom -> recyclerView.scrollToPosition(displayedMessages.size - 1)
                }
                updateJumpVisibility()
            }
        }
    }

    private fun updateJumpVisibility() {
        val canScrollDown = displayedMessages.isNotEmpty() && recyclerView.canScrollVertically(1)
        jumpButton.visibility = if (canScrollDown) VISIBLE else GONE
    }

    private fun scrollToLatest() {
        if (adapter.itemCount == 0) return
        recyclerView.smoothScrollToPosition(adapter.itemCount - 1)
        recyclerView.post { updateJumpVisibility() }
    }

    private fun copyTranscript() {
        val text = displayedMessages.joinToString("\n") { message ->
            val translatedText = translatedText(message, roomID)
            val translation = if (translatedText.isEmpty()) "" else "\n$translatedText"
            val speakerName = message.speakerUserName.ifBlank { message.speakerUserId }
            "[${transcriptTime(message.timestamp)}] $speakerName：${message.sourceText}$translation"
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.roomkit_caption_title), text))
        RoomToast.show(
            context,
            context.getString(
                if (searchWords.isEmpty()) R.string.roomkit_transcription_copied_all
                else R.string.roomkit_transcription_copied_results,
                displayedMessages.size.toString(),
            ),
        )
    }

    private fun showSettings() {
        if (settingsContent == null) {
            settingsContent = TranscriptSettingsView(context).also {
                it.init(roomID)
                settingsPopup.heightFraction = 0.60f
                settingsPopup.setContentView(it)
            }
        }
        settingsPopup.show()
    }

    class TranscriptAdapter(private val roomID: String) :
        ListAdapter<TranscriberMessage, TranscriptAdapter.TranscriptHolder>(TranscriptDiffCallback) {

        private var searchWords = ""

        fun updateData(messages: List<TranscriberMessage>, searchWords: String, onCommitted: () -> Unit) {
            val refreshHighlights = this.searchWords != searchWords
            this.searchWords = searchWords
            if (refreshHighlights) notifyItemRangeChanged(0, currentList.size)
            submitList(messages.toList(), onCommitted)
        }

        internal fun applyTheme(recyclerView: RecyclerView) {
            for (index in 0 until recyclerView.childCount) {
                val holder = recyclerView.getChildViewHolder(recyclerView.getChildAt(index))
                (holder as? TranscriptHolder)?.applyTheme()
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TranscriptHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.roomkit_transcript_item, parent, false)
            return TranscriptHolder(view)
        }

        override fun onBindViewHolder(holder: TranscriptHolder, position: Int) {
            holder.bind(currentList[position], searchWords, roomID)
        }

        class TranscriptHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val avatar: RoomAvatar = itemView.findViewById(R.id.transcript_avatar)
            private val name: TextView = itemView.findViewById(R.id.transcript_name)
            private val time: TextView = itemView.findViewById(R.id.transcript_time)
            private val source: TextView = itemView.findViewById(R.id.transcript_source)
            private val sourceLoading: RoomLoadingDotsView =
                itemView.findViewById(R.id.transcript_source_transcribing)
            private val translationContainer: LinearLayout =
                itemView.findViewById(R.id.transcript_translation_container)
            private val translation: TextView = itemView.findViewById(R.id.transcript_translation)
            private val translationLoading: RoomLoadingDotsView =
                itemView.findViewById(R.id.transcript_translation_transcribing)
            private val bubble: View = translationContainer.parent as View
            private var sourceText = ""
            private var translatedText = ""
            private var highlightWords = ""

            fun bind(message: TranscriberMessage, searchWords: String, roomID: String) {
                sourceText = message.sourceText
                highlightWords = searchWords
                val speakerName = message.speakerUserName.ifBlank { message.speakerUserId }
                avatar.text = speakerName
                name.text = speakerName
                time.text = transcriptTime(message.timestamp)
                val isTranscribing = !message.isCompleted
                sourceLoading.visibility = if (isTranscribing) VISIBLE else GONE
                translatedText = translatedText(message, roomID)
                val showTranslation = translatedText.isNotBlank()
                translationContainer.visibility = if (showTranslation) VISIBLE else GONE
                translationLoading.visibility = if (showTranslation && isTranscribing) VISIBLE else GONE
                applyTheme()
            }

            internal fun applyTheme() {
                val tertiary = ContextCompat.getColor(itemView.context, R.color.roomkit_fg_tertiary)
                avatar.invalidate()
                name.setTextColor(ContextCompat.getColor(itemView.context, R.color.roomkit_fg_primary))
                time.setTextColor(tertiary)
                source.setTextColor(ContextCompat.getColor(itemView.context, R.color.roomkit_fg_primary))
                translation.setTextColor(ContextCompat.getColor(itemView.context, R.color.roomkit_fg_secondary))
                bubble.background = AppCompatResources.getDrawable(itemView.context, R.drawable.roomkit_bg_transcript_bubble)
                source.text = highlighted(sourceText, highlightWords)
                translation.text = highlighted(translatedText, highlightWords)
                sourceLoading.setDotColor(tertiary)
                translationLoading.setDotColor(tertiary)
            }

            private fun highlighted(text: String, searchWords: String): CharSequence {
                val keyword = searchWords.trim()
                if (keyword.isEmpty()) return text
                val result = SpannableString(text)
                val highlightColor = ContextCompat.getColor(itemView.context, R.color.roomkit_accent_border)
                var start = text.indexOf(keyword, startIndex = 0, ignoreCase = true)
                while (start >= 0) {
                    result.setSpan(
                        BackgroundColorSpan(highlightColor),
                        start,
                        start + keyword.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                    start = text.indexOf(keyword, startIndex = start + keyword.length, ignoreCase = true)
                }
                return result
            }
        }
    }
}

private object TranscriptDiffCallback : DiffUtil.ItemCallback<TranscriberMessage>() {
    override fun areItemsTheSame(oldItem: TranscriberMessage, newItem: TranscriberMessage): Boolean =
        oldItem.segmentId == newItem.segmentId

    override fun areContentsTheSame(oldItem: TranscriberMessage, newItem: TranscriberMessage): Boolean =
        oldItem == newItem
}

private fun transcriptTime(timestamp: Long): String = DateFormat.format("HH:mm", timestamp).toString()
