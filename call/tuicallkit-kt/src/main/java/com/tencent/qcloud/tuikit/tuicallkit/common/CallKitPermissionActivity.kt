package com.tencent.qcloud.tuikit.tuicallkit.common

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

internal class CallKitPermissionActivity : Activity(), ActivityCompat.OnRequestPermissionsResultCallback {

    companion object {
        private const val EXTRA_PERMISSIONS = "extra_permissions"
        private const val REQUEST_CODE = 6201

        fun start(context: Context, permissions: Array<String>) {
            val intent = Intent(context, CallKitPermissionActivity::class.java)
            intent.putExtra(EXTRA_PERMISSIONS, permissions)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            context.startActivity(intent)
        }
    }

    private var requested = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val permissions = intent.getStringArrayExtra(EXTRA_PERMISSIONS).orEmpty()
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            CallKitPermission.onRequestResult(emptySet())
            finish()
            return
        }
        requested = true
        ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQUEST_CODE)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_CODE) {
            return
        }
        requested = false
        val denied = mutableSetOf<String>()
        permissions.forEachIndexed { index, permission ->
            if (grantResults.getOrNull(index) != PackageManager.PERMISSION_GRANTED) {
                denied.add(permission)
            }
        }
        CallKitPermission.onRequestResult(denied)
        finish()
    }

    override fun onDestroy() {
        if (requested && isFinishing) {
            requested = false
            CallKitPermission.onRequestResult(null)
        }
        super.onDestroy()
    }
}
