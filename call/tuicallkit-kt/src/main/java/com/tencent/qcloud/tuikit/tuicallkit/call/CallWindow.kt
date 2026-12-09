package com.tencent.qcloud.tuikit.tuicallkit.call

import android.app.Activity
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.tencent.qcloud.tuikit.tuicallkit.call.callview.CallActivity
import com.tencent.qcloud.tuikit.tuicallkit.call.incoming.IncomingBannerView
import com.tencent.qcloud.tuikit.tuicallkit.call.minimized.CallFloatWindow
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitContext
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitLogger
import com.tencent.qcloud.tuikit.tuicallkit.common.dp
import io.trtc.tuikit.atomicxcore.api.call.CallParticipantStatus
import io.trtc.tuikit.atomicxcore.api.call.CallStore
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

internal object CallWindow {

    private val logger = CallKitLogger.getLogger("CallWindow")

    private const val BANNER_HEIGHT_DP = 72
    private const val BANNER_TOP_MARGIN_DP = 8
    private const val BANNER_SIDE_MARGIN_DP = 12
    private const val BANNER_SLIDE_DISTANCE_DP = 120
    private const val BANNER_EXIT_DURATION_MS = 250L
    private const val BANNER_EXIT_FALLBACK_MS = 350L

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val handler = Handler(Looper.getMainLooper())

    private var callActivity: WeakReference<CallActivity>? = null
    private var bannerView: IncomingBannerView? = null
    private var bannerStateJob: Job? = null
    private var bannerObserverRegistered = false

    private var floatPending = false
    private var floatAvatars: Map<String, String> = emptyMap()
    private var handedOverCamera = false
    private var handedOverMicrophone = false
    private var returnedFromFloat = false

    val isShowing: Boolean
        get() = callActivity?.get() != null || floatPending || CallFloatWindow.isShowing

    val isBannerShowing: Boolean
        get() = bannerView != null

