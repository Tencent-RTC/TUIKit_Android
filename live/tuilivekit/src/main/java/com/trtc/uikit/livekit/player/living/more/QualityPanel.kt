package com.trtc.uikit.livekit.player.living.more

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.log.LiveKitLog
import com.trtc.uikit.livekit.common.setDebounceClickListener
import com.trtc.uikit.livekit.common.theme.BottomSheetView
import com.trtc.uikit.livekit.common.theme.ScreenUtil.dip2px
import com.trtc.uikit.livekit.common.theme.popover.AtomicPopover
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.live.AtomicPlayer
import io.trtc.tuikit.atomicxcore.api.live.VideoStream

internal class QualityPanel(
    context: Context,
    private val player: AtomicPlayer,
    private val liveID: String,
    private val landscape: Boolean = false,
) : BottomSheetView(context) {
    private var bottomInset = 0
    private val listTop = if (landscape) dip2px(60f) else dip2px(64f)
    private val rowHeight = dip2px(48f)
    private val rowGap = dip2px(10f)
    private val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private var qualities: List<String> = emptyList()
    private var currentQuality: String? = null

    override val dimsBackground: Boolean get() = !landscape

    override val sheetHeight: Int
        get() = if (landscape) ViewGroup.LayoutParams.MATCH_PARENT
        else listTop + qualities.size * (rowHeight + rowGap) + dip2px(8f) + bottomInset

    init {
        sheetTitle = context.getString(R.string.livekit_player_more_quality)
        contentView.addView(
            list,
            FrameLayout.LayoutParams(
                if (landscape) dip2px(214f) else ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = listTop
                if (landscape) leftMargin = dip2px(18f)
            },
        )
        if (landscape) setPanelHeight(AtomicPopover.PanelHeight.Ratio(1f))
        ViewCompat.setOnApplyWindowInsetsListener(contentView) { _, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            if (bottomInset != bottom) {
                bottomInset = bottom
                updateSheetHeight(animated = false)
            }
            insets
        }
    }

    fun refresh() {
        qualities = fetchQualities(player)
        currentQuality = QualitySelection.resolve(player, liveID, qualities)
    }

    override fun show() {
        buildRows()
        super.show()
    }

    private fun buildRows() {
        list.removeAllViews()
        val inflater = LayoutInflater.from(context)
        qualities.forEach { quality -> list.addView(createRow(inflater, list, quality)) }
    }

    private fun createRow(inflater: LayoutInflater, parent: ViewGroup, quality: String): LinearLayout {
        val row = inflater.inflate(R.layout.livekit_player_more_quality_item, parent, false) as LinearLayout
        val isSelected = quality == currentQuality
        row.isSelected = isSelected
        val label = row.findViewById<TextView>(R.id.livekit_player_more_quality_item_label)
        label.text = qualityDisplayName(context, quality)
        label.setTextColor(if (isSelected) COLOR_SELECTED else COLOR_NORMAL)
        label.typeface = if (isSelected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        row.setDebounceClickListener { dismiss { handleSelect(quality) } }
        return row
    }

    private fun handleSelect(quality: String) {
        QualitySelection.select(player, liveID, quality)
        currentQuality = quality
        switchStream(player, liveID, quality)
    }

    override fun onStart() {
        super.onStart()
        ViewCompat.requestApplyInsets(contentView)
        if (landscape) {
            window?.setGravity(Gravity.END)
            window?.setLayout(dip2px(250f), ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }

    companion object {
        private val COLOR_SELECTED = Color.WHITE
        private val COLOR_NORMAL = Color.parseColor("#BFFFFFFF")
        private val logger = LiveKitLog.getComponentLogger("QualityPanel")

        private fun fetchQualities(player: AtomicPlayer): List<String> =
            runCatching { parseStreamQualities(player.getStreamList()) }.getOrElse {
                logger.error("getStreamList failed: ${it.message}")
                emptyList()
            }

        private fun parseStreamQualities(streams: List<VideoStream>): List<String> =
            streams.mapNotNull { it.quality.takeIf { quality -> quality.isNotBlank() } }.distinct()
                .sortedByDescending { quality -> quality.filter { it.isDigit() }.toIntOrNull() ?: 0 }

        private fun switchStream(player: AtomicPlayer, liveID: String, quality: String) {
            if (liveID.isEmpty()) return
            logger.info("switchStream, roomId:$liveID, quality:$quality")
            player.switchStream(
                "livekit://liveid=$liveID?quality=$quality",
                object : CompletionHandler {
                    override fun onSuccess() {
                        logger.info("switchStream succeeded, roomId:$liveID, quality:$quality")
                    }

                    override fun onFailure(code: Int, desc: String) {
                        logger.error("switchStream failed, code:$code, desc:$desc, quality:$quality")
                    }
                },
            )
        }
    }
}

private object QualitySelection {
    private var activeKey: String? = null
    private var currentQuality: String? = null

    private fun key(player: AtomicPlayer, liveID: String): String = "${System.identityHashCode(player)}:$liveID"

    fun resolve(player: AtomicPlayer, liveID: String, qualities: List<String>): String? {
        val key = key(player, liveID)
        if (activeKey != key) {
            activeKey = key
            currentQuality = null
        }
        if (currentQuality == null || currentQuality !in qualities) {
            currentQuality = qualities.firstOrNull()
        }
        return currentQuality
    }

    fun select(player: AtomicPlayer, liveID: String, quality: String) {
        activeKey = key(player, liveID)
        currentQuality = quality
    }
}

internal fun qualityDisplayName(context: Context, quality: String): String {
    val value = quality.filter { it.isDigit() }.toIntOrNull() ?: 0
    val resId = when {
        value >= 1080 -> R.string.livekit_player_more_quality_fhd
        value >= 720 -> R.string.livekit_player_more_quality_hd
        else -> R.string.livekit_player_more_quality_sd
    }
    return context.getString(resId)
}
