package com.flusso.app.util

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class ExpressiveArticlePalette(
    val seed: Color,
    val primary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val tertiary: Color,
    val surface: Color,
    val surfaceTopBar: Color,
    val surfaceElevated: Color,
    val outline: Color,
    val outlineStrong: Color,
    val glowPrimary: Color,
    val glowSecondary: Color,
    val link: Color
)

object FaviconPaletteExtractor {
    private val cache = ConcurrentHashMap<String, ExpressiveArticlePalette>()
    val defaultPalette: ExpressiveArticlePalette = buildPaletteFromHsl(232f, 0.72f)

    fun cachedOrSeed(domain: String): ExpressiveArticlePalette {
        val clean = normalizeDomain(domain)
        if (clean.isEmpty()) return defaultPalette
        return cache[clean] ?: seedFromDomain(clean)
    }

    suspend fun extractForDomain(context: Context, domain: String): ExpressiveArticlePalette {
        val clean = normalizeDomain(domain)
        if (clean.isEmpty()) return defaultPalette
        cache[clean]?.let { return it }

        return withContext(Dispatchers.IO) {
            val faviconUrl = "https://www.google.com/s2/favicons?domain=$clean&sz=64"
            val palette = runCatching {
                val loader = SingletonImageLoader.get(context.applicationContext)
                val request = ImageRequest.Builder(context.applicationContext)
                    .data(faviconUrl)
                    .allowHardware(false)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .build()
                val result = loader.execute(request)
                if (result is SuccessResult) {
                    val rawBitmap = result.image.toBitmap()
                    val readable = if (rawBitmap.config == Bitmap.Config.HARDWARE) {
                        rawBitmap.copy(Bitmap.Config.ARGB_8888, false)
                    } else {
                        rawBitmap
                    }
                    try {
                        val extracted = extractVibrantHsl(readable)
                        if (extracted != null) {
                            buildPaletteFromHsl(extracted.first, extracted.second)
                        } else {
                            seedFromDomain(clean)
                        }
                    } finally {
                        if (readable !== rawBitmap) {
                            readable.recycle()
                        }
                    }
                } else {
                    seedFromDomain(clean)
                }
            }.getOrElse { seedFromDomain(clean) }

            cache[clean] = palette
            palette
        }
    }

    private fun normalizeDomain(domain: String): String =
        domain.trim().lowercase().removePrefix("www.")

    private fun seedFromDomain(domain: String): ExpressiveArticlePalette {
        var hash = 0
        for (ch in domain) {
            hash = 31 * hash + ch.code
        }
        val hue = (abs(hash) % 360).toFloat()
        return buildPaletteFromHsl(hue, 0.62f)
    }

    private fun extractVibrantHsl(bitmap: Bitmap): Pair<Float, Float>? {
        val scaled = if (bitmap.width > 32 || bitmap.height > 32) {
            Bitmap.createScaledBitmap(bitmap, 32, 32, true)
        } else {
            bitmap
        }
        try {
            val w = scaled.width
            val h = scaled.height
            val pixels = IntArray(w * h)
            scaled.getPixels(pixels, 0, w, 0, 0, w, h)

            val buckets = DoubleArray(36)
            val satSums = DoubleArray(36)
            val weightSums = DoubleArray(36)

            var fallbackWeight = 0.0
            var fallbackHueSum = 0.0
            var fallbackSatSum = 0.0

            val hsl = FloatArray(3)
            for (px in pixels) {
                val a = (px ushr 24) and 0xFF
                if (a < 120) continue
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                rgbToHsl(r, g, b, hsl)
                val hue = hsl[0]
                val sat = hsl[1]
                val lig = hsl[2]

                if (lig < 0.08f || lig > 0.94f) continue

                val alphaNorm = a / 255.0
                if (sat >= 0.16f) {
                    val idx = ((wrapHue(hue) / 10f).toInt()) % 36
                    val midLight = (1f - abs(lig - 0.52f) * 1.45f).coerceAtLeast(0.2f)
                    val weight = alphaNorm * (0.35 + sat * 2.1) * midLight
                    buckets[idx] += weight
                    satSums[idx] += sat * weight
                    weightSums[idx] += weight
                } else {
                    fallbackWeight += alphaNorm
                    fallbackHueSum += hue * alphaNorm
                    fallbackSatSum += sat * alphaNorm
                }
            }

            var bestIdx = -1
            var bestScore = 0.0
            for (i in 0 until 36) {
                val smoothed = buckets[i] + buckets[(i + 35) % 36] * 0.35 + buckets[(i + 1) % 36] * 0.35
                if (smoothed > bestScore) {
                    bestScore = smoothed
                    bestIdx = i
                }
            }

            if (bestIdx >= 0 && weightSums[bestIdx] > 0.0) {
                val avgSat = (satSums[bestIdx] / weightSums[bestIdx]).toFloat().coerceIn(0.42f, 0.92f)
                return Pair(bestIdx * 10f + 5f, avgSat)
            }

            if (fallbackWeight > 0.0) {
                val avgSat = (fallbackSatSum / fallbackWeight).toFloat()
                if (avgSat >= 0.10f) {
                    return Pair((fallbackHueSum / fallbackWeight).toFloat(), avgSat)
                }
            }
            return null
        } finally {
            if (scaled !== bitmap) {
                scaled.recycle()
            }
        }
    }

