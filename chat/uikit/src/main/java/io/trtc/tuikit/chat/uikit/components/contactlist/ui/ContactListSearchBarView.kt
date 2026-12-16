package io.trtc.tuikit.chat.uikit.components.contactlist.ui
import android.content.Context
import android.util.AttributeSet
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.widgets.SearchBar
import io.trtc.tuikit.chat.uikit.components.widgets.SearchBarConfig

internal class ContactListSearchBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : SearchBar(context, attrs, defStyleAttr) {

    init {
        configure(
            SearchBarConfig(
                showBack = false,
                showCancel = false,
                debounceMs = 300L,
                clearIconRes = R.drawable.contact_list_ic_search_clear,
                paddingVerticalDp = 0,
                paddingBottomDp = 8,
                expandTouchTargets = false
            )
        )
    }

    fun setQuery(query: String) {
        setQuery(query, notify = true)
    }
}
