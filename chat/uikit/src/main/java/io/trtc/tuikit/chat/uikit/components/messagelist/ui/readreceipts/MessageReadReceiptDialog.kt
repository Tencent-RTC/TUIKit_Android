package io.trtc.tuikit.chat.uikit.components.messagelist.ui.readreceipts
import android.app.Dialog
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.WindowThemeUtil
import io.trtc.tuikit.chat.uikit.components.widgets.Avatar
import io.trtc.tuikit.chat.uikit.components.widgets.DialogNavBar
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.group.GroupMember
import io.trtc.tuikit.atomicxcore.api.message.MessageActionStore
import io.trtc.tuikit.atomicxcore.api.message.MessageInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics
import io.trtc.tuikit.chat.uikit.components.common.theme.applyChatFont
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import io.trtc.tuikit.chat.uikit.components.common.ChatDateTimeUtils
import io.trtc.tuikit.chat.uikit.components.messagelist.utils.MessageListMessageSummaryFormatter
import android.graphics.Outline
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import com.bumptech.glide.Glide
import io.trtc.tuikit.atomicx.common.imageloader.ImageLoader
import io.trtc.tuikit.atomicx.common.imageloader.ImageOptions
import io.trtc.tuikit.atomicxcore.api.message.FaceMessagePayload
import io.trtc.tuikit.atomicxcore.api.message.FileMessagePayload
import io.trtc.tuikit.atomicxcore.api.message.ImageMessagePayload
import io.trtc.tuikit.atomicxcore.api.message.TextMessagePayload
import io.trtc.tuikit.atomicxcore.api.message.VideoMessagePayload
import io.trtc.tuikit.chat.uikit.components.common.FileUtil
import io.trtc.tuikit.chat.uikit.components.emojipicker.EmojiManager
import io.trtc.tuikit.chat.uikit.components.emojipicker.EmojiSpanHelper
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.messagerenderers.FaceMessageResourceResolver
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.messagerenderers.ImageMessageRenderPolicy
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.messagerenderers.resolveMessageFileTypeIcon

