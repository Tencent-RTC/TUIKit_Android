package io.trtc.tuikit.chat.uikit.components.common.theme

import android.graphics.Typeface
import android.os.Build
import android.widget.TextView

data class ChatFont(
    val size: Float,
    val weight: Int,
) {
    val typeface: Typeface
        get() = typefaceFor(weight)

    companion object {
        const val WEIGHT_REGULAR = 400
        const val WEIGHT_MEDIUM = 500
        const val WEIGHT_SEMIBOLD = 600
        const val WEIGHT_BOLD = 700

        private val typefaceCache = HashMap<Int, Typeface>()

        fun typefaceFor(weight: Int): Typeface = synchronized(typefaceCache) {
            typefaceCache.getOrPut(weight) { createTypeface(weight) }
        }

        // Variable weights only exist on API 28+; older devices fall back to the closest system family.
        private fun createTypeface(weight: Int): Typeface {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return Typeface.create(Typeface.DEFAULT, weight, false)
            }
            return when {
                weight >= WEIGHT_SEMIBOLD -> Typeface.DEFAULT_BOLD
                weight >= WEIGHT_MEDIUM -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
                else -> Typeface.DEFAULT
            }
        }
    }
}

fun TextView.applyChatFont(font: ChatFont) {
    textSize = font.size
    typeface = font.typeface
}

/**
 * Font scale of the WeChat-style design (00-04 字阶). Semantic aliases map the design's Font Tokens
 * onto size/weight pairs; raw size fields stay available for places the design marks explicitly.
 */
data class ChatFontTokens(
    val regular24: ChatFont = ChatFont(24f, ChatFont.WEIGHT_REGULAR),
    val regular22: ChatFont = ChatFont(22f, ChatFont.WEIGHT_REGULAR),
    val regular20: ChatFont = ChatFont(20f, ChatFont.WEIGHT_REGULAR),
    val regular18: ChatFont = ChatFont(18f, ChatFont.WEIGHT_REGULAR),
    val regular17: ChatFont = ChatFont(17f, ChatFont.WEIGHT_REGULAR),
    val regular16: ChatFont = ChatFont(16f, ChatFont.WEIGHT_REGULAR),
    val regular15: ChatFont = ChatFont(15f, ChatFont.WEIGHT_REGULAR),
    val regular14: ChatFont = ChatFont(14f, ChatFont.WEIGHT_REGULAR),
    val regular13: ChatFont = ChatFont(13f, ChatFont.WEIGHT_REGULAR),
    val regular12: ChatFont = ChatFont(12f, ChatFont.WEIGHT_REGULAR),
    val regular11: ChatFont = ChatFont(11f, ChatFont.WEIGHT_REGULAR),
    val regular10: ChatFont = ChatFont(10f, ChatFont.WEIGHT_REGULAR),
    val medium24: ChatFont = ChatFont(24f, ChatFont.WEIGHT_MEDIUM),
    val medium22: ChatFont = ChatFont(22f, ChatFont.WEIGHT_MEDIUM),
    val medium20: ChatFont = ChatFont(20f, ChatFont.WEIGHT_MEDIUM),
    val medium18: ChatFont = ChatFont(18f, ChatFont.WEIGHT_MEDIUM),
    val medium17: ChatFont = ChatFont(17f, ChatFont.WEIGHT_MEDIUM),
    val medium16: ChatFont = ChatFont(16f, ChatFont.WEIGHT_MEDIUM),
    val medium15: ChatFont = ChatFont(15f, ChatFont.WEIGHT_MEDIUM),
    val medium14: ChatFont = ChatFont(14f, ChatFont.WEIGHT_MEDIUM),
    val medium13: ChatFont = ChatFont(13f, ChatFont.WEIGHT_MEDIUM),
    val medium12: ChatFont = ChatFont(12f, ChatFont.WEIGHT_MEDIUM),
    val medium11: ChatFont = ChatFont(11f, ChatFont.WEIGHT_MEDIUM),
    val medium10: ChatFont = ChatFont(10f, ChatFont.WEIGHT_MEDIUM),
    val semibold24: ChatFont = ChatFont(24f, ChatFont.WEIGHT_SEMIBOLD),
    val semibold22: ChatFont = ChatFont(22f, ChatFont.WEIGHT_SEMIBOLD),
    val semibold20: ChatFont = ChatFont(20f, ChatFont.WEIGHT_SEMIBOLD),
    val semibold18: ChatFont = ChatFont(18f, ChatFont.WEIGHT_SEMIBOLD),
    val semibold17: ChatFont = ChatFont(17f, ChatFont.WEIGHT_SEMIBOLD),
    val semibold16: ChatFont = ChatFont(16f, ChatFont.WEIGHT_SEMIBOLD),
    val semibold15: ChatFont = ChatFont(15f, ChatFont.WEIGHT_SEMIBOLD),
    val semibold14: ChatFont = ChatFont(14f, ChatFont.WEIGHT_SEMIBOLD),
    val semibold13: ChatFont = ChatFont(13f, ChatFont.WEIGHT_SEMIBOLD),
    val semibold12: ChatFont = ChatFont(12f, ChatFont.WEIGHT_SEMIBOLD),
    val semibold11: ChatFont = ChatFont(11f, ChatFont.WEIGHT_SEMIBOLD),
    val semibold10: ChatFont = ChatFont(10f, ChatFont.WEIGHT_SEMIBOLD),
    val bold24: ChatFont = ChatFont(24f, ChatFont.WEIGHT_BOLD),
    val bold20: ChatFont = ChatFont(20f, ChatFont.WEIGHT_BOLD),
    val bold18: ChatFont = ChatFont(18f, ChatFont.WEIGHT_BOLD),
    val bold16: ChatFont = ChatFont(16f, ChatFont.WEIGHT_BOLD),
    val bold14: ChatFont = ChatFont(14f, ChatFont.WEIGHT_BOLD),
    val bold12: ChatFont = ChatFont(12f, ChatFont.WEIGHT_BOLD),
    val bold10: ChatFont = ChatFont(10f, ChatFont.WEIGHT_BOLD),
) {
    val largeTitle: ChatFont get() = semibold24
    val pageTitle: ChatFont get() = semibold22
    val profileName: ChatFont get() = semibold20
    val navTitle: ChatFont get() = medium17
    val body: ChatFont get() = regular17
    val subBody: ChatFont get() = regular16
    val action: ChatFont get() = regular15
    val summary: ChatFont get() = regular14
    val tip: ChatFont get() = regular13
    val caption: ChatFont get() = regular12
    val tag: ChatFont get() = regular11
    val tab: ChatFont get() = regular10
}
