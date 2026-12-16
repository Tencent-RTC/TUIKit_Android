package com.trtc.uikit.livekit.player.living.more

import android.content.Context
import android.view.LayoutInflater
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.setDebounceClickListener
import com.trtc.uikit.livekit.common.theme.BottomSheetView
import com.trtc.uikit.livekit.common.theme.ScreenUtil.dip2px
import io.trtc.tuikit.atomicxcore.api.live.AtomicPlayer

internal class MorePanel(
    context: Context,
    player: AtomicPlayer,
    liveID: String,
    private val onFloating: () -> Unit,
) : BottomSheetView(context) {
    private var generation = 0
    private var bottomInset = 0
    private val qualityItem: LinearLayout
    private val qualityPanel: QualityPanel = QualityPanel(context, player, liveID)

    override val sheetHeight: Int get() = dip2px(135f) + bottomInset

    init {
        val root = LayoutInflater.from(context).inflate(R.layout.livekit_player_more_panel, contentView, true)
        qualityItem = root.findViewById(R.id.livekit_player_more_quality_item)
        qualityItem.setDebounceClickListener { openQualityPanel() }
        val floatingItem = root.findViewById<LinearLayout>(R.id.livekit_player_more_floating_item)
        floatingItem.isVisible = false
        floatingItem.setDebounceClickListener {
            val request = generation
            dismiss { if (request == generation) onFloating() }
        }
        ViewCompat.setOnApplyWindowInsetsListener(contentView) { _, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            if (bottomInset != bottom) {
                bottomInset = bottom
                updateSheetHeight(animated = false)
            }
            insets
        }
    }

    override fun onStart() {
        super.onStart()
        ViewCompat.requestApplyInsets(contentView)
    }

    override fun show() {
        generation++
        qualityPanel.refresh()
        super.show()
    }

    private fun openQualityPanel() {
        val request = generation
        dismiss { if (request == generation) qualityPanel.show() }
    }

    fun dismissAll() {
        generation++
        qualityPanel.dismiss()
        dismiss()
    }
}
