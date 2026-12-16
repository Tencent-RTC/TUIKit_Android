package io.trtc.tuikit.chat.uikit.components.common.theme

import android.content.Context
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import io.trtc.tuikit.atomicx.theme.ThemeStore
import io.trtc.tuikit.atomicx.theme.tokens.ColorTokens
import io.trtc.tuikit.atomicx.theme.utils.ThemePersistUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class ChatThemeState(
    val isDark: Boolean,
    val colors: ChatColorTokens,
    val fonts: ChatFontTokens,
    val primaryColor: Int = colors.buttonColorPrimaryDefault,
)

/**
 * Read-only projection of atomicx [ThemeStore] onto the Chat WeChat-style tokens.
 *
 * atomicx [ThemeStore] stays the single source of truth for light / dark / system mode and the custom
 * primary color (Demo and AppBuilder keep writing to it); this class never persists anything.
 */
class ChatThemeStore private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val source = ThemeStore.shared(appContext)
    private val persistUtil = ThemePersistUtil(appContext)

    // Re-projection trigger for the custom primary color hex. atomicx snaps colors close to its standard
    // palettes onto identical tokens (no new emission), but the own bubble depends on the exact hex, which
    // is always read from atomicx persistence (written before atomicx emits).
    private val primaryHex = MutableStateFlow(persistUtil.getCustomPrimaryColor())

    // Unconfined keeps the projection synchronous with ThemeStore updates, so value reads right after
    // setTheme()/setPrimaryColor() already see the new tokens. Lives for the whole process like ThemeStore.
    val themeState: StateFlow<ChatThemeState> = combine(source.themeState, primaryHex) { state, _ ->
        project(state.currentTheme.tokens.color, persistUtil.getCustomPrimaryColor())
    }.stateIn(
        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        SharingStarted.Eagerly,
        project(source.themeState.value.currentTheme.tokens.color, persistUtil.getCustomPrimaryColor()),
    )

    /** Sets the custom primary color through atomicx [ThemeStore] and keeps the Chat projection in sync. */
    fun setPrimaryColor(hex: String) {
        source.setPrimaryColor(hex)
        primaryHex.value = persistUtil.getCustomPrimaryColor()
    }

    private fun project(atomic: ColorTokens, hex: String?): ChatThemeState {
        val isDark = ColorUtils.calculateLuminance(atomic.bgColorOperate) < LUMINANCE_DARK_THRESHOLD
        val base = if (isDark) ChatColorTokens.wechatDark() else ChatColorTokens.wechatLight()
        // "Not customized" is decided by the persisted hex, never by the resolved token: the blue preset
        // (#2782D7) snaps onto the same atomicx blue palette as the "no custom color" default, so comparing
        // tokens would treat a picked blue as "no custom color" and keep the WeChat green scheme.
        val customHex = normalizeCustomHex(hex)
        val colors = if (customHex == null) {
            base
        } else {
            applyCustomPrimary(base, atomic, isDark, customHex)
        }
        return ChatThemeState(isDark = isDark, colors = colors, fonts = FONTS,
            primaryColor = resolvePrimaryColor(hex, base.buttonColorPrimaryDefault))
    }

    /** Persisted hex that means a real custom color, or null when the WeChat default scheme applies. */
    private fun normalizeCustomHex(hex: String?): String? {
        val selected = hex?.trim()?.takeIf { PRIMARY_HEX_REGEX.matches(it) } ?: return null
        val resolved = resolveDefaultPrimaryHex(selected)
        return resolved.takeUnless { it.equals(WECHAT_PRIMARY_HEX, ignoreCase = true) }
    }

    private fun resolvePrimaryColor(hex: String?, fallback: Int): Int {
        val selected = normalizeCustomHex(hex) ?: return fallback
        return runCatching { Color.parseColor(selected) }.getOrDefault(fallback)
    }

    // WeChat-style color roles with a custom primary color:
    // - brand (buttons, switch, checkbox, slider, tab) follows the atomicx palette of the primary color;
    // - own bubble keeps the WeChat bubble's lightness / colorfulness with the primary hue (preset or derived);
    // - neutrals (link #576B95, avatar, focused list, dropdown, toast) stay WeChat values.
    private fun applyCustomPrimary(base: ChatColorTokens, atomic: ColorTokens, isDark: Boolean, hex: String): ChatColorTokens = base.copy(
        bgColorBubbleOwn = ThemeColorPresets.ownBubbleColor(hex, isLight = !isDark),
        buttonColorPrimaryDefault = atomic.buttonColorPrimaryDefault,
        buttonColorPrimaryHover = atomic.buttonColorPrimaryHover,
        buttonColorPrimaryActive = atomic.buttonColorPrimaryActive,
        buttonColorPrimaryDisabled = atomic.buttonColorPrimaryDisabled,
        checkboxColorSelected = atomic.checkboxColorSelected,
        switchColorOn = atomic.switchColorOn,
        sliderColorFilled = atomic.sliderColorFilled,
        tabColorSelected = atomic.buttonColorPrimaryDefault,
    )

    companion object {
        const val WECHAT_PRIMARY_HEX = "#07C160"
        /** Old default primary color; a persisted / configured value equal to it means "not customized". */
        const val LEGACY_DEFAULT_PRIMARY_HEX = "#1C66E5"

        /** Maps the legacy default #1C66E5 (case-insensitive) onto the WeChat default; other values unchanged. */
        fun resolveDefaultPrimaryHex(hex: String): String =
            if (hex.trim().equals(LEGACY_DEFAULT_PRIMARY_HEX, ignoreCase = true)) WECHAT_PRIMARY_HEX else hex
        private val PRIMARY_HEX_REGEX = Regex("^#[0-9A-Fa-f]{6}$")
        private const val LUMINANCE_DARK_THRESHOLD = 0.5
        private val FONTS = ChatFontTokens()

        @Volatile
        private var instance: ChatThemeStore? = null

        fun shared(context: Context): ChatThemeStore {
            return instance ?: synchronized(this) {
                instance ?: ChatThemeStore(context.applicationContext).also { instance = it }
            }
        }
    }
}