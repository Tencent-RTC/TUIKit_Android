package io.trtc.tuikit.chat.uikit.components.messagelist.ui.layout
import android.content.Context
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

internal class MessageListLayoutManager(context: Context) : LinearLayoutManager(context) {

    init {
        reverseLayout = true
    }

    override fun onLayoutChildren(recycler: RecyclerView.Recycler?, state: RecyclerView.State?) {
        super.onLayoutChildren(recycler, state)
        if (state?.isPreLayout == true) {
            return
        }
        val offset = computeUnderflowTopOffset() ?: return
        if (offset != 0) {
            offsetChildrenVertical(offset)
        }
    }
}

internal fun LinearLayoutManager.computeUnderflowTopOffset(): Int? {
    if (itemCount <= 0 || childCount <= 0) {
        return null
    }
    if (findFirstVisibleItemPosition() != 0 || findLastVisibleItemPosition() != itemCount - 1) {
        return null
    }

    var contentTop = Int.MAX_VALUE
    var contentBottom = Int.MIN_VALUE
    for (index in 0 until childCount) {
        val child = getChildAt(index) ?: continue
        contentTop = minOf(contentTop, getDecoratedTop(child))
        contentBottom = maxOf(contentBottom, getDecoratedBottom(child))
    }

    val viewportContentHeight = height - paddingTop - paddingBottom
    val contentHeight = contentBottom - contentTop
    if (viewportContentHeight <= 0 || contentHeight <= 0 || contentHeight >= viewportContentHeight) {
        return null
    }
    return paddingTop - contentTop
}
