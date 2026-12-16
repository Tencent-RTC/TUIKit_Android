package com.trtc.uikit.livekit.common.theme

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.trtc.uikit.livekit.R
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

private const val REQUEST_CODE_MICROPHONE = 101
private const val REQUEST_CODE_CAMERA = 102

private var pendingContinuation: Continuation<Boolean>? = null

object LiveDevicePermission {

    suspend fun requestMicrophonePermission(context: Context, showSettingTips: Boolean = false): Boolean =
        request(context, Manifest.permission.RECORD_AUDIO, REQUEST_CODE_MICROPHONE, showSettingTips)

    suspend fun requestCameraPermission(context: Context, showSettingTips: Boolean = false): Boolean =
        request(context, Manifest.permission.CAMERA, REQUEST_CODE_CAMERA, showSettingTips)

    private suspend fun request(
        context: Context, permission: String, requestCode: Int, showSettingTips: Boolean
    ): Boolean {
        val granted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        if (granted) return true
        return suspendCoroutine { continuation ->
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                continuation.resume(true)
                return@suspendCoroutine
            }
            pendingContinuation?.resume(false)
            pendingContinuation = continuation
            LivePermissionActivity.start(context, arrayOf(permission), requestCode, showSettingTips)
        }
    }
}

class LivePermissionActivity : Activity() {
    private var showSettingTips = false
    private var shouldShowRationale = false
    private var isShowingSettingTips = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setWindowAnimations(0)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        val requestCode = intent.getIntExtra(EXTRA_REQUEST_CODE, 0)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            handlePermissionResult(requestCode, true)
            finish()
            return
        }
        val permissions = intent.getStringArrayExtra(EXTRA_PERMISSIONS)
        if (permissions.isNullOrEmpty()) {
            handlePermissionResult(requestCode, false)
            finish()
            return
        }
        showSettingTips = intent.getBooleanExtra(EXTRA_SHOW_SETTING_TIPS, false)
        shouldShowRationale = shouldShowRequestPermissionRationale(permissions[0])
        requestPermissions(permissions, requestCode)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        if (!granted && showSettingTips && !shouldShowRationale && permissions.isNotEmpty() &&
            !shouldShowRequestPermissionRationale(permissions[0])
        ) {
            showSettingTipsView()
            return
        }
        handlePermissionResult(requestCode, granted)
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (isShowingSettingTips) dismissSettingTipsView(openSettings = false) else super.onBackPressed()
    }

    private fun showSettingTipsView() {
        isShowingSettingTips = true
        setContentView(R.layout.livekit_permission_setting_tips)
        findViewById<View>(R.id.livekit_permission_tips_cancel).setOnClickListener {
            dismissSettingTipsView(openSettings = false)
        }
        findViewById<View>(R.id.livekit_permission_tips_settings).setOnClickListener {
            dismissSettingTipsView(openSettings = true)
        }
    }

    private fun dismissSettingTipsView(openSettings: Boolean) {
        if (!isShowingSettingTips) return
        isShowingSettingTips = false
        handlePermissionResult(intent.getIntExtra(EXTRA_REQUEST_CODE, 0), false)
        if (openSettings) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            finish()
            return
        }
        finish()
    }
    companion object {
        private const val EXTRA_PERMISSIONS = "permissions"
        private const val EXTRA_REQUEST_CODE = "request_code"
        private const val EXTRA_SHOW_SETTING_TIPS = "show_setting_tips"

        fun start(context: Context, permissions: Array<String>, requestCode: Int, showSettingTips: Boolean = false) {
            context.startActivity(
                Intent(context, LivePermissionActivity::class.java).apply {
                    putExtra(EXTRA_PERMISSIONS, permissions)
                    putExtra(EXTRA_REQUEST_CODE, requestCode)
                    putExtra(EXTRA_SHOW_SETTING_TIPS, showSettingTips)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                },
            )
        }
    }
}

private fun handlePermissionResult(requestCode: Int, granted: Boolean) {
    if (requestCode != REQUEST_CODE_MICROPHONE && requestCode != REQUEST_CODE_CAMERA) return
    val continuation = pendingContinuation ?: return
    pendingContinuation = null
    continuation.resume(granted)
}
