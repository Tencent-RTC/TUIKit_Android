package com.tencent.qcloud.tuikit.tuicallkit.common

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import java.lang.ref.WeakReference

internal object CallKitContext {

    @Volatile
    private var applicationContext: Context? = null

    @Volatile
    private var topActivity: WeakReference<Activity>? = null

    @Volatile
    private var lifecycleRegistered = false

    private val activityObservers = mutableListOf<(Activity?) -> Unit>()

    fun install(context: Context) {
        val appContext = context.applicationContext
        applicationContext = appContext
        if (!lifecycleRegistered && appContext is Application) {
            lifecycleRegistered = true
            appContext.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    topActivity = WeakReference(activity)
                    notifyTopActivityChanged(activity)
                }

                override fun onActivityDestroyed(activity: Activity) {
                    if (topActivity?.get() === activity) {
                        topActivity = null
                        notifyTopActivityChanged(null)
                    }
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            })
        }
    }

    fun requireContext(): Context {
        return checkNotNull(applicationContext) { "TUICallKit.createInstance(context) must be called before using the kit" }
    }

    fun topActivity(): Activity? = topActivity?.get()

    fun isAppRunningForeground(): Boolean {
        val context = applicationContext ?: return false
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        val processes = manager.runningAppProcesses ?: return false
        return processes.any {
            it.processName == context.packageName &&
                it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }
    }

    fun isScreenLocked(): Boolean {
        val context = applicationContext ?: return false
        val manager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
            manager.isDeviceLocked
        } else {
            @Suppress("DEPRECATION")
            manager.inKeyguardRestrictedInputMode()
        }
    }

    fun addTopActivityObserver(observer: (Activity?) -> Unit) {
        synchronized(activityObservers) { activityObservers.add(observer) }
    }

    private fun notifyTopActivityChanged(activity: Activity?) {
        val snapshot = synchronized(activityObservers) { activityObservers.toList() }
        for (observer in snapshot) {
            observer(activity)
        }
    }
}
