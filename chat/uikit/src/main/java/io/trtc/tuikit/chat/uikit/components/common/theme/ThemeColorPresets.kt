package io.trtc.tuikit.chat.uikit.components.common.theme

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A preset primary color offered by the theme color picker (WeChat palette, design 06-05).
 * Each preset carries hand-tuned own-message bubble colors; any other primary color derives
 * them with [OwnBubbleColorDeriver].
 */
data class ThemeColorPreset(
    val nameKey: String,
    val primaryHex: String,
    val ownBubbleLightHex: String,
    val ownBubbleDarkHex: String,
)

object ThemeColorPresets {
    /** WeChat brand green. Choosing it means "not customized": the built-in WeChat scheme is used. */
    const val DEFAULT_PRIMARY_HEX = "#07C160"

    val all: List<ThemeColorPreset> = listOf(
        ThemeColorPreset("red", "#FA5151", "#FFC2BD", "#EE6964"),
        ThemeColorPreset("orange", "#FA9D3B", "#FFC896", "#E58A2E"),
        ThemeColorPreset("yellow", "#FFC300", "#FFDD6B", "#D6A71A"),
        ThemeColorPreset("green", DEFAULT_PRIMARY_HEX, "#97EC68", "#2CB562"),
        ThemeColorPreset("blue", "#2782D7", "#B3D7FF", "#3D9BF5"),
        ThemeColorPreset("purple", "#9270CA", "#D9C8FF", "#AA7EEF"),
    )

    fun presetFor(primaryHex: String?): ThemeColorPreset? =
        primaryHex?.let { hex -> all.firstOrNull { it.primaryHex.equals(hex.trim(), ignoreCase = true) } }

    /** Own-message bubble color for a custom primary color: the preset value, or a derived one. */
    fun ownBubbleHex(primaryHex: String, isLight: Boolean): String {
        presetFor(primaryHex)?.let { return if (isLight) it.ownBubbleLightHex else it.ownBubbleDarkHex }
        return OwnBubbleColorDeriver.derive(primaryHex, isLight)
    }

    fun ownBubbleColor(primaryHex: String, isLight: Boolean): Int =
        (0xFF000000L or ownBubbleHex(primaryHex, isLight).removePrefix("#").toLong(16)).toInt()
}

/**
 * Derives a WeChat-like own-message bubble from any primary color: keeps the lightness and
 * colorfulness of the WeChat bubble (#97EC68 / #2CB562) and takes the hue of the primary color,
 * in OKLCH. Yellows are softened (light) / lifted (dark) so they do not turn muddy, cyans are
 * softened, and low-chroma primaries give a proportionally neutral bubble.
 * Same algorithm and constants on every platform; keep them in sync.
 */
object OwnBubbleColorDeriver {
    private const val LIGHT_LIGHTNESS = 0.861
    private const val LIGHT_CHROMA = 0.186
    private const val DARK_LIGHTNESS = 0.683
    private const val DARK_CHROMA = 0.166

    fun derive(primaryHex: String, isLight: Boolean): String {
        val (_, chroma, hue) = oklch(primaryHex)
        val saturation = min(1.0, chroma / 0.12)
        val yellowWeight = max(0.0, 1 - hueDistance(hue, 95.0) / 45)
        val cyanWeight = max(0.0, 1 - hueDistance(hue, 195.0) / 30)
        val lightness: Double
        val targetChroma: Double
        if (isLight) {
            lightness = LIGHT_LIGHTNESS
            targetChroma = min(
                LIGHT_CHROMA * (1 - 0.35 * yellowWeight) * (1 - 0.45 * cyanWeight),
                0.9 * maxChroma(lightness, hue),
            ) * saturation
        } else {
            lightness = DARK_LIGHTNESS + 0.06 * yellowWeight
            targetChroma = min(DARK_CHROMA, 0.85 * maxChroma(lightness, hue)) * saturation
        }
        val rgb = linearSrgb(lightness, targetChroma, hue)
        return "#%02X%02X%02X".format(encode(rgb[0]), encode(rgb[1]), encode(rgb[2]))
    }

    private fun hueDistance(a: Double, b: Double): Double {
        val d = abs(a - b) % 360
        return min(d, 360 - d)
    }

    private fun oklch(hex: String): Triple<Double, Double, Double> {
        val value = hex.trim().removePrefix("#").toLongOrNull(16) ?: 0L
        val r = decode(((value shr 16) and 0xFF).toDouble())
        val g = decode(((value shr 8) and 0xFF).toDouble())
        val b = decode((value and 0xFF).toDouble())
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        val lightness = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
        val a = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
        val bb = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
        var hue = Math.toDegrees(atan2(bb, a))
        if (hue < 0) hue += 360
        return Triple(lightness, sqrt(a * a + bb * bb), hue)
    }

    private fun linearSrgb(lightness: Double, chroma: Double, hue: Double): DoubleArray {
        val a = chroma * cos(Math.toRadians(hue))
        val b = chroma * sin(Math.toRadians(hue))
        val l = (lightness + 0.3963377774 * a + 0.2158037573 * b).pow(3)
        val m = (lightness - 0.1055613458 * a - 0.0638541728 * b).pow(3)
        val s = (lightness - 0.0894841775 * a - 1.2914855480 * b).pow(3)
        return doubleArrayOf(
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
        )
    }

    private fun maxChroma(lightness: Double, hue: Double): Double {
        var low = 0.0
        var high = 0.4
        repeat(24) {
            val mid = (low + high) / 2
            if (linearSrgb(lightness, mid, hue).all { it >= -0.0001 && it <= 1.0001 }) low = mid else high = mid
        }
        return low
    }

    private fun decode(channel: Double): Double {
        val c = channel / 255
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun encode(linear: Double): Int {
        val c = linear.coerceIn(0.0, 1.0)
        val srgb = if (c <= 0.0031308) 12.92 * c else 1.055 * c.pow(1 / 2.4) - 0.055
        return (srgb * 255).roundToInt()
    }
}
