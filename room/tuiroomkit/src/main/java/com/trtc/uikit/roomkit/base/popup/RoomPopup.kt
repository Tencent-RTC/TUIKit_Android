package com.trtc.uikit.roomkit.base.popup

import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import android.app.Activity
import android.content.Context
import androidx.core.content.ContextCompat
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.trtc.uikit.roomkit.base.util.MIN_BOTTOM_CLEARANCE_DP
import com.trtc.uikit.roomkit.base.util.dp
import kotlin.math.max

class RoomPopup(context: Context) {

    enum class ContentHeight { FILL, AUTO }
    enum class DismissReason { MASK, DRAG }

    private val dialog: BottomSheetDialog
    private val panelView: LinearLayout
    private val contentContainer: ClampedFrame
    private val handleArea: FrameLayout
    private val behavior: BottomSheetBehavior<*>
    private val displayHeightPx: Int
    private val activity: Activity
    private var suppressDismissCallback = false
    private var previousLightStatusBars: Boolean? = null
    private var contentHeight = ContentHeight.FILL

    var onDismiss: ((DismissReason) -> Unit)? = null

    var heightFraction: Float = DEFAULT_HEIGHT_FRACTION

    private var customPanelBackgroundColor: Int? = null
    private var customPanelBorderColor: Int? = null

    var panelBackgroundColor: Int
        get() = customPanelBackgroundColor ?: ContextCompat.getColor(dialog.context, R.color.roomkit_bg_surface)
        set(value) { customPanelBackgroundColor = value; applyPanelBackground() }

    var panelBorderWidth: Int = 1
        set(value) { field = value; applyPanelBackground() }

    var panelBorderColor: Int
        get() = customPanelBorderColor ?: ContextCompat.getColor(dialog.context, R.color.roomkit_popup_border)
        set(value) { customPanelBorderColor = value; applyPanelBackground() }

    var showsHandleBar: Boolean = true
        set(value) { field = value; applyHandleBarVisibility() }

    var closeOnMask: Boolean = true

    var dragDismiss: Boolean = true

    init {
        require(context is Activity) { "RoomPopup requires an Activity context" }
        activity = context
        displayHeightPx = context.resources.displayMetrics.heightPixels
        dialog = BottomSheetDialog(context, R.style.RoomKitBottomSheetDialog)
        dialog.window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)

