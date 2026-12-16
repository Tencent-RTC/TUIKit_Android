package com.trtc.uikit.roomkit.inroom.features.chat.roomchat

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.util.dp
import io.trtc.tuikit.atomicxcore.api.message.ImageMessagePayload
import java.io.File
import kotlin.math.max
import kotlin.math.min

class RoomChatImagePreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private lateinit var imageView: ImageView
    private var sources: List<String> = emptyList()
    private var loadTarget: CustomTarget<Drawable>? = null
    private val baseMatrix = Matrix()
    private val drawMatrix = Matrix()
    private val contentRect = RectF()
    private var currentScale = 1f
    private var translationX = 0f
    private var translationY = 0f

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val nextScale = (currentScale * detector.scaleFactor).coerceIn(1f, MAX_SCALE)
                val appliedFactor = nextScale / currentScale
                translationX = detector.focusX - (detector.focusX - translationX) * appliedFactor
                translationY = detector.focusY - (detector.focusY - translationY) * appliedFactor
                currentScale = nextScale
                applyMatrix()
                return true
            }
        },
    )
    private val panDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent): Boolean = true

            override fun onScroll(
                firstEvent: MotionEvent?,
                currentEvent: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                if (currentScale > 1f) {
                    translationX -= distanceX
                    translationY -= distanceY
                    applyMatrix()
                }
                return true
            }
        },
    )

    override fun onFinishInflate() {
        super.onFinishInflate()
        imageView = findViewById(R.id.preview_image)
        imageView.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            panDetector.onTouchEvent(event)
            true
        }
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
    }

    private fun applyTheme() {
        setBackgroundColor(ContextCompat.getColor(context, R.color.roomkit_bg_surface))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val screenHeight = resources.displayMetrics.heightPixels
        val height = min((screenHeight * HEIGHT_FRACTION).toInt(), context.dp(MAX_HEIGHT_DP))
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        resetImageMatrix()
    }

    override fun onDetachedFromWindow() {
        loadTarget?.let { Glide.with(this).clear(it) }
        loadTarget = null
        super.onDetachedFromWindow()
    }

    fun setImage(payload: ImageMessagePayload) {
        val localPaths = listOfNotNull(
            payload.originalImagePath,
            payload.largeImagePath,
            payload.thumbImagePath,
        ).filter { File(it).exists() }
        val remoteURLs = listOfNotNull(
            payload.originalImageURL,
            payload.largeImageURL,
            payload.thumbImageURL,
        ).filter { it.isNotBlank() }
        sources = localPaths + remoteURLs
        loadSource(0)
    }

    private fun loadSource(index: Int) {
        if (index >= sources.size) return
        loadTarget?.let { Glide.with(this).clear(it) }
        val target = object : CustomTarget<Drawable>() {
            override fun onResourceReady(resource: Drawable, transition: Transition<in Drawable>?) {
                imageView.setImageDrawable(resource)
                imageView.post { resetImageMatrix() }
            }

            override fun onLoadFailed(errorDrawable: Drawable?) {
                loadSource(index + 1)
            }

            override fun onLoadCleared(placeholder: Drawable?) = Unit
        }
        loadTarget = target
        Glide.with(this).load(sources[index]).into(target)
    }

    private fun resetImageMatrix() {
        if (!::imageView.isInitialized) return
        val drawable = imageView.drawable ?: return
        if (width == 0 || height == 0 || drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0) return
        currentScale = 1f
        translationX = 0f
        translationY = 0f
        val scale = min(
            width.toFloat() / drawable.intrinsicWidth,
            height.toFloat() / drawable.intrinsicHeight,
        )
        baseMatrix.reset()
        baseMatrix.setScale(scale, scale)
        baseMatrix.postTranslate(
            (width - drawable.intrinsicWidth * scale) / 2f,
            (height - drawable.intrinsicHeight * scale) / 2f,
        )
        applyMatrix()
    }

    private fun applyMatrix() {
        val drawable = imageView.drawable ?: return
        drawMatrix.set(baseMatrix)
        drawMatrix.postScale(currentScale, currentScale)
        drawMatrix.postTranslate(translationX, translationY)
        contentRect.set(0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
        drawMatrix.mapRect(contentRect)
        val correctionX = when {
            contentRect.width() <= width -> (width - contentRect.width()) / 2f - contentRect.left
            contentRect.left > 0 -> -contentRect.left
            contentRect.right < width -> width - contentRect.right
            else -> 0f
        }
        val correctionY = when {
            contentRect.height() <= height -> (height - contentRect.height()) / 2f - contentRect.top
            contentRect.top > 0 -> -contentRect.top
            contentRect.bottom < height -> height - contentRect.bottom
            else -> 0f
        }
        translationX += correctionX
        translationY += correctionY
        drawMatrix.postTranslate(correctionX, correctionY)
        imageView.imageMatrix = drawMatrix
    }

    private companion object {
        const val HEIGHT_FRACTION = 0.7f
        const val MAX_HEIGHT_DP = 560
        const val MAX_SCALE = 5f
    }
}
