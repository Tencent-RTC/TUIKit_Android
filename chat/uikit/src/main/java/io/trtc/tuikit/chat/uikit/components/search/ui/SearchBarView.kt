package io.trtc.tuikit.chat.uikit.components.search.ui
import android.content.Context
import android.util.AttributeSet
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.widgets.SearchBar
import io.trtc.tuikit.chat.uikit.components.widgets.SearchBarConfig

class SearchBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : SearchBar(context, attrs, defStyleAttr) {

    init {
        configure(
            SearchBarConfig(
                showBack = false,
                showCancel = true,
                debounceMs = 300L,
                clearIconRes = R.drawable.search_ic_search_clear,
                paddingVerticalDp = 8,
                paddingBottomDp = 8,
                inputTextPaddingStartDp = 32,
                expandTouchTargets = true,
                onSurface = true
            )
        )
    }
}