        panelView = PanelView(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        handleArea = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(12))
            addView(
                View(context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        context.dp(36),
                        context.dp(4),
                        Gravity.CENTER_HORIZONTAL or Gravity.TOP,
                    ).apply {
                        topMargin = context.dp(8)
                    }
                },
            )
        }
        contentContainer = ClampedFrame(context).apply {
            maxHeightPx = (displayHeightPx * DEFAULT_HEIGHT_FRACTION).toInt()
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        panelView.addView(handleArea)
        panelView.addView(contentContainer)

        dialog.setContentView(panelView)
        dialog.setCancelable(true)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)

        behavior = dialog.behavior.apply {
            isHideable = true
            skipCollapsed = true
            isFitToContents = true
        }
        behavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                if (newState == BottomSheetBehavior.STATE_HIDDEN && !suppressDismissCallback) {
                    onDismiss?.invoke(DismissReason.DRAG)
                }
            }

            override fun onSlide(bottomSheet: View, slideOffset: Float) = Unit
        })
        dialog.setOnCancelListener {
            if (!suppressDismissCallback) onDismiss?.invoke(DismissReason.MASK)
        }
        dialog.setOnDismissListener {
            RoomTheme.unregister(dialog)
            suppressDismissCallback = false
            previousLightStatusBars?.let {
                WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                    .isAppearanceLightStatusBars = it
            }
            previousLightStatusBars = null
        }

        applyStyle()
    }

    fun setContentView(view: View, height: ContentHeight = ContentHeight.FILL) {
        contentHeight = height
        contentContainer.removeAllViews()
        contentContainer.addView(
            view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        updateContentHeight()
    }

    private fun updateContentHeight() {
        contentContainer.maxHeightPx = (displayHeightPx * minOf(heightFraction, 1f)).toInt()
        val view = contentContainer.getChildAt(0) ?: return
        val panelHeight = (displayHeightPx * heightFraction).toInt()
        view.layoutParams.height = when (contentHeight) {
            ContentHeight.AUTO -> ViewGroup.LayoutParams.WRAP_CONTENT
            ContentHeight.FILL ->
                (panelHeight - handleArea.layoutParams.height - panelView.paddingBottom).coerceAtLeast(0)
        }
        view.requestLayout()
    }

    fun show() {
        val owner = dialog.ownerActivity
        if (owner != null && (owner.isFinishing || owner.isDestroyed)) return
        applyStyle()
        applyBottomClearance()
        dialog.setCancelable(closeOnMask)
        behavior.isDraggable = dragDismiss
        behavior.isHideable = dragDismiss
        dialog.window?.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        if (!dialog.isShowing && previousLightStatusBars == null) {
            previousLightStatusBars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                .isAppearanceLightStatusBars
        }
        dialog.show()
        RoomTheme.register(dialog) { applyTheme(onThemeChanged = true) }
        applyTheme()
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    private fun applyBottomClearance() {
        val navigationBarBottom = ViewCompat.getRootWindowInsets(activity.window.decorView)
            ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        val clearance = if (heightFraction >= 1f) 0 else max(navigationBarBottom, activity.dp(MIN_BOTTOM_CLEARANCE_DP))
        panelView.setPadding(0, 0, 0, clearance)
        updateContentHeight()
    }

    fun dismiss() {
        suppressDismissCallback = true
        dialog.window?.setFlags(
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        )
        dialog.dismiss()
    }

    private fun applyTheme(onThemeChanged: Boolean = false) {
        applyStyle()
        val useLightStatusBars = !RoomTheme.isNight(activity)
        if (onThemeChanged) previousLightStatusBars = useLightStatusBars
        dialog.window?.let { window ->
            RoomTheme.applySystemBars(window)
            if (heightFraction >= 1f) {
                window.statusBarColor = ContextCompat.getColor(activity, R.color.roomkit_bg_surface)
                window.navigationBarColor = panelBackgroundColor
            } else {
                window.navigationBarColor = ContextCompat.getColor(dialog.context, R.color.roomkit_bg_surface)
            }
        }
        WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            .isAppearanceLightStatusBars = useLightStatusBars
        dialog.findViewById<View>(com.google.android.material.R.id.container)?.setBackgroundColor(
            if (heightFraction >= 1f) ContextCompat.getColor(activity, R.color.roomkit_bg_surface)
            else ContextCompat.getColor(activity, R.color.roomkit_scrim),
        )
        dialog.window?.decorView?.let(RoomTheme::applyToHierarchy)
    }

    private fun applyStyle() {
        val handle = (panelView.getChildAt(0) as FrameLayout).getChildAt(0)
        handle.background = GradientDrawable().apply {
            cornerRadius = dialog.context.dp(999).toFloat()
            setColor(ContextCompat.getColor(dialog.context, R.color.roomkit_drag_handle))
        }
        applyPanelBackground()
        applyHandleBarVisibility()
        val sheetParent = panelView.parent as? View
        sheetParent?.setBackgroundColor(Color.TRANSPARENT)
    }

    private fun applyPanelBackground() {
        val cornerRadius = if (heightFraction >= 1f) 0f else dialog.context.dp(16).toFloat()
        panelView.background = GradientDrawable().apply {
            setColor(panelBackgroundColor)
            cornerRadii = floatArrayOf(cornerRadius, cornerRadius, cornerRadius, cornerRadius, 0f, 0f, 0f, 0f)
            setStroke(dialog.context.dp(panelBorderWidth), panelBorderColor)
        }
    }

    private fun applyHandleBarVisibility() {
        handleArea.visibility = if (showsHandleBar) View.VISIBLE else View.GONE
        handleArea.layoutParams.height = if (showsHandleBar) dialog.context.dp(12) else 0
        handleArea.requestLayout()
        updateContentHeight()
    }

    private inner class PanelView(context: Context) : LinearLayout(context) {

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) hideKeyboardIfFocused()
            return super.dispatchTouchEvent(event)
        }
    }

    private fun hideKeyboardIfFocused() {
        val focus = dialog.window?.currentFocus ?: return
        val imm = dialog.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(focus.windowToken, 0)
        focus.clearFocus()
    }

    private class ClampedFrame(context: Context) : FrameLayout(context) {

        var maxHeightPx: Int = 0

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (maxHeightPx <= 0) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                return
            }
            if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            } else {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST))
            }
        }
    }

    private companion object {
        const val DEFAULT_HEIGHT_FRACTION = 0.84f
    }
}
