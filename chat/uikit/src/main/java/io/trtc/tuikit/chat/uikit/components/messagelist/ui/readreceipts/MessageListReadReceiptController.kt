package io.trtc.tuikit.chat.uikit.components.messagelist.ui.readreceipts

import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.trtc.tuikit.atomicxcore.api.message.MessageInfo
import io.trtc.tuikit.chat.uikit.components.messagelist.adapter.MessageListAdapter
import io.trtc.tuikit.chat.uikit.components.messagelist.viewmodel.MessageListViewModel

internal class MessageListReadReceiptController(
    private val recyclerView: RecyclerView
) {
    private var viewModel: MessageListViewModel? = null
    private var isHostActive: Boolean = false
    private var lastFirstVisiblePosition = RecyclerView.NO_POSITION
    private var lastLastVisiblePosition = RecyclerView.NO_POSITION

    private val syncVisibleMessagesRunnable = Runnable {
        resetScrollWindowCache()
        syncVisibleMessages()
    }

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            syncVisibleMessagesOnScroll()
        }
    }

    fun bind(
        viewModel: MessageListViewModel,
        isHostActive: Boolean
    ) {
        unbind()
        this.viewModel = viewModel
        this.isHostActive = isHostActive
        recyclerView.addOnScrollListener(scrollListener)
        if (isHostActive) {
            postSyncVisibleMessages()
        }
    }

    fun unbind() {
        recyclerView.removeCallbacks(syncVisibleMessagesRunnable)
        recyclerView.removeOnScrollListener(scrollListener)
        viewModel = null
        isHostActive = false
        resetScrollWindowCache()
    }

    fun setHostActive(active: Boolean) {
        if (isHostActive == active) {
            return
        }
        isHostActive = active
        resetScrollWindowCache()
        if (!active) {
            recyclerView.removeCallbacks(syncVisibleMessagesRunnable)
        } else {
            postSyncVisibleMessages()
        }
    }

    fun postSyncVisibleMessages() {
        if (!isHostActive || viewModel == null) {
            return
        }
        recyclerView.removeCallbacks(syncVisibleMessagesRunnable)
        recyclerView.post(syncVisibleMessagesRunnable)
    }

    private fun syncVisibleMessagesOnScroll() {
        if (!isHostActive) {
            return
        }
        val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return
        val firstVisibleItem = layoutManager.findFirstVisibleItemPosition()
        val lastVisibleItem = layoutManager.findLastVisibleItemPosition()
        if (firstVisibleItem == RecyclerView.NO_POSITION || lastVisibleItem == RecyclerView.NO_POSITION) {
            return
        }
        if (firstVisibleItem == lastFirstVisiblePosition && lastVisibleItem == lastLastVisiblePosition) {
            return
        }
        lastFirstVisiblePosition = firstVisibleItem
        lastLastVisiblePosition = lastVisibleItem
        dispatchVisibleMessages(firstVisibleItem, lastVisibleItem)
    }

    private fun syncVisibleMessages() {
        if (!isHostActive) {
            return
        }
        val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return
        val firstVisibleItem = layoutManager.findFirstVisibleItemPosition()
        val lastVisibleItem = layoutManager.findLastVisibleItemPosition()
        if (firstVisibleItem == RecyclerView.NO_POSITION || lastVisibleItem == RecyclerView.NO_POSITION) {
            return
        }
        lastFirstVisiblePosition = firstVisibleItem
        lastLastVisiblePosition = lastVisibleItem
        dispatchVisibleMessages(firstVisibleItem, lastVisibleItem)
    }

    private fun dispatchVisibleMessages(firstVisibleItem: Int, lastVisibleItem: Int) {
        val currentViewModel = viewModel ?: return
        val currentList = (recyclerView.adapter as? MessageListAdapter)?.currentList ?: return
        val visibleMessages = ArrayList<MessageInfo>(lastVisibleItem - firstVisibleItem + 1)
        for (index in firstVisibleItem..lastVisibleItem) {
            val message = currentList.getOrNull(index) ?: continue
            visibleMessages.add(message)
        }
        if (visibleMessages.isEmpty()) {
            return
        }

        currentViewModel.sendReadReceipts(visibleMessages)
        currentViewModel.markVisibleCallMessagesRead(visibleMessages)
    }

    private fun resetScrollWindowCache() {
        lastFirstVisiblePosition = RecyclerView.NO_POSITION
        lastLastVisiblePosition = RecyclerView.NO_POSITION
    }
}
