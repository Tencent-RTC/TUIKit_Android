package io.trtc.tuikit.chat.uikit.components.messagelist.ui.messagerenderers
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.os.Build
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.bitmap.FitCenter
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.ChatDateTimeUtils
import io.trtc.tuikit.chat.uikit.components.messagelist.config.MessageListConfigProtocol
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.MessageRenderConfig
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.MessageRenderer
import io.trtc.tuikit.chat.uikit.components.messagelist.viewmodel.MessageListViewModel
import io.trtc.tuikit.atomicxcore.api.message.MessageInfo
import io.trtc.tuikit.atomicxcore.api.message.MessageStatus
import io.trtc.tuikit.atomicxcore.api.message.VideoMessagePayload
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens
import java.util.concurrent.atomic.AtomicLong

class VideoMessageRenderer : MessageRenderer {

    companion object {
        private const val BUBBLE_CORNER_RADIUS_DP = 12f
        private const val MAX_SIZE_DP = 200f
        private const val MIN_SIZE_DP = 80f
        private const val PLAY_ICON_SIZE_DP = 44f
        private const val DURATION_CHIP_RADIUS_DP = 4f
        private const val DURATION_CHIP_BG_COLOR = 0x66000000.toInt()
        private const val DURATION_HORIZONTAL_PADDING_DP = 6f
        private const val DURATION_VERTICAL_PADDING_DP = 2f
        private const val DURATION_MARGIN_DP = 8f
        private val bindTokenGenerator = AtomicLong(0L)
    }

    override val renderConfig: MessageRenderConfig
        get() = MessageRenderConfig(showMessageMeta = true, useDefaultBubble = false)

    override fun createView(context: Context, parent: ViewGroup): View {
        val density = context.resources.displayMetrics.density
        val cornerRadiusPx = BUBBLE_CORNER_RADIUS_DP * density
        val container = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                (MAX_SIZE_DP * density).toInt(),
                (MAX_SIZE_DP * density).toInt()
            )
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
                }
            }
            clipToOutline = true
        }

        val imageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            tag = "snapshot"
        }
        container.addView(imageView)

        val playIcon = ImageView(context).apply {
            setImageResource(R.drawable.message_list_video_play_icon)
            layoutParams = FrameLayout.LayoutParams(
                (PLAY_ICON_SIZE_DP * density).toInt(),
                (PLAY_ICON_SIZE_DP * density).toInt(),
                Gravity.CENTER
            )
            tag = "play_icon"
        }
        container.addView(playIcon)

        val horizontalPadding = (DURATION_HORIZONTAL_PADDING_DP * density).toInt()
        val verticalPadding = (DURATION_VERTICAL_PADDING_DP * density).toInt()
        val durationMargin = (DURATION_MARGIN_DP * density).toInt()
        val durationView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.WHITE)
            setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = DURATION_CHIP_RADIUS_DP * density
                setColor(DURATION_CHIP_BG_COLOR)
            }
            tag = "duration"
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply {
                setMargins(durationMargin, durationMargin, durationMargin, durationMargin)
            }
        }
        container.addView(durationView)

        return container
    }

    override fun bindView(
        view: View,
        message: MessageInfo,
        viewModel: MessageListViewModel,
        config: MessageListConfigProtocol,
        colors: ChatColorTokens
    ) {
        val container = view as FrameLayout
        val imageView = container.findViewWithTag<ImageView>("snapshot")
        val durationView = container.findViewWithTag<TextView>("duration")

        val density = view.context.resources.displayMetrics.density
        val payload = message.messagePayload as? VideoMessagePayload
        val snapshotPath = payload?.videoSnapshotPath?.takeIf { it.isNotBlank() }
            ?: payload?.videoSnapshotURL?.takeIf { it.isNotBlank() }

        val maxSize = (MAX_SIZE_DP * density).toInt()
        val minSize = (MIN_SIZE_DP * density).toInt()
        val resolvedDimensions = MediaBubbleSizeResolver.resolveDimensions(
            explicitWidth = payload?.videoSnapshotWidth ?: 0,
            explicitHeight = payload?.videoSnapshotHeight ?: 0,
            candidatePaths = listOf(payload?.videoSnapshotPath, payload?.videoSnapshotURL)
        )
        val bubbleSize = MediaBubbleSizeResolver.calculateBubbleSize(
            mediaWidth = resolvedDimensions?.width ?: 0,
            mediaHeight = resolvedDimensions?.height ?: 0,
            minSizePx = minSize,
            maxSizePx = maxSize
        )
        applyContainerSize(container, bubbleSize.width, bubbleSize.height)

        val bindToken = bindTokenGenerator.incrementAndGet()
        container.setTag(R.id.message_list_video_snapshot_bind_token_tag, bindToken)

        val onDimensionsResolved: ((Int, Int) -> Unit)? =
            if (resolvedDimensions == null && !snapshotPath.isNullOrBlank()) {
                { intrinsicWidth, intrinsicHeight ->
                    MediaBubbleSizeResolver.cacheDimensions(
                        snapshotPath,
                        intrinsicWidth,
                        intrinsicHeight
                    )
                    if (container.getTag(R.id.message_list_video_snapshot_bind_token_tag) == bindToken) {
                        val updatedSize = MediaBubbleSizeResolver.calculateBubbleSize(
                            mediaWidth = intrinsicWidth,
                            mediaHeight = intrinsicHeight,
                            minSizePx = minSize,
                            maxSizePx = maxSize
                        )
                        applyContainerSize(container, updatedSize.width, updatedSize.height)
                    }
                }
            } else {
                null
            }

        VideoSnapshotImageLoader.load(
            context = view.context,
            imageView = imageView,
            snapshotPath = snapshotPath,
            onDimensionsResolved = onDimensionsResolved
        )

        val durationSeconds = payload?.videoDuration ?: 0
        durationView.text = ChatDateTimeUtils.formatDurationSeconds(durationSeconds.toLong())

        if (message.status == MessageStatus.VIOLATION) {
            view.setOnClickListener(null)
            view.isClickable = false
        } else {
            view.isClickable = true
            view.setOnClickListener {
                viewModel.showImage(view.context, message)
            }
        }
    }

    private fun applyContainerSize(view: View, width: Int, height: Int) {
        val layoutParams = view.layoutParams ?: return
        if (layoutParams.width != width || layoutParams.height != height) {
            layoutParams.width = width
            layoutParams.height = height
            view.layoutParams = layoutParams
        }
    }
}

