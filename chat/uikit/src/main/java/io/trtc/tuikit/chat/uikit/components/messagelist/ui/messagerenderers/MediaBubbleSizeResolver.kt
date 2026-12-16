package io.trtc.tuikit.chat.uikit.components.messagelist.ui.messagerenderers

import android.graphics.BitmapFactory
import android.media.ExifInterface
import java.io.File

internal data class MediaDimensions(
    val width: Int,
    val height: Int
) {
    val isValid: Boolean
        get() = width > 0 && height > 0
}

internal object MediaBubbleSizeResolver {

    private const val MAX_CACHE_ENTRIES = 256
    private const val DEFAULT_FALLBACK_DIMENSION = 100
    private const val FILE_URI_PREFIX = "file://"
    private const val HTTP_URI_PREFIX = "http://"
    private const val HTTPS_URI_PREFIX = "https://"
    private const val CONTENT_URI_PREFIX = "content://"

    private val cacheLock = Any()
    private val dimensionCache = object : LinkedHashMap<String, MediaDimensions>(
        MAX_CACHE_ENTRIES,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaDimensions>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    internal var localDimensionReader: (String) -> MediaDimensions? = ::readLocalImageDimensions

    fun resolveDimensions(
        explicitWidth: Int,
        explicitHeight: Int,
        candidatePaths: List<String?>
    ): MediaDimensions? {
        if (explicitWidth > 0 && explicitHeight > 0) {
            return MediaDimensions(explicitWidth, explicitHeight)
        }
        for (rawPath in candidatePaths) {
            val normalizedKey = normalizeCacheKey(rawPath) ?: continue
            getCachedDimensions(normalizedKey)?.let { return it }

            val localPath = extractLocalFilePath(rawPath) ?: continue
            val decoded = localDimensionReader(localPath)?.takeIf { it.isValid } ?: continue
            putCachedDimensions(normalizedKey, decoded)
            return decoded
        }
        return null
    }

    fun cacheDimensions(path: String?, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val normalizedKey = normalizeCacheKey(path) ?: return
        putCachedDimensions(normalizedKey, MediaDimensions(width, height))
    }

    fun calculateBubbleSize(
        mediaWidth: Int,
        mediaHeight: Int,
        minSizePx: Int,
        maxSizePx: Int
    ): MediaDimensions {
        val safeMax = maxSizePx.coerceAtLeast(1)
        val safeMin = minSizePx.coerceIn(1, safeMax)
        val effectiveWidth = if (mediaWidth > 0 && mediaHeight > 0) mediaWidth else DEFAULT_FALLBACK_DIMENSION
        val effectiveHeight = if (mediaWidth > 0 && mediaHeight > 0) mediaHeight else DEFAULT_FALLBACK_DIMENSION
        val ratio = effectiveWidth.toFloat() / effectiveHeight.toFloat()
        return if (ratio > 1f) {
            MediaDimensions(
                width = safeMax,
                height = (safeMax / ratio).toInt().coerceIn(safeMin, safeMax)
            )
        } else {
            MediaDimensions(
                width = (safeMax * ratio).toInt().coerceIn(safeMin, safeMax),
                height = safeMax
            )
        }
    }

    internal fun applyExifOrientation(
        width: Int,
        height: Int,
        orientation: Int
    ): MediaDimensions {
        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE -> MediaDimensions(height, width)
            else -> MediaDimensions(width, height)
        }
    }

    internal fun clearCacheForTesting() {
        synchronized(cacheLock) {
            dimensionCache.clear()
        }
    }

    private fun getCachedDimensions(key: String): MediaDimensions? {
        synchronized(cacheLock) {
            return dimensionCache[key]
        }
    }

    private fun putCachedDimensions(key: String, dimensions: MediaDimensions) {
        synchronized(cacheLock) {
            dimensionCache[key] = dimensions
        }
    }

    private fun normalizeCacheKey(path: String?): String? {
        val trimmed = path?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (trimmed.startsWith(FILE_URI_PREFIX, ignoreCase = true)) {
            trimmed.substring(FILE_URI_PREFIX.length).takeIf { it.isNotEmpty() }
        } else {
            trimmed
        }
    }

    private fun extractLocalFilePath(path: String?): String? {
        val trimmed = path?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (trimmed.startsWith(HTTP_URI_PREFIX, ignoreCase = true) ||
            trimmed.startsWith(HTTPS_URI_PREFIX, ignoreCase = true) ||
            trimmed.startsWith(CONTENT_URI_PREFIX, ignoreCase = true)
        ) {
            return null
        }
        return if (trimmed.startsWith(FILE_URI_PREFIX, ignoreCase = true)) {
            trimmed.substring(FILE_URI_PREFIX.length).takeIf { it.isNotEmpty() }
        } else {
            trimmed
        }
    }

    private fun readLocalImageDimensions(localPath: String): MediaDimensions? {
        return runCatching {
            val file = File(localPath)
            if (!file.isFile) return null
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(localPath, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) {
                return null
            }
            val orientation = runCatching {
                ExifInterface(localPath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            applyExifOrientation(options.outWidth, options.outHeight, orientation)
        }.getOrNull()
    }
}
