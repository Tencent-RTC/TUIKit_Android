package io.trtc.tuikit.chat.uikit.components.common

import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens

internal object WindowThemeUtil {

    // 状态栏默认与 DialogNavBar 同色（bgColorTopBar），避免顶部与导航栏出现色差
    fun applyDialogSystemBarStyle(
        window: Window,
        colors: ChatColorTokens,
        backgroundColor: Int = colors.bgColorOperate,
        statusBarColor: Int = colors.bgColorTopBar
    ) {
        window.setBackgroundDrawable(ColorDrawable(backgroundColor))
        window.statusBarColor = statusBarColor
        window.navigationBarColor = backgroundColor

        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = isLightColor(statusBarColor)
        controller.isAppearanceLightNavigationBars = isLightColor(backgroundColor)
    }

    /**
     * 让标题栏背景延伸到状态栏区域，替代根布局上的 fitsSystemWindows。
     *
     * targetSdk 35 在 Android 15+ 上全屏对话框也强制 edge-to-edge：window.statusBarColor 失效，
     * fitsSystemWindows 根布局的顶部 padding 会露出页面底色（与标题栏 bgColorTopBar 不一致）。
     * 这里把状态栏高度加到标题栏（paddingTop 与固定高度同步增加），根布局只吸收左/右/下 inset
     * （与原 fitsSystemWindows 同口径，含输入法）。旧系统由 DecorView 消费状态栏 inset（top = 0），
     * 状态栏仍由 [applyDialogSystemBarStyle] 的 statusBarColor 着色，行为不变。
     *
     * @param header 标题栏；为空时取 [root] 的第一个子 View。
     */
    @Suppress("DEPRECATION")
    fun extendHeaderUnderStatusBar(root: ViewGroup, header: View? = null) {
        root.fitsSystemWindows = false
        var baseHeight: Int? = null
        var basePaddingTop = 0
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemWindow = insets.systemWindowInsets
            view.updatePadding(
                left = systemWindow.left,
                top = 0,
                right = systemWindow.right,
                bottom = systemWindow.bottom
            )
            val target = header ?: root.getChildAt(0)
            if (target != null) {
                val lp = target.layoutParams
                val fixedHeight = baseHeight ?: (lp?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT).also {
                    baseHeight = it
                    basePaddingTop = target.paddingTop
                }
                target.updatePadding(top = basePaddingTop + systemWindow.top)
                if (lp != null && fixedHeight > 0 && lp.height != fixedHeight + systemWindow.top) {
                    lp.height = fixedHeight + systemWindow.top
                    target.layoutParams = lp
                }
            }
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun isLightColor(color: Int): Boolean {
        val red = (color shr 16) and 0xFF
        val green = (color shr 8) and 0xFF
        val blue = color and 0xFF
        val luminance = (0.299 * red + 0.587 * green + 0.114 * blue) / 255
        return luminance > 0.5
    }
}
