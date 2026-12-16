package com.trtc.uikit.roomkit.inroom.features.roomview

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.util.getDisplayName
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.device.NetworkQuality
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipant
import io.trtc.tuikit.atomicxcore.api.view.FillMode
import io.trtc.tuikit.atomicxcore.api.view.RoomParticipantView
import io.trtc.tuikit.atomicxcore.api.view.VideoStreamType

abstract class RoomParticipantCell(context: Context) : FrameLayout(context) {

    abstract val streamType: VideoStreamType

    private val videoContainer: FrameLayout
    private val overlayView: RoomParticipantOverlayView
    private var participant: RoomParticipant? = null
    private var volume = 0
    private var networkQuality: NetworkQuality? = null
    protected var isLocal = false
    private var renderer: RoomParticipantView? = null
    private var rendererUserID: String? = null
    private var isRendererActive = false
    private var isPlaying = false

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_room_participant_item, this, true)
        videoContainer = findViewById(R.id.tile_video)
        overlayView = findViewById(R.id.participant_overlay)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val cornerRadiusPx = RoomParticipantLayout.CORNER_RADIUS_DP * resources.displayMetrics.density
                outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
            }
        }
    }

    abstract fun hasVideoStream(participant: RoomParticipant): Boolean

    abstract fun configureRenderer(renderer: RoomParticipantView)

    fun bind(
        participant: RoomParticipant,
        localParticipantID: String?,
        volume: Int,
        networkQuality: NetworkQuality? = null,
    ) {
        val nextIsLocal = participant.userID == localParticipantID
        val nextVolume = if (participant.microphoneStatus == DeviceStatus.ON) volume else 0
        val networkChanged = this.networkQuality != networkQuality
        val old = this.participant
        if (old != null &&
            old.userID == participant.userID &&
            !networkChanged &&
            old.getDisplayName() == participant.getDisplayName() &&
            old.avatarURL == participant.avatarURL &&
            old.role == participant.role &&
            old.microphoneStatus == participant.microphoneStatus &&
            old.cameraStatus == participant.cameraStatus &&
            old.screenShareStatus == participant.screenShareStatus &&
            isLocal == nextIsLocal
        ) {
            this.participant = participant
            if (this.volume != nextVolume) {
                this.volume = nextVolume
                overlayView.updateVolume(nextVolume, participant.microphoneStatus == DeviceStatus.ON)
            }
            return
        }

        val identityChanged = old?.userID != participant.userID || isLocal != nextIsLocal
        val hadVideo = old?.let(::hasVideoStream) ?: false

        this.participant = participant
        isLocal = nextIsLocal
        this.volume = nextVolume
        this.networkQuality = networkQuality

        val hasVideo = hasVideoStream(participant)
        overlayView.bind(participant, streamType, isLocal, volume, hasVideo, networkQuality)
        applyTheme()
        if (identityChanged || hadVideo != hasVideo) {
            updatePlayback()
        }
    }

    fun setPlaying(value: Boolean) {
        if (isPlaying == value) return
        isPlaying = value
        updatePlayback()
    }

    fun release() {
        isPlaying = false
        renderer?.setActive(false)
        isRendererActive = false
        videoContainer.visibility = GONE
        participant = null
        isLocal = false
        volume = 0
        networkQuality = null
        overlayView.reset()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        updatePlayback()
    }

    override fun onDetachedFromWindow() {
        isRendererActive = false
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updatePlayback()
    }

    fun onLaidOut() {
        val videoView = renderer
        val containerWidth = videoContainer.width
        val containerHeight = videoContainer.height
        if (videoView != null && containerWidth > 0 && containerHeight > 0 &&
            (videoView.width != containerWidth || videoView.height != containerHeight)
        ) {
            videoView.measure(
                MeasureSpec.makeMeasureSpec(containerWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(containerHeight, MeasureSpec.EXACTLY),
            )
            videoView.layout(0, 0, containerWidth, containerHeight)
        }
        updatePlayback()
    }

    private fun updatePlayback() {
        val currentParticipant = participant
        if (currentParticipant == null || width <= 0 || height <= 0 || !hasVideoStream(currentParticipant)) {
            renderer?.setActive(false)
            isRendererActive = false
            videoContainer.visibility = GONE
            return
        }
        if (renderer != null && rendererUserID != currentParticipant.userID) {
            renderer?.let { videoView ->
                videoView.setActive(false)
                videoContainer.removeView(videoView)
            }
            renderer = null
            rendererUserID = null
            isRendererActive = false
        }
        if (renderer == null) createRenderer(currentParticipant)
        videoContainer.visibility = VISIBLE
        updateRendererActive()
    }

    private fun createRenderer(participant: RoomParticipant) {
        val videoView = RoomParticipantView(context)
        renderer = videoView
        rendererUserID = participant.userID
        videoView.setActive(false)
        videoContainer.addView(videoView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        configureRenderer(videoView)
        videoView.init(streamType, participant)
    }

    private fun updateRendererActive() {
        val videoView = renderer ?: return
        val isReady = videoView.isAttachedToWindow && videoView.width > 0 && videoView.height > 0
        val shouldBeActive = isPlaying && isReady
        if (isRendererActive == shouldBeActive) return
        isRendererActive = shouldBeActive
        videoView.setActive(shouldBeActive)
    }

    private fun applyTheme() {
        background = GradientDrawable().apply {
            cornerRadius = RoomParticipantLayout.CORNER_RADIUS_DP * resources.displayMetrics.density
            setColor(ContextCompat.getColor(context, R.color.roomkit_bg_video))
        }
        val videoBackground = if (streamType == VideoStreamType.SCREEN) {
            ContextCompat.getColor(context, R.color.roomkit_bg_camera)
        } else {
            Color.TRANSPARENT
        }
        videoContainer.setBackgroundColor(videoBackground)
    }
}

class RoomParticipantCameraCell(context: Context) : RoomParticipantCell(context) {

    override val streamType: VideoStreamType = VideoStreamType.CAMERA

    override fun hasVideoStream(participant: RoomParticipant): Boolean =
        participant.cameraStatus == DeviceStatus.ON

    override fun configureRenderer(renderer: RoomParticipantView) {
        renderer.setFillMode(FillMode.FILL)
    }
}

class RoomParticipantScreenShareCell(context: Context) : RoomParticipantCell(context) {

    override val streamType: VideoStreamType = VideoStreamType.SCREEN

    override fun hasVideoStream(participant: RoomParticipant): Boolean =
        !isLocal && participant.screenShareStatus == DeviceStatus.ON

    override fun configureRenderer(renderer: RoomParticipantView) {
        renderer.setFillMode(FillMode.FIT)
    }
}

internal class RoomParticipantAdapter(
    private val configureCell: (RoomParticipantCell, Int) -> Unit,
    private val onCellAttached: () -> Unit,
) : ListAdapter<RoomParticipantItem, RoomParticipantHolder>(RoomParticipantItemCallback) {

    private val stableIDs = mutableMapOf<String, Long>()
    private var nextStableID = 0L

    init {
        setHasStableIds(true)
    }

    fun submit(
        participants: List<RoomParticipant>,
        screen: RoomParticipant?,
        localParticipantID: String?,
        onCommitted: () -> Unit,
    ) {
        val screenItem = screen?.let {
            RoomParticipantItem("screen:${it.userID}", it, it.userID == localParticipantID, isScreen = true)
        }
        val participantItems = participants.map {
            RoomParticipantItem("participant:${it.userID}", it, it.userID == localParticipantID, isScreen = false)
        }
        submitList(listOfNotNull(screenItem) + participantItems, onCommitted)
    }

    fun participantAt(position: Int): RoomParticipant? = currentList.getOrNull(position)?.participant

    override fun getItemId(position: Int): Long =
        stableIDs.getOrPut(getItem(position).key) { ++nextStableID }

    override fun getItemViewType(position: Int): Int =
        if (getItem(position).isScreen) VIEW_TYPE_SCREEN else VIEW_TYPE_CAMERA

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RoomParticipantHolder {
        val cell = if (viewType == VIEW_TYPE_SCREEN) {
            RoomParticipantScreenShareCell(parent.context)
        } else {
            RoomParticipantCameraCell(parent.context)
        }
        cell.layoutParams = RecyclerView.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        return RoomParticipantHolder(cell)
    }

    override fun onBindViewHolder(holder: RoomParticipantHolder, position: Int) {
        configureCell(holder.cell, position)
    }

    override fun onViewAttachedToWindow(holder: RoomParticipantHolder) {
        super.onViewAttachedToWindow(holder)
        val position = holder.absoluteAdapterPosition
        if (position != RecyclerView.NO_POSITION) configureCell(holder.cell, position)
        onCellAttached()
    }

    override fun onViewRecycled(holder: RoomParticipantHolder) {
        holder.cell.release()
        super.onViewRecycled(holder)
    }

    companion object {
        private const val VIEW_TYPE_SCREEN = 1
        private const val VIEW_TYPE_CAMERA = 2
    }
}

internal class RoomParticipantHolder(val cell: RoomParticipantCell) : RecyclerView.ViewHolder(cell)

internal class RoomParticipantItem(
    val key: String,
    val participant: RoomParticipant,
    val isLocal: Boolean,
    val isScreen: Boolean,
)

private object RoomParticipantItemCallback : DiffUtil.ItemCallback<RoomParticipantItem>() {

    override fun areItemsTheSame(oldItem: RoomParticipantItem, newItem: RoomParticipantItem): Boolean =
        oldItem.key == newItem.key

    override fun areContentsTheSame(oldItem: RoomParticipantItem, newItem: RoomParticipantItem): Boolean =
        oldItem.isLocal == newItem.isLocal &&
            oldItem.isScreen == newItem.isScreen &&
            oldItem.participant.getDisplayName() == newItem.participant.getDisplayName() &&
            oldItem.participant.avatarURL == newItem.participant.avatarURL &&
            oldItem.participant.role == newItem.participant.role &&
            oldItem.participant.microphoneStatus == newItem.participant.microphoneStatus &&
            oldItem.participant.cameraStatus == newItem.participant.cameraStatus &&
            oldItem.participant.screenShareStatus == newItem.participant.screenShareStatus
}