class MessageReadReceiptDialog(
    context: Context,
    private val message: MessageInfo,
    private val onUserClick: (String) -> Unit = {}
) : Dialog(context, android.R.style.Theme_NoTitleBar) {

    private val density = context.resources.displayMetrics.density
    private val themeStore = ChatThemeStore.shared(context)
    private val messageActionStore = MessageActionStore.create(message)
    private val dialogScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var readTabButton: TextView
    private lateinit var unreadTabButton: TextView
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: MemberAdapter

    private var readMembers: List<GroupMember> = emptyList()
    private var unreadMembers: List<GroupMember> = emptyList()
    private var hasMoreReadMembers: Boolean = false
    private var hasMoreUnreadMembers: Boolean = false
    private var isLoadingMoreRead: Boolean = false
    private var isLoadingMoreUnread: Boolean = false
    private var selectedReadTab = (message.readReceiptInfo?.readCount ?: 0) > 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(
            buildContentView(),
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        val colors = themeStore.themeState.value.colors
        window?.apply {
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            WindowThemeUtil.applyDialogSystemBarStyle(this, colors)
        }
        collectState()
        loadInitialData()
        refreshTabState()
    }

    override fun dismiss() {
        dialogScope.cancel()
        super.dismiss()
    }

    private fun buildContentView(): LinearLayout {
        val colors = themeStore.themeState.value.colors
        adapter = MemberAdapter(onUserClick)
        recyclerView = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = this@MessageReadReceiptDialog.adapter
            overScrollMode = RecyclerView.OVER_SCROLL_NEVER
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (dy <= 0) return
                    maybeLoadMore()
                }
            })
        }
        readTabButton = createTabButton(context.getString(R.string.message_list_read_receipt_read_by)) {
            selectedReadTab = true
            refreshTabState()
        }
        unreadTabButton = createTabButton(context.getString(R.string.message_list_read_receipt_delivered_to)) {
            selectedReadTab = false
            refreshTabState()
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
            setBackgroundColor(colors.listColorDefault)
            fitsSystemWindows = true
        }

        // 标题栏延伸到状态栏区域（Android 15+ 强制 edge-to-edge 时与标题栏同色）
        WindowThemeUtil.extendHeaderUnderStatusBar(root)
        root.addView(
            DialogNavBar.create(
                context,
                DialogNavBar.Config(
                    mode = DialogNavBar.Mode.BackTitle,
                    title = context.getString(R.string.message_list_read_receipt_detail),
                    colors = colors,
                    onLeadingClick = { dismiss() }
                )
            ),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ChatMetrics.px(ChatMetrics.NAV_BAR_HEIGHT)
            )
        )

        root.addView(View(context).apply {
            setBackgroundColor(colors.strokeColorPrimary)
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            1
        ))

        // Ardot 02-13：顶部消息预览区（纯文本），下方 8dp 灰色间隔
        root.addView(buildMessagePreview(), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(View(context).apply {
            setBackgroundColor(colors.bgColorDefault)
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            ChatMetrics.px(PREVIEW_GAP_DP)
        ))

        // Ardot 02-13：已读/未读两等分标签，选中项主色 Medium + 底部 32x3 指示条
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(readTabButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            addView(unreadTabButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            TAB_BAR_HEIGHT_DP.dp
        ))
        content.addView(View(context).apply {
            setBackgroundColor(colors.strokeColorSecondary)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))
        content.addView(recyclerView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        root.addView(content, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        return root
    }

    // 第一行消息时间（13 号 textColorSummary，复用消息列表时间格式），第二行按消息类型渲染内容：
    // 文本（含表情图）、图片/视频缩略图、表情包、文件卡片；其余类型走会话列表同款消息摘要。
    private fun buildMessagePreview(): View {
        val colors = themeStore.themeState.value.colors
        val fonts = themeStore.themeState.value.fonts
        val padding = ChatMetrics.px(PREVIEW_PADDING_DP)
        val timeText = ChatDateTimeUtils.formatMessageListTime(
            timestampMs = message.timestamp?.times(1000),
            yesterdayLabel = context.getString(R.string.message_list_time_yesterday)
        ).orEmpty()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colors.listColorDefault)
            setPadding(padding, padding, padding, padding)
            if (timeText.isNotEmpty()) {
                addView(TextView(context).apply {
                    text = timeText
                    applyChatFont(fonts.tip)
                    setTextColor(colors.textColorSummary)
                    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = ChatMetrics.px(PREVIEW_LINE_GAP_DP) })
            }
            val (contentView, contentParams) = buildPreviewContent()
            addView(contentView, contentParams)
        }
    }

    private fun buildPreviewContent(): Pair<View, LinearLayout.LayoutParams> {
        return when (val payload = message.messagePayload) {
            is TextMessagePayload -> buildPreviewText(payload.text.orEmpty())
            is ImageMessagePayload -> buildPreviewImage(payload)
            is VideoMessagePayload -> buildPreviewVideo(payload)
            is FaceMessagePayload -> buildPreviewFace(payload)
            is FileMessagePayload -> buildPreviewFile(payload)
            else -> buildPreviewText(MessageListMessageSummaryFormatter().format(context, message))
        }
    }

    // 16 号 textColorPrimary，行高 1.5，最多 3 行；表情 key 替换为表情图（与消息列表一致）
    private fun buildPreviewText(rawText: String): Pair<View, LinearLayout.LayoutParams> {
        val colors = themeStore.themeState.value.colors
        val fonts = themeStore.themeState.value.fonts
        val textView = TextView(context).apply {
            text = rawText
            applyChatFont(fonts.subBody)
            setTextColor(colors.textColorPrimary)
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            maxLines = PREVIEW_MAX_LINES
            ellipsize = TextUtils.TruncateAt.END
            val lineHeightPx = textSize * PREVIEW_LINE_HEIGHT_MULTIPLIER
            setLineSpacing(lineHeightPx - paint.getFontMetricsInt(null), 1f)
        }
        EmojiSpanHelper.setEmojiSpanText(
            context = context,
            text = rawText,
            textSizePx = textView.textSize,
            requestView = textView,
            // Same inline emoji as the text bubble (trimmed, centered, no line-height change).
            inlineEmojiSizePx = EmojiSpanHelper.inlineEmojiSizePx(textView)
        ) { spanned -> textView.text = spanned }
        return textView to LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    private fun buildPreviewImage(payload: ImageMessagePayload): Pair<View, LinearLayout.LayoutParams> {
        val (width, height) = previewMediaSize(
            payload.originalImageWidth?.takeIf { it > 0 } ?: 100,
            payload.originalImageHeight?.takeIf { it > 0 } ?: 100
        )
        val imageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToPreviewCorner()
        }
        val options = ImageOptions.Builder()
            .setPlaceImage(R.drawable.message_list_image_error_image)
            .setErrorImage(R.drawable.message_list_image_error_image)
            .build()
        ImageLoader.load(context, imageView, ImageMessageRenderPolicy.resolveDisplayImagePath(payload), options)
        return imageView to LinearLayout.LayoutParams(width, height)
    }

    private fun buildPreviewVideo(payload: VideoMessagePayload): Pair<View, LinearLayout.LayoutParams> {
        val (width, height) = previewMediaSize(
            payload.videoSnapshotWidth?.takeIf { it > 0 } ?: 100,
            payload.videoSnapshotHeight?.takeIf { it > 0 } ?: 100
        )
        val snapshotView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val container = FrameLayout(context).apply {
            clipToPreviewCorner()
            addView(snapshotView, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.message_list_video_play_icon)
            }, FrameLayout.LayoutParams(
                PREVIEW_PLAY_ICON_DP.dp,
                PREVIEW_PLAY_ICON_DP.dp,
                Gravity.CENTER
            ))
        }
        val snapshotPath = payload.videoSnapshotPath?.takeIf { it.isNotBlank() }
            ?: payload.videoSnapshotURL?.takeIf { it.isNotBlank() }
        if (snapshotPath.isNullOrBlank()) {
            snapshotView.setImageResource(R.drawable.message_list_image_error_image)
        } else {
            Glide.with(snapshotView)
                .load(snapshotPath)
                .placeholder(R.drawable.message_list_image_error_image)
                .error(R.drawable.message_list_image_error_image)
                .into(snapshotView)
        }
        return container to LinearLayout.LayoutParams(width, height)
    }

    private fun buildPreviewFace(payload: FaceMessagePayload): Pair<View, LinearLayout.LayoutParams> {
        val imageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val emoji = FaceMessageResourceResolver.resolve(
            faceName = payload.faceData,
            faceIndex = payload.faceIndex ?: -1,
            emojis = EmojiManager.emojiGroupList.flatMap { it.emojis }
        )
        val cachedDrawable = emoji?.let { EmojiManager.getCachedEmojiDrawable(it.key) }
        when {
            emoji == null -> imageView.setImageResource(R.drawable.message_list_image_error_image)
            cachedDrawable != null -> imageView.setImageDrawable(cachedDrawable)
            else -> Glide.with(imageView)
                .load(emoji.emojiUrl)
                .error(R.drawable.message_list_image_error_image)
                .into(imageView)
        }
        return imageView to LinearLayout.LayoutParams(PREVIEW_FACE_SIZE_DP.dp, PREVIEW_FACE_SIZE_DP.dp)
    }

    // 文件：类型图标 + 文件名（16 号 primary，中间省略）+ 大小（13 号 secondary）
    private fun buildPreviewFile(payload: FileMessagePayload): Pair<View, LinearLayout.LayoutParams> {
        val colors = themeStore.themeState.value.colors
        val fonts = themeStore.themeState.value.fonts
        val fileName = payload.fileName.orEmpty()
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        row.addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(resolveMessageFileTypeIcon(fileName))
        }, LinearLayout.LayoutParams(PREVIEW_FILE_ICON_DP.dp, PREVIEW_FILE_ICON_DP.dp))
        row.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = fileName
                applyChatFont(fonts.subBody)
                setTextColor(colors.textColorPrimary)
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
            })
            addView(TextView(context).apply {
                text = FileUtil.formatFileSize(payload.fileSize?.toLong() ?: 0L)
                applyChatFont(fonts.tip)
                setTextColor(colors.textColorSecondary)
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = PREVIEW_FILE_GAP_DP.dp
        })
        return row to LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    // 缩略图按原图比例缩放，长边 PREVIEW_MEDIA_MAX_DP，短边不小于 PREVIEW_MEDIA_MIN_DP
    private fun previewMediaSize(sourceWidth: Int, sourceHeight: Int): Pair<Int, Int> {
        val maxSize = PREVIEW_MEDIA_MAX_DP.dp
        val minSize = PREVIEW_MEDIA_MIN_DP.dp
        val ratio = sourceWidth.toFloat() / sourceHeight.toFloat()
        return if (ratio > 1f) {
            maxSize to (maxSize / ratio).roundToInt().coerceIn(minSize, maxSize)
        } else {
            (maxSize * ratio).roundToInt().coerceIn(minSize, maxSize) to maxSize
        }
    }

    private fun View.clipToPreviewCorner() {
        val radius = ChatMetrics.px(ChatMetrics.CHAT_BUBBLE_RADIUS).toFloat()
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        clipToOutline = true
    }

    private fun createTabButton(
        text: String,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            this.text = text
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            isAllCaps = false
            textSize = ChatThemeStore.shared(context).themeState.value.fonts.subBody.size
            setOnClickListener { onClick() }
        }
    }

    private fun collectState() {
        dialogScope.launch {
            messageActionStore.state.readMemberList.collectLatest { members ->
                readMembers = members.filter { it.userID.isNotBlank() }.distinctBy { it.userID }
                refreshTabState()
            }
        }
        dialogScope.launch {
            messageActionStore.state.unreadMemberList.collectLatest { members ->
                unreadMembers = members.filter { it.userID.isNotBlank() }.distinctBy { it.userID }
                refreshTabState()
            }
        }
        dialogScope.launch {
            messageActionStore.state.hasMoreReadMembers.collectLatest { value ->
                hasMoreReadMembers = value
            }
        }
        dialogScope.launch {
            messageActionStore.state.hasMoreUnreadMembers.collectLatest { value ->
                hasMoreUnreadMembers = value
            }
        }
    }

    private fun loadInitialData() {
        messageActionStore.loadReadMembers(PAGE_SIZE, object : CompletionHandler {
            override fun onSuccess() {}
            override fun onFailure(code: Int, desc: String) {}
        })
        messageActionStore.loadUnreadMembers(PAGE_SIZE, object : CompletionHandler {
            override fun onSuccess() {}
            override fun onFailure(code: Int, desc: String) {}
        })
    }

    private fun maybeLoadMore() {
        if (!::recyclerView.isInitialized) return
        val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return
        val totalItemCount = layoutManager.itemCount
        if (totalItemCount <= 0) return
        val lastVisible = layoutManager.findLastVisibleItemPosition()
        if (lastVisible < totalItemCount - LOAD_MORE_THRESHOLD) return

        if (selectedReadTab) {
            if (hasMoreReadMembers && !isLoadingMoreRead) {
                isLoadingMoreRead = true
                messageActionStore.loadMoreMembers(true, object : CompletionHandler {
                    override fun onSuccess() {
                        isLoadingMoreRead = false
                    }

                    override fun onFailure(code: Int, desc: String) {
                        isLoadingMoreRead = false
                    }
                })
            }
        } else {
            if (hasMoreUnreadMembers && !isLoadingMoreUnread) {
                isLoadingMoreUnread = true
                messageActionStore.loadMoreMembers(false, object : CompletionHandler {
                    override fun onSuccess() {
                        isLoadingMoreUnread = false
                    }

                    override fun onFailure(code: Int, desc: String) {
                        isLoadingMoreUnread = false
                    }
                })
            }
        }
    }

    private fun refreshTabState() {
        if (!::readTabButton.isInitialized || !::unreadTabButton.isInitialized) {
            return
        }
        val colors = themeStore.themeState.value.colors
        val indicator = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = TAB_INDICATOR_HEIGHT_DP.dp / 2f
            setColor(colors.buttonColorPrimaryDefault)
        }
        val selectedBackground = LayerDrawable(arrayOf(indicator)).apply {
            setLayerGravity(0, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            setLayerSize(0, TAB_INDICATOR_WIDTH_DP.dp, TAB_INDICATOR_HEIGHT_DP.dp)
        }
        readTabButton.background = if (selectedReadTab) selectedBackground else null
        unreadTabButton.background = if (selectedReadTab) null else selectedBackground
        val fonts = themeStore.themeState.value.fonts
        readTabButton.applyChatFont(if (selectedReadTab) fonts.medium16 else fonts.regular16)
        unreadTabButton.applyChatFont(if (selectedReadTab) fonts.regular16 else fonts.medium16)
        readTabButton.text = context.getString(
            R.string.message_list_read_receipt_read_by,
        ) + " (${readMembers.size})"
        unreadTabButton.text = context.getString(
            R.string.message_list_read_receipt_delivered_to,
        ) + " (${unreadMembers.size})"
        readTabButton.setTextColor(
            if (selectedReadTab) colors.buttonColorPrimaryDefault else colors.textColorSecondary
        )
        unreadTabButton.setTextColor(
            if (selectedReadTab) colors.textColorSecondary else colors.buttonColorPrimaryDefault
        )
        adapter.submitList(if (selectedReadTab) readMembers else unreadMembers)
        recyclerView.post { maybeLoadMore() }
    }

    private inner class MemberAdapter(
        private val onUserClick: (String) -> Unit
    ) : RecyclerView.Adapter<MemberViewHolder>() {

        private var items: List<GroupMember> = emptyList()

        fun submitList(data: List<GroupMember>) {
            items = data
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MemberViewHolder {
            val row = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(16.dp, 0, 16.dp, 0)
                minimumHeight = ChatMetrics.px(ChatMetrics.CONTACT_ITEM_HEIGHT)
            }
            val avatarView = Avatar(parent.context).apply {
                setSize(Avatar.AvatarSize.S)
            }
            val nameView = TextView(parent.context).apply {
                textSize = ChatThemeStore.shared(context).themeState.value.fonts.body.size
            }
            val avatarSize = ChatMetrics.px(ChatMetrics.CONTACT_AVATAR)
            row.addView(avatarView, LinearLayout.LayoutParams(avatarSize, avatarSize))
            row.addView(nameView, LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply {
                marginStart = 12.dp
            })
            return MemberViewHolder(row, avatarView, nameView)
        }

        override fun onBindViewHolder(holder: MemberViewHolder, position: Int) {
            val member = items[position]
            val colors = themeStore.themeState.value.colors
            val displayName = member.nameCard
                ?.takeIf { it.isNotBlank() }
                ?: member.nickname?.takeIf { it.isNotBlank() }
                ?: member.userID
            holder.nameView.text = displayName
            holder.nameView.setTextColor(colors.textColorPrimary)
            holder.avatarView.setContent(
                Avatar.AvatarContent.Image(
                    url = member.avatarURL.orEmpty(),
                    fallbackName = displayName
                )
            )
            holder.itemView.setOnClickListener {
                onUserClick(member.userID)
            }
        }

        override fun getItemCount(): Int = items.size
    }

    private class MemberViewHolder(
        itemView: View,
        val avatarView: Avatar,
        val nameView: TextView
    ) : RecyclerView.ViewHolder(itemView)

    private val Int.dp: Int
        get() = (this * density).roundToInt()

    companion object {
        private const val PAGE_SIZE = 20
        private const val LOAD_MORE_THRESHOLD = 5
        private const val TAB_BAR_HEIGHT_DP = 48
        private const val TAB_INDICATOR_WIDTH_DP = 32
        private const val TAB_INDICATOR_HEIGHT_DP = 3
        private const val PREVIEW_PADDING_DP = 16
        private const val PREVIEW_LINE_GAP_DP = 8
        private const val PREVIEW_GAP_DP = 8
        private const val PREVIEW_MAX_LINES = 3
        private const val PREVIEW_LINE_HEIGHT_MULTIPLIER = 1.5f
        private const val PREVIEW_MEDIA_MAX_DP = 120
        private const val PREVIEW_MEDIA_MIN_DP = 48
        private const val PREVIEW_FACE_SIZE_DP = 64
        private const val PREVIEW_PLAY_ICON_DP = 32
        private const val PREVIEW_FILE_ICON_DP = 40
        private const val PREVIEW_FILE_GAP_DP = 12
    }
}