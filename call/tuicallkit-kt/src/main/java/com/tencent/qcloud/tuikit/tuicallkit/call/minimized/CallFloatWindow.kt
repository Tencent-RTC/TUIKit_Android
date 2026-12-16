package com.tencent.qcloud.tuikit.tuicallkit.call.minimized

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.PathInterpolator
import com.tencent.qcloud.tuikit.tuicallkit.R
import com.tencent.qcloud.tuikit.tuicallkit.call.CallWindow
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitContext
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitLogger
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitPermissionDialog
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitPermissionKind
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitToast
import com.tencent.qcloud.tuikit.tuicallkit.common.dp

internal object CallFloatWindow {

    private val logger = CallKitLogger.getLogger("CallFloatWindow")

    private const val WINDOW_MARGIN_DP = 16
    private const val WINDOW_TOP_DP = 112
    private const val SNAP_DURATION_MS = 260L

    private var floatView: CallFloatView? = null
    private var windowManager: WindowManager? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var snapAnimator: ValueAnimator? = null
    private var permissionPromptShowing = false

    val isShowing: Boolean
        get() = floatView != null

    fun ensurePermission(): Boolean {
        val context = CallKitContext.requireContext()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)) {
            return true
        }
        if (permissionPromptShowing) {
            if (!CallKitPermissionDialog.isShowing) {
                CallKitToast.show(context.getString(R.string.tuicallkit_call_float_permission_denied))
            }
            return false
        }
        logger.info("ensurePermission: overlay permission missing, show confirmation")
        permissionPromptShowing = true
        CallKitPermissionDialog.show(CallKitPermissionKind.OVERLAY) { confirmed ->
            permissionPromptShowing = false
            if (!confirmed) {
                CallKitToast.show(context.getString(R.string.tuicallkit_call_float_permission_denied))
            }
        }
        return false
    }

    fun show(avatars: Map<String, String>): Boolean {
        if (floatView != null) {
            return false
        }
        val context = CallKitContext.requireContext()
        if (!ensurePermission()) {
            return false
        }
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        val width = CallFloatView.WIDTH_DP.dp(context)
        val height = CallFloatView.HEIGHT_DP.dp(context)
        val margin = WINDOW_MARGIN_DP.dp(context)
        val screen = realScreenSize(manager)

        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            width,
            height,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screen.x - width - margin).coerceAtLeast(0)
            y = WINDOW_TOP_DP.dp(context).coerceIn(0, (screen.y - height).coerceAtLeast(0))
        }

        val view = try {
            CallFloatView(context, avatars)
        } catch (e: Exception) {
            logger.error("show: create float view failed: ${e.javaClass.simpleName}")
            return false
        }
        view.onTap = { returnToCall() }
        view.onDragStart = { cancelSnap() }
        view.onDrag = { dx, dy -> updatePosition(dx, dy) }
        view.onDragEnd = { snapToEdge() }

        return try {
            manager.addView(view, params)
            floatView = view
            windowManager = manager
            windowParams = params
            logger.info("show")
            true
        } catch (e: Exception) {
            logger.error("show: addView failed: ${e.javaClass.simpleName}")
            runCatching { manager.removeViewImmediate(view) }
            false
        }
    }

    fun dismiss() {
        cancelSnap()
        val view = floatView ?: return
        runCatching { windowManager?.removeViewImmediate(view) }
        floatView = null
        windowManager = null
        windowParams = null
        logger.info("dismiss")
    }

    private fun returnToCall() {
        CallWindow.returnFromFloat()
    }

    @Suppress("DEPRECATION")
    private fun realScreenSize(manager: WindowManager): Point {
        val metrics = DisplayMetrics()
        manager.defaultDisplay.getRealMetrics(metrics)
        return Point(metrics.widthPixels, metrics.heightPixels)
    }

    private fun cancelSnap() {
        snapAnimator?.cancel()
        snapAnimator = null
    }

    private fun snapToEdge() {
        cancelSnap()
        val view = floatView ?: return
        val params = windowParams ?: return
        val manager = windowManager ?: return
        val screen = realScreenSize(manager)
        val margin = WINDOW_MARGIN_DP.dp(view.context)
        val maxX = (screen.x - params.width).coerceAtLeast(0)
        val maxY = (screen.y - params.height).coerceAtLeast(0)
        val preferredX = if (params.x + params.width / 2 < screen.x / 2) margin else screen.x - params.width - margin
        val startX = params.x
        val targetX = preferredX.coerceIn(0, maxX)
        params.y = params.y.coerceIn(0, maxY)
        if (startX == targetX) {
            runCatching { manager.updateViewLayout(view, params) }
            return
        }
        snapAnimator = ValueAnimator.ofInt(startX, targetX).apply {
            duration = SNAP_DURATION_MS
            interpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
            addUpdateListener { animator ->
                if (floatView !== view) return@addUpdateListener
                params.x = animator.animatedValue as Int
                runCatching { manager.updateViewLayout(view, params) }
            }
            start()
        }
    }

    private fun updatePosition(dx: Int, dy: Int) {
        val view = floatView ?: return
        val params = windowParams ?: return
        val manager = windowManager ?: return
        val screen = realScreenSize(manager)
        val maxX = (screen.x - params.width).coerceAtLeast(0)
        val maxY = (screen.y - params.height).coerceAtLeast(0)
        params.x = (params.x + dx).coerceIn(0, maxX)
        params.y = (params.y + dy).coerceIn(0, maxY)
        runCatching { manager.updateViewLayout(view, params) }
    }
}