internal object VideoSnapshotImageLoadPolicy {
    val placeholderScaleType: ImageView.ScaleType = ImageView.ScaleType.CENTER_CROP
    val loadedScaleType: ImageView.ScaleType = ImageView.ScaleType.FIT_CENTER
}

private object VideoSnapshotImageLoader {
    fun load(
        context: Context,
        imageView: ImageView,
        snapshotPath: String?,
        onDimensionsResolved: ((Int, Int) -> Unit)? = null
    ) {
        imageView.scaleType = VideoSnapshotImageLoadPolicy.placeholderScaleType
        if (snapshotPath.isNullOrBlank()) {
            Glide.with(context.applicationContext).clear(imageView)
            imageView.setImageResource(R.drawable.message_list_image_error_image)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1
            && context is Activity
            && (context.isFinishing || context.isDestroyed)
        ) {
            return
        }
        Glide.with(context.applicationContext)
            .load(snapshotPath)
            .apply(
                RequestOptions()
                    .transform(FitCenter())
                    .placeholder(R.drawable.message_list_image_error_image)
                    .error(R.drawable.message_list_image_error_image)
            )
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>?,
                    isFirstResource: Boolean
                ): Boolean {
                    imageView.scaleType = VideoSnapshotImageLoadPolicy.placeholderScaleType
                    return false
                }

                override fun onResourceReady(
                    resource: Drawable?,
                    model: Any?,
                    target: Target<Drawable>?,
                    dataSource: DataSource?,
                    isFirstResource: Boolean
                ): Boolean {
                    imageView.scaleType = VideoSnapshotImageLoadPolicy.loadedScaleType
                    if (onDimensionsResolved != null &&
                        resource != null &&
                        resource.intrinsicWidth > 0 &&
                        resource.intrinsicHeight > 0
                    ) {
                        onDimensionsResolved(resource.intrinsicWidth, resource.intrinsicHeight)
                    }
                    return false
                }
            })
            .into(imageView)
    }
}
