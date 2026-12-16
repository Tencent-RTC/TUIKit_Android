package io.trtc.tuikit.chat.uikit.components.widgets
import android.R
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.trtc.tuikit.chat.uikit.components.common.expandTouchTarget
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.config.AppBuilderConfig
import io.trtc.tuikit.chat.uikit.components.config.GlobalAvatarShape

/**
 * 头像选择弹窗。
 *
 * @param defaultOption 非空时网格第一格显示「默认头像」（文字头像），选中时回调
 *   index = [DEFAULT_OPTION_INDEX]、url = 空字符串，调用方据此清空头像。
 * @param selectedUrl 当前选中的头像 url，用于在网格中显示选中态；为空且 [defaultOption]
 *   非空时表示当前为默认头像。两者都不传时不显示选中态（与原行为一致）。
 */
class AvatarPickerDialog(
    private val context: Context,
    private val title: String,
    private val imageUrls: List<String>,
    private val columnCount: Int = 4,
    private val defaultOption: DefaultOption? = null,
    private val selectedUrl: String? = null,
    private val onImageSelected: (index: Int, url: String) -> Unit
) {

    /** 默认头像选项：[name] 用于生成文字头像（与调用方兜底文字头像一致）。 */
    data class DefaultOption(val name: String)

    companion object {
        /** 选中「默认头像」时回调的 index，此时 url 为空字符串。 */
        const val DEFAULT_OPTION_INDEX = -1
        private const val SELECTED_RING_PADDING_DP = 3f
        private const val SELECTED_RING_STROKE_DP = 2f
    }

    private val dialog: Dialog = Dialog(context, R.style.Theme_Translucent_NoTitleBar)
    private val density = context.resources.displayMetrics.density

    fun show() {
        val colors = ChatThemeStore.shared(context).themeState.value.colors

        val rootView = buildRootView(colors)
        dialog.setContentView(rootView)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setGravity(Gravity.BOTTOM)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
    }

    fun dismiss() {
        if (dialog.isShowing) {
            dialog.dismiss()
        }
    }

    private fun buildRootView(colors: ChatColorTokens): View {
        val overlay = FrameLayout(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
            setBackgroundColor(0x66000000)
            setOnClickListener { dismiss() }
        }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
            val bg = GradientDrawable().apply {
                cornerRadii = floatArrayOf(
                    dp(16f), dp(16f),
                    dp(16f), dp(16f),
                    0f, 0f,
                    0f, 0f
                )
                setColor(colors.bgColorOperate)
            }
            background = bg
            isClickable = true
            isFocusable = true
        }

        panel.addView(
            buildHeader(colors),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        panel.addView(
            buildGridList(colors),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val panelParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (context.resources.displayMetrics.heightPixels * 0.6f).toInt()
        ).apply {
            gravity = Gravity.BOTTOM
        }
        overlay.addView(panel, panelParams)
        return overlay
    }

    private fun buildHeader(colors: ChatColorTokens): View {
        val header = FrameLayout(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
            val padH = dp(16f).toInt()
            val padV = dp(14f).toInt()
            setPadding(padH, padV, padH, padV)
        }

        val titleView = TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(colors.textColorPrimary)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        header.addView(
            titleView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        val closeView = TextView(context).apply {
            text = "✕"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(colors.textColorSecondary)
            gravity = Gravity.CENTER
            val pad = dp(4f).toInt()
            setPadding(pad, pad, pad, pad)
            setOnClickListener { dismiss() }
        }
        header.addView(
            closeView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL or Gravity.END
            )
        )
        closeView.expandTouchTarget()

        return header
    }

    private fun buildGridList(colors: ChatColorTokens): View {
        val recyclerView = RecyclerView(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
            layoutManager = GridLayoutManager(context, columnCount)
            adapter = AvatarAdapter(
                urls = imageUrls,
                defaultOption = defaultOption,
                selectedUrl = selectedUrl,
                selectedColor = colors.buttonColorPrimaryDefault
            ) { index, url ->
                onImageSelected(index, url)
                dismiss()
            }
            val pad = dp(12f).toInt()
            setPadding(pad, pad, pad, pad)
            clipToPadding = false
            setBackgroundColor(colors.bgColorOperate)
        }
        return recyclerView
    }

    private fun dp(value: Float): Float = value * density

    private class AvatarAdapter(
        private val urls: List<String>,
        private val defaultOption: DefaultOption?,
        private val selectedUrl: String?,
        private val selectedColor: Int,
        private val onClick: (Int, String) -> Unit
    ) : RecyclerView.Adapter<AvatarAdapter.AvatarViewHolder>() {

        private val hasDefault = defaultOption != null

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AvatarViewHolder {
            val container = FrameLayout(parent.context).apply {
                layoutDirection = View.LAYOUT_DIRECTION_LOCALE
                val density = resources.displayMetrics.density
                val pad = (8f * density).toInt()
                setPadding(pad, pad, pad, pad)
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            val density = parent.resources.displayMetrics.density
            val ringPad = (SELECTED_RING_PADDING_DP * density).toInt()
            // 选中态描边：头像外 3dp 的绿色环，形状跟随全局头像形状
            val ring = FrameLayout(parent.context).apply {
                setPadding(ringPad, ringPad, ringPad, ringPad)
            }
            val avatar = Avatar(parent.context).apply {
                setSize(Avatar.AvatarSize.XL)
            }
            ring.addView(
                avatar,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            container.addView(
                ring,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )
            return AvatarViewHolder(container, ring, avatar)
        }

        override fun onBindViewHolder(holder: AvatarViewHolder, position: Int) {
            val option = defaultOption
            val isSelected: Boolean
            if (option != null && position == 0) {
                holder.avatar.setContent(Avatar.AvatarContent.Text(option.name))
                isSelected = selectedUrl.isNullOrEmpty()
                holder.itemView.setOnClickListener { onClick(DEFAULT_OPTION_INDEX, "") }
            } else {
                val index = if (hasDefault) position - 1 else position
                val url = urls[index]
                holder.avatar.setContent(
                    Avatar.AvatarContent.Image(url = url, fallbackName = "")
                )
                isSelected = !selectedUrl.isNullOrEmpty() && selectedUrl == url
                holder.itemView.setOnClickListener { onClick(index, url) }
            }
            holder.ring.foreground = if (isSelected) createSelectedRing(holder.ring) else null
        }

        override fun getItemCount(): Int = urls.size + if (hasDefault) 1 else 0

        private fun createSelectedRing(view: View): GradientDrawable {
            val density = view.resources.displayMetrics.density
            return GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                setStroke((SELECTED_RING_STROKE_DP * density).toInt(), selectedColor)
                if (AppBuilderConfig.avatarShape == GlobalAvatarShape.CIRCULAR) {
                    shape = GradientDrawable.OVAL
                } else {
                    cornerRadius = (Avatar.AvatarSize.XL.borderRadiusDp + SELECTED_RING_PADDING_DP) * density
                }
            }
        }

        class AvatarViewHolder(
            itemView: View,
            val ring: FrameLayout,
            val avatar: Avatar
        ) : RecyclerView.ViewHolder(itemView)
    }
}