package com.trtc.uikit.roomkit.base.theme

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.WindowCompat
import com.trtc.uikit.roomkit.R
import java.util.WeakHashMap

internal enum class RoomThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

internal fun themeDisplayName(mode: RoomThemeMode): Int = when (mode) {
    RoomThemeMode.SYSTEM -> R.string.roomkit_settings_theme_system
    RoomThemeMode.LIGHT -> R.string.roomkit_settings_theme_light
    RoomThemeMode.DARK -> R.string.roomkit_settings_theme_dark
}

private fun interface RoomThemeBinding {
    fun apply()
}

internal object RoomTheme {

    var mode: RoomThemeMode = RoomThemeMode.SYSTEM
        private set

    private val listeners = WeakHashMap<Any, (Any) -> Unit>()
    private var isDispatching = false
    private var isDispatchPending = false

    fun apply(activity: AppCompatActivity) {
        activity.delegate.localNightMode = when (mode) {
            RoomThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            RoomThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            RoomThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
        }
    }

    fun setMode(newMode: RoomThemeMode) {
        if (mode == newMode) return
        mode = newMode
        dispatchThemeChanged()
    }

    fun isNight(context: Context): Boolean =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    fun applySystemBars(window: Window) {
        val light = !isNight(window.context)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    fun bind(view: View, applyTheme: () -> Unit) {
        view.setTag(R.id.roomkit_theme_binding, RoomThemeBinding { applyTheme() })
    }

    fun applyToHierarchy(root: View) {
        forEachDepthFirst(root, { view ->
            if (view is ViewGroup) List(view.childCount) { index -> view.getChildAt(index) } else emptyList()
        }) { view ->
            (view.getTag(R.id.roomkit_theme_binding) as? RoomThemeBinding)?.apply()
        }
    }

    fun <T : Any> register(owner: T, applyTheme: (T) -> Unit) {
        synchronized(listeners) {
            listeners[owner] = { target ->
                @Suppress("UNCHECKED_CAST")
                applyTheme(target as T)
            }
        }
    }

    fun unregister(owner: Any) {
        synchronized(listeners) { listeners.remove(owner) }
    }

    fun dispatchThemeChanged() {
        if (isDispatching) {
            isDispatchPending = true
            return
        }
        isDispatching = true
        try {
            do {
                isDispatchPending = false
                val callbacks = synchronized(listeners) { listeners.entries.map { it.key to it.value } }
                callbacks.forEach { (owner, callback) -> callback(owner) }
            } while (isDispatchPending)
        } finally {
            isDispatching = false
            isDispatchPending = false
        }
    }
}

internal fun <T> forEachDepthFirst(root: T, children: (T) -> List<T>, visitor: (T) -> Unit) {
    val pending = ArrayDeque<T>()
    pending.add(root)
    while (pending.isNotEmpty()) {
        val current = pending.removeLast()
        visitor(current)
        pending.addAll(children(current).asReversed())
    }
}