    fun buildPaletteFromHsl(hue: Float, saturation: Float): ExpressiveArticlePalette {
        val h = wrapHue(hue)
        val chroma = (saturation * 1.15f).coerceIn(0.48f, 0.92f)
        val secondaryHue = wrapHue(h + 32f)
        val tertiaryHue = wrapHue(h - 32f)

        return ExpressiveArticlePalette(
            seed = hslaColor(h, chroma, 0.56f),
            primary = hslaColor(h, chroma.coerceIn(0.62f, 0.92f), 0.76f),
            primaryContainer = hslaColor(h, (chroma * 0.72f).coerceIn(0.34f, 0.64f), 0.23f, 0.90f),
            onPrimaryContainer = hslaColor(h, (chroma * 0.85f).coerceIn(0.55f, 0.90f), 0.92f),
            secondary = hslaColor(secondaryHue, (chroma * 0.95f).coerceIn(0.55f, 0.88f), 0.74f),
            tertiary = hslaColor(tertiaryHue, (chroma * 0.88f).coerceIn(0.50f, 0.84f), 0.74f),
            surface = hslaColor(h, (chroma * 0.46f).coerceIn(0.18f, 0.40f), 0.085f, 0.98f),
            surfaceTopBar = hslaColor(h, (chroma * 0.50f).coerceIn(0.20f, 0.44f), 0.115f, 0.96f),
            surfaceElevated = hslaColor(h, (chroma * 0.42f).coerceIn(0.18f, 0.38f), 0.16f, 0.78f),
            outline = hslaColor(h, (chroma * 0.80f).coerceIn(0.42f, 0.78f), 0.68f, 0.28f),
            outlineStrong = hslaColor(h, (chroma * 0.86f).coerceIn(0.48f, 0.85f), 0.72f, 0.46f),
            glowPrimary = hslaColor(h, chroma, 0.56f, 0.30f),
            glowSecondary = hslaColor(secondaryHue, (chroma * 0.92f).coerceIn(0.45f, 0.85f), 0.54f, 0.20f),
            link = hslaColor(h, chroma.coerceIn(0.66f, 0.94f), 0.78f)
        )
    }

    private fun wrapHue(deg: Float): Float {
        val m = deg % 360f
        return if (m < 0f) m + 360f else m
    }

    private fun rgbToHsl(r: Int, g: Int, b: Int, out: FloatArray) {
        val rn = r / 255f
        val gn = g / 255f
        val bn = b / 255f
        val max = maxOf(rn, gn, bn)
        val min = minOf(rn, gn, bn)
        val l = (max + min) / 2f
        if (max == min) {
            out[0] = 0f
            out[1] = 0f
            out[2] = l
            return
        }
        val d = max - min
        val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
        val h = when (max) {
            rn -> (gn - bn) / d + (if (gn < bn) 6f else 0f)
            gn -> (bn - rn) / d + 2f
            else -> (rn - gn) / d + 4f
        } * 60f
        out[0] = h
        out[1] = s
        out[2] = l
    }

    private fun hslaColor(h: Float, s: Float, l: Float, a: Float = 1f): Color {
        val hue = wrapHue(h) / 360f
        val sat = s.coerceIn(0f, 1f)
        val lig = l.coerceIn(0f, 1f)
        if (sat == 0f) {
            return Color(lig, lig, lig, a)
        }
        val q = if (lig < 0.5f) lig * (1f + sat) else lig + sat - lig * sat
        val p = 2f * lig - q
        fun hue2rgb(tRaw: Float): Float {
            var t = tRaw
            if (t < 0f) t += 1f
            if (t > 1f) t -= 1f
            return when {
                t < 1f / 6f -> p + (q - p) * 6f * t
                t < 1f / 2f -> q
                t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
                else -> p
            }
        }
        return Color(
            red = hue2rgb(hue + 1f / 3f).coerceIn(0f, 1f),
            green = hue2rgb(hue).coerceIn(0f, 1f),
            blue = hue2rgb(hue - 1f / 3f).coerceIn(0f, 1f),
            alpha = a.coerceIn(0f, 1f)
        )
    }
}