    fun showFullScreen() {
        if (isShowing) {
            return
        }
        val context = CallKitContext.requireContext()
        val intent = Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun dismiss() {
        dismissFloat()
        callActivity?.get()?.finish()
    }

    fun minimize(activity: CallActivity, avatars: Map<String, String>): Boolean {
        if (!CallKitConfig.shared.enableFloatWindow || floatPending || CallFloatWindow.isShowing) {
            return false
        }
        if (!CallFloatWindow.ensurePermission()) {
            return false
        }
        floatPending = true
        floatAvatars = avatars
        activity.finish()
        return true
    }

    fun onActivityDestroyed(didOpenCamera: Boolean, didOpenMicrophone: Boolean): Boolean {
        if (!floatPending) {
            return false
        }
        handedOverCamera = didOpenCamera
        handedOverMicrophone = didOpenMicrophone
        handler.post { presentFloat() }
        return true
    }

    private fun presentFloat() {
        if (!floatPending) {
            return
        }
        floatPending = false
        val callActive = CallStore.shared.observerState.activeCall.value.callId.isNotEmpty()
        if (!callActive) {
            releaseHandedOverDevices()
            return
        }
        if (!CallFloatWindow.show(floatAvatars)) {
            logger.warn("presentFloat failed, fallback to full screen")
            showFullScreen()
        }
    }

    fun returnFromFloat() {
        returnedFromFloat = true
        val context = CallKitContext.requireContext()
        val intent = Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(intent) }.isFailure) {
            returnedFromFloat = false
            logger.error("returnFromFloat: start CallActivity failed")
            return
        }
        CallFloatWindow.dismiss()
    }

    fun claimHandedOverDevices(): Pair<Boolean, Boolean> {
        val result = handedOverCamera to handedOverMicrophone
        handedOverCamera = false
        handedOverMicrophone = false
        return result
    }

    fun consumeReturnedFromFloat(): Boolean {
        val result = returnedFromFloat
        returnedFromFloat = false
        return result
    }

    fun dismissFloat() {
        floatPending = false
        CallFloatWindow.dismiss()
        releaseHandedOverDevices()
    }

    private fun releaseHandedOverDevices() {
        val (camera, microphone) = claimHandedOverDevices()
        if (camera) {
            DeviceStore.shared().closeLocalCamera()
        }
        if (microphone) {
            DeviceStore.shared().closeLocalMicrophone()
        }
    }

    fun attach(activity: CallActivity) {
        callActivity = WeakReference(activity)
        dismissBanner()
    }

    fun detach(activity: CallActivity) {
        if (callActivity?.get() === activity) {
            callActivity = null
        }
    }

    fun showBanner(banner: IncomingBannerView) {
        registerBannerObserver()
        removeBannerImmediately()
        bannerView = banner
        observeCallState(banner)
        val activity = CallKitContext.topActivity()
        if (activity == null) {
            logger.warn("showBanner: no top activity, banner will attach on next resume")
            return
        }
        if (!attachBannerTo(activity, banner)) {
            return
        }
        logger.info("showBanner")
        banner.translationY = -BANNER_SLIDE_DISTANCE_DP.dp(activity).toFloat()
        banner.animate().translationY(0f).setDuration(300).setInterpolator(DecelerateInterpolator()).start()
    }

    fun dismissBanner() {
        bannerStateJob?.cancel()
        bannerStateJob = null
        val banner = bannerView ?: return
        bannerView = null
        banner.animate().cancel()
        if (banner.parent == null) {
            return
        }
        logger.info("dismissBanner")
        banner.animate()
            .translationY(-BANNER_SLIDE_DISTANCE_DP.dp(banner.context).toFloat())
            .setDuration(BANNER_EXIT_DURATION_MS)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction { detachFromParent(banner) }
            .start()
        handler.postDelayed({ detachFromParent(banner) }, BANNER_EXIT_FALLBACK_MS)
    }

    private fun removeBannerImmediately() {
        bannerStateJob?.cancel()
        bannerStateJob = null
        val banner = bannerView ?: return
        bannerView = null
        banner.animate().cancel()
        detachFromParent(banner)
    }

    private fun detachFromParent(banner: View) {
        ViewCompat.setOnApplyWindowInsetsListener(banner, null)
        (banner.parent as? ViewGroup)?.removeView(banner)
    }

    private fun observeCallState(banner: IncomingBannerView) {
        bannerStateJob = scope.launch {
            CallStore.shared.observerState.selfInfo.collect { selfInfo ->
                val finished = selfInfo.status == CallParticipantStatus.None ||
                    selfInfo.status == CallParticipantStatus.Accept
                if (finished && bannerView === banner) {
                    dismissBanner()
                }
            }
        }
    }

    private fun registerBannerObserver() {
        if (bannerObserverRegistered) {
            return
        }
        bannerObserverRegistered = true
        CallKitContext.addTopActivityObserver { activity ->
            val banner = bannerView ?: return@addTopActivityObserver
            if (activity == null) {
                detachFromParent(banner)
                return@addTopActivityObserver
            }
            val decor = activity.window?.decorView as? ViewGroup
            if (decor != null && banner.parent === decor) {
                return@addTopActivityObserver
            }
            banner.animate().cancel()
            banner.translationY = 0f
            attachBannerTo(activity, banner)
        }
    }

    private fun attachBannerTo(activity: Activity, banner: IncomingBannerView): Boolean {
        detachFromParent(banner)
        val decor = activity.window?.decorView as? ViewGroup ?: return false
        val sideMargin = BANNER_SIDE_MARGIN_DP.dp(activity)
        val params = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, BANNER_HEIGHT_DP.dp(activity))
        params.marginStart = sideMargin
        params.marginEnd = sideMargin
        params.topMargin = BANNER_TOP_MARGIN_DP.dp(activity) + statusBarHeight(decor)
        ViewCompat.setOnApplyWindowInsetsListener(banner) { view, insets ->
            val topMargin = BANNER_TOP_MARGIN_DP.dp(view.context) +
                insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            val layoutParams = view.layoutParams as? FrameLayout.LayoutParams
            if (layoutParams != null && layoutParams.topMargin != topMargin) {
                layoutParams.topMargin = topMargin
                view.layoutParams = layoutParams
            }
            insets
        }
        decor.addView(banner, params)
        ViewCompat.requestApplyInsets(banner)
        return true
    }

    private fun statusBarHeight(host: View): Int {
        val insets = ViewCompat.getRootWindowInsets(host) ?: return 0
        return insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
    }
}
