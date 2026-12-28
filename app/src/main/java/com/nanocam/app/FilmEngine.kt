package com.nanocam.app

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Film / color grading engine for NanoCam's Darkroom.
 *
 * The pipeline is original code written for NanoCam (Apache-compatible open-source
 * projects such as Photon Camera, LightCraft, ImageToolbox and Spektrafilm were used
 * as feature references only; no source files were copied). It implements a
 * Lightroom-style develop chain: white balance -> exposure -> highlights/shadows ->
 * contrast -> saturation -> split toning -> fade -> optional 3D LUT -> vignette/grain.
 */
data class GradeAdjustments(
    val exposureEv: Float = 0f,   // -2..2 EV
    val contrast: Float = 0f,     // -1..1
    val highlights: Float = 0f,   // -1..1 (positive lifts, negative recovers)
    val shadows: Float = 0f,      // -1..1 (positive lifts, negative deepens)
    val saturation: Float = 0f,   // -1..1
    val temperature: Float = 0f,  // -1..1 (negative cool, positive warm)
    val tint: Float = 0f,         // -1..1 (negative green, positive magenta)
    val fade: Float = 0f,         // 0..1
    val vignette: Float = 0f,     // 0..1
    val grain: Float = 0f,        // 0..1
) {
    val isNeutral: Boolean
        get() = exposureEv == 0f && contrast == 0f && highlights == 0f && shadows == 0f &&
            saturation == 0f && temperature == 0f && tint == 0f && fade == 0f &&
            vignette == 0f && grain == 0f

    fun summary(): String {
        if (isNeutral) return ""
        val parts = mutableListOf<String>()
        if (exposureEv != 0f) parts += "曝光 " + signed(exposureEv, 2) + " EV"
        if (contrast != 0f) parts += "对比 " + signed(contrast)
        if (highlights != 0f) parts += "高光 " + signed(highlights)
        if (shadows != 0f) parts += "阴影 " + signed(shadows)
        if (saturation != 0f) parts += "饱和 " + signed(saturation)
        if (temperature != 0f) parts += "色温 " + signed(temperature)
        if (tint != 0f) parts += "色调 " + signed(tint)
        if (fade != 0f) parts += "褪色 ${(fade * 100).roundToInt()}"
        if (vignette != 0f) parts += "暗角 ${(vignette * 100).roundToInt()}"
        if (grain != 0f) parts += "颗粒 ${(grain * 100).roundToInt()}"
        return parts.joinToString(" · ")
    }

    private fun signed(value: Float, digits: Int = 0): String {
        val scaled = if (digits == 0) value * 100f else value
        return if (digits == 0) {
            (if (scaled >= 0) "+" else "") + scaled.roundToInt()
        } else {
            (if (scaled >= 0) "+" else "") + String.format(java.util.Locale.US, "%.$digits" + "f", scaled)
        }
    }
}

data class GradeEffect(
    val exposureEv: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val saturation: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val fade: Float = 0f,
    val vignette: Float = 0f,
    val grain: Float = 0f,
    val shadowR: Float = 0f,
    val shadowG: Float = 0f,
    val shadowB: Float = 0f,
    val highlightR: Float = 0f,
    val highlightG: Float = 0f,
    val highlightB: Float = 0f,
) {
    fun scaled(strength: Float): GradeEffect = copy(
        exposureEv = exposureEv * strength,
        contrast = contrast * strength,
        highlights = highlights * strength,
        shadows = shadows * strength,
        saturation = saturation * strength,
        temperature = temperature * strength,
        tint = tint * strength,
        fade = fade * strength,
        vignette = vignette * strength,
        grain = grain * strength,
        shadowR = shadowR * strength,
        shadowG = shadowG * strength,
        shadowB = shadowB * strength,
        highlightR = highlightR * strength,
        highlightG = highlightG * strength,
        highlightB = highlightB * strength,
    )

    fun plus(adjustments: GradeAdjustments): GradeEffect = copy(
        exposureEv = exposureEv + adjustments.exposureEv,
        contrast = contrast + adjustments.contrast,
        highlights = highlights + adjustments.highlights,
        shadows = shadows + adjustments.shadows,
        saturation = saturation + adjustments.saturation,
        temperature = temperature + adjustments.temperature,
        tint = tint + adjustments.tint,
        fade = fade + adjustments.fade,
        vignette = vignette + adjustments.vignette,
        grain = grain + adjustments.grain,
    )
}

data class FilmLook(
    val id: String,
    val name: String,
    val tagline: String,
    val group: String,
    val swatch: Long,
    val effect: GradeEffect,
)

/**
 * A complete, serialisable darkroom recipe.
 */
data class GradeRecipe(
    val lookId: String? = null,
    val intensity: Float = 1f,
    val adjustments: GradeAdjustments = GradeAdjustments(),
) {
    fun normalized(): GradeRecipe = copy(intensity = intensity.coerceIn(0f, 1f))

    fun summary(lookName: String?): String {
        val parts = mutableListOf<String>()
        if (!lookName.isNullOrBlank() && normalized().intensity > 0.005f) {
            parts += "$lookName ${(normalized().intensity * 100).roundToInt()}%"
        }
        adjustments.summary().takeIf { it.isNotBlank() }?.let { parts += it }
        return parts.joinToString(" · ").ifBlank { "原片 · 无调整" }
    }
}

object FilmLooks {
    private fun effect(
        exposureEv: Float = 0f,
        contrast: Float = 0f,
        highlights: Float = 0f,
        shadows: Float = 0f,
        saturation: Float = 0f,
        temperature: Float = 0f,
        tint: Float = 0f,
        fade: Float = 0f,
        vignette: Float = 0f,
        grain: Float = 0f,
        shadow: Triple<Float, Float, Float> = Triple(0f, 0f, 0f),
        highlight: Triple<Float, Float, Float> = Triple(0f, 0f, 0f),
    ) = GradeEffect(
        exposureEv = exposureEv,
        contrast = contrast,
        highlights = highlights,
        shadows = shadows,
        saturation = saturation,
        temperature = temperature,
        tint = tint,
        fade = fade,
        vignette = vignette,
        grain = grain,
        shadowR = shadow.first,
        shadowG = shadow.second,
        shadowB = shadow.third,
        highlightR = highlight.first,
        highlightG = highlight.second,
        highlightB = highlight.third,
    )

    val NONE = FilmLook(
        id = "none",
        name = "原片",
        tagline = "不做预设，只用手动调整",
        group = "基础",
        swatch = 0xFF7A7A82,
        effect = GradeEffect(),
    )

    val BUILT_INS: List<FilmLook> = listOf(
        FilmLook(
            id = "warm-film",
            name = "暖阳胶片",
            tagline = "暖高光、轻微褪色与细颗粒，像一卷日光负片",
            group = "胶片",
            swatch = 0xFFE9B86C,
            effect = effect(
                exposureEv = 0.08f,
                contrast = 0.08f,
                highlights = -0.05f,
                shadows = 0.10f,
                saturation = 0.10f,
                temperature = 0.18f,
                tint = 0.02f,
                fade = 0.12f,
                vignette = 0.08f,
                grain = 0.22f,
                shadow = Triple(0.015f, 0.010f, 0.0f),
                highlight = Triple(0.045f, 0.022f, -0.010f),
            ),
        ),
        FilmLook(
            id = "teal-orange",
            name = "青橙电影",
            tagline = "冷青阴影 + 暖橙高光，商业电影调色",
            group = "电影",
            swatch = 0xFF4BA3A0,
            effect = effect(
                exposureEv = 0.02f,
                contrast = 0.22f,
                highlights = -0.08f,
                shadows = -0.06f,
                saturation = 0.06f,
                temperature = 0.04f,
                fade = 0.05f,
                vignette = 0.14f,
                grain = 0.06f,
                shadow = Triple(-0.050f, 0.020f, 0.060f),
                highlight = Triple(0.060f, 0.022f, -0.045f),
            ),
        ),
        FilmLook(
            id = "mono-silver",
            name = "银盐黑白",
            tagline = "高反差黑白与胶片颗粒，强调线条和光影",
            group = "黑白",
            swatch = 0xFFC9C9C9,
            effect = effect(
                contrast = 0.28f,
                highlights = 0.04f,
                shadows = -0.08f,
                saturation = -1f,
                fade = 0.04f,
                vignette = 0.10f,
                grain = 0.34f,
                highlight = Triple(0.020f, 0.020f, 0.018f),
            ),
        ),
        FilmLook(
            id = "retro-faded",
            name = "褪色复古",
            tagline = "抬起的黑位、偏暖的中间调与暗角",
            group = "胶片",
            swatch = 0xFFB78E74,
            effect = effect(
                exposureEv = 0.05f,
                contrast = -0.10f,
                highlights = -0.05f,
                shadows = 0.16f,
                saturation = -0.16f,
                temperature = 0.12f,
                tint = 0.02f,
                fade = 0.30f,
                vignette = 0.22f,
                grain = 0.26f,
                shadow = Triple(0.020f, 0.030f, 0.020f),
                highlight = Triple(0.035f, 0.018f, -0.005f),
            ),
        ),
        FilmLook(
            id = "cream-portrait",
            name = "奶油人像",
            tagline = "低对比、柔和高光与微暖肤色",
            group = "人像",
            swatch = 0xFFF1C7B2,
            effect = effect(
                exposureEv = 0.14f,
                contrast = -0.10f,
                highlights = -0.12f,
                shadows = 0.16f,
                saturation = -0.04f,
                temperature = 0.12f,
                tint = 0.05f,
                fade = 0.10f,
                vignette = 0.08f,
                grain = 0.06f,
                highlight = Triple(0.035f, 0.018f, 0.000f),
            ),
        ),
        FilmLook(
            id = "fresh-japan",
            name = "日系清透",
            tagline = "提亮、降对比、微冷青绿空气感",
            group = "胶片",
            swatch = 0xFF9FC9C4,
            effect = effect(
                exposureEv = 0.20f,
                contrast = -0.14f,
                highlights = -0.10f,
                shadows = 0.20f,
                saturation = -0.08f,
                temperature = -0.08f,
                tint = -0.03f,
                fade = 0.10f,
                vignette = 0.04f,
                grain = 0.04f,
                shadow = Triple(-0.015f, 0.025f, 0.030f),
                highlight = Triple(0.010f, 0.020f, 0.020f),
            ),
        ),
        FilmLook(
            id = "golden-hour",
            name = "落日金调",
            tagline = "浓郁的金色时刻，暖天空与紫调阴影",
            group = "电影",
            swatch = 0xFFF0A04B,
            effect = effect(
                exposureEv = 0.06f,
                contrast = 0.12f,
                highlights = 0.04f,
                shadows = 0.02f,
                saturation = 0.18f,
                temperature = 0.24f,
                tint = 0.04f,
                fade = 0.04f,
                vignette = 0.16f,
                grain = 0.06f,
                shadow = Triple(0.025f, -0.005f, 0.035f),
                highlight = Triple(0.055f, 0.022f, -0.020f),
            ),
        ),
        FilmLook(
            id = "neon-night",
            name = "霓虹夜色",
            tagline = "青蓝暗部与洋红高光，强化夜景灯光",
            group = "电影",
            swatch = 0xFFBD5CFF,
            effect = effect(
                exposureEv = 0.10f,
                contrast = 0.24f,
                highlights = -0.06f,
                shadows = 0.08f,
                saturation = 0.22f,
                temperature = -0.05f,
                tint = 0.06f,
                fade = 0.03f,
                vignette = 0.20f,
                grain = 0.14f,
                shadow = Triple(-0.040f, 0.020f, 0.075f),
                highlight = Triple(0.060f, -0.025f, 0.060f),
            ),
        ),
        FilmLook(
            id = "vivid-landscape",
            name = "通透风光",
            tagline = "高光保护、暗部提亮与鲜明色彩",
            group = "风景",
            swatch = 0xFF68B984,
            effect = effect(
                contrast = 0.16f,
                highlights = -0.18f,
                shadows = 0.18f,
                saturation = 0.24f,
                temperature = -0.03f,
                fade = 0f,
                vignette = 0.06f,
                grain = 0f,
            ),
        ),
    )

    val ALL: List<FilmLook> = listOf(NONE) + BUILT_INS

    fun byId(id: String?): FilmLook? = if (id == null) null else ALL.firstOrNull { it.id == id }
}

class CubeLut(
    val title: String,
    val size: Int,
    val domainMin: FloatArray,
    val domainMax: FloatArray,
    /** size^3 entries, red changing fastest, then green, then blue. */
    val data: FloatArray,
) {
    fun sampleInto(r: Float, g: Float, b: Float, out: FloatArray) {
        val rn = normalize(r, domainMin[0], domainMax[0]) * (size - 1)
        val gn = normalize(g, domainMin[1], domainMax[1]) * (size - 1)
        val bn = normalize(b, domainMin[2], domainMax[2]) * (size - 1)
        val r0 = rn.toInt().coerceIn(0, size - 1)
        val g0 = gn.toInt().coerceIn(0, size - 1)
        val b0 = bn.toInt().coerceIn(0, size - 1)
        val r1 = (r0 + 1).coerceAtMost(size - 1)
        val g1 = (g0 + 1).coerceAtMost(size - 1)
        val b1 = (b0 + 1).coerceAtMost(size - 1)
        val fr = (rn - r0).coerceIn(0f, 1f)
        val fg = (gn - g0).coerceIn(0f, 1f)
        val fb = (bn - b0).coerceIn(0f, 1f)

        val idx000 = (b0 * size * size + g0 * size + r0) * 3
        val idx100 = (b0 * size * size + g0 * size + r1) * 3
        val idx010 = (b0 * size * size + g1 * size + r0) * 3
        val idx110 = (b0 * size * size + g1 * size + r1) * 3
        val idx001 = (b1 * size * size + g0 * size + r0) * 3
        val idx101 = (b1 * size * size + g0 * size + r1) * 3
        val idx011 = (b1 * size * size + g1 * size + r0) * 3
        val idx111 = (b1 * size * size + g1 * size + r1) * 3

        for (channel in 0..2) {
            val c00 = lerp(data[idx000 + channel], data[idx100 + channel], fr)
            val c10 = lerp(data[idx010 + channel], data[idx110 + channel], fr)
            val c01 = lerp(data[idx001 + channel], data[idx101 + channel], fr)
            val c11 = lerp(data[idx011 + channel], data[idx111 + channel], fr)
            val c0 = lerp(c00, c10, fg)
            val c1 = lerp(c01, c11, fg)
            out[channel] = lerp(c0, c1, fb)
        }
    }

    private fun normalize(value: Float, min: Float, max: Float): Float {
        if (max <= min) return 0f
        return ((value - min) / (max - min)).coerceIn(0f, 1f)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    companion object {
        const val MAX_SIZE = 65
        const val MAX_BYTES = 8_000_000

        fun parseText(text: String, fallbackTitle: String = "自定义 LUT"): CubeLut {
            var title = ""
            var size = 0
            val domainMin = floatArrayOf(0f, 0f, 0f)
            val domainMax = floatArrayOf(1f, 1f, 1f)
            var values = FloatArray(0)
            var count = 0

            text.lineSequence().forEachIndexed { index, rawLine ->
                val line = rawLine.substringBefore('#').trim()
                if (line.isEmpty()) return@forEachIndexed
                val tokens = line.split(Regex("\\s+"))
                when (tokens[0].uppercase()) {
                    "TITLE" -> title = line.removePrefix(tokens[0]).trim().trim('"')
                    "LUT_3D_SIZE" -> {
                        size = tokens.getOrNull(1)?.toIntOrNull()
                            ?: throw IllegalArgumentException("LUT_3D_SIZE 格式错误（第 ${index + 1} 行）")
                        if (size !in 2..MAX_SIZE) {
                            throw IllegalArgumentException("仅支持 2–$MAX_SIZE 级 3D LUT，当前为 $size")
                        }
                        values = FloatArray(size * size * size * 3)
                    }
                    "DOMAIN_MIN" -> {
                        require(tokens.size >= 4) { "DOMAIN_MIN 需要 3 个数值" }
                        for (i in 0..2) domainMin[i] = tokens[i + 1].toFloat()
                    }
                    "DOMAIN_MAX" -> {
                        require(tokens.size >= 4) { "DOMAIN_MAX 需要 3 个数值" }
                        for (i in 0..2) domainMax[i] = tokens[i + 1].toFloat()
                    }
                    "LUT_1D_SIZE" -> throw IllegalArgumentException("暂不支持 1D LUT，请使用 3D .cube 文件")
                    "LUT_3D_INPUT_RANGE" -> throw IllegalArgumentException("暂不支持 LUT_3D_INPUT_RANGE，请使用 DOMAIN_MIN/MAX")
                    else -> {
                        if (size == 0) throw IllegalArgumentException("缺少 LUT_3D_SIZE（第 ${index + 1} 行）")
                        if (tokens.size < 3) throw IllegalArgumentException("LUT 数据格式错误（第 ${index + 1} 行）")
                        if (count + 3 > values.size) throw IllegalArgumentException("LUT 数据行数超过 LUT_3D_SIZE")
                        values[count++] = tokens[0].toFloat()
                        values[count++] = tokens[1].toFloat()
                        values[count++] = tokens[2].toFloat()
                    }
                }
            }
            require(size > 0) { "缺少 LUT_3D_SIZE" }
            require(count == size * size * size * 3) {
                "LUT 数据不完整：期望 ${size * size * size} 行，实际 ${count / 3} 行"
            }
            for (i in 0..2) require(domainMax[i] > domainMin[i]) { "DOMAIN_MAX 必须大于 DOMAIN_MIN" }
            return CubeLut(
                title = title.ifBlank { fallbackTitle },
                size = size,
                domainMin = domainMin,
                domainMax = domainMax,
                data = values,
            )
        }
    }
}

object GradeEngine {
    /**
     * Renders [source] with [recipe]. Built-in looks are analytic; a lookId starting
     * with "lut:" applies [lut] (loaded by the caller) at recipe.intensity.
     */
    fun render(
        source: Bitmap,
        recipe: GradeRecipe,
        lut: CubeLut? = null,
    ): Bitmap {
        val normalized = recipe.normalized()
        val lookIsLut = normalized.lookId?.startsWith("lut:") == true
        val look = if (lookIsLut) null else FilmLooks.byId(normalized.lookId)
        val lutStrength = if (lookIsLut) normalized.intensity else 0f
        val effect = (look?.effect?.scaled(normalized.intensity) ?: GradeEffect()).plus(normalized.adjustments)
        return renderEffect(source, effect, lut?.takeIf { lutStrength > 0.001f }, lutStrength)
    }

    fun renderEffect(
        source: Bitmap,
        effect: GradeEffect,
        lut: CubeLut? = null,
        lutStrength: Float = 0f,
    ): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        var rGain = 1f + 0.28f * effect.temperature
        var bGain = 1f - 0.28f * effect.temperature
        val gTint = -0.14f * effect.tint
        val rTint = 0.07f * effect.tint
        val bTint = 0.07f * effect.tint
        rGain *= 1f + rTint
        bGain *= 1f + bTint
        val gGain = 1f + gTint
        val exposureMul = 2f.pow(effect.exposureEv.coerceIn(-3f, 3f))
        val contrastFactor = (1f + effect.contrast.coerceIn(-1f, 1f) * 0.9f).coerceAtLeast(0.05f)
        val saturationFactor = (1f + effect.saturation.coerceIn(-1.5f, 1.5f) * 0.9f).coerceAtLeast(0f)
        val highlights = effect.highlights.coerceIn(-1f, 1f)
        val shadows = effect.shadows.coerceIn(-1f, 1f)
        val fade = effect.fade.coerceIn(0f, 1f)
        val vignette = effect.vignette.coerceIn(0f, 1f)
        val grain = effect.grain.coerceIn(0f, 1f)
        val lutOut = FloatArray(3)
        val invW = 1f / width.toFloat().coerceAtLeast(1f)
        val invH = 1f / height.toFloat().coerceAtLeast(1f)
        val lutAmount = lutStrength.coerceIn(0f, 1f)

        var index = 0
        for (y in 0 until height) {
            val ny = (y + 0.5f) * invH
            val dy = ny - 0.5f
            for (x in 0 until width) {
                val px = pixels[index]
                val alpha = (px ushr 24) and 0xFF
                var r = ((px ushr 16) and 0xFF) / 255f
                var g = ((px ushr 8) and 0xFF) / 255f
                var b = (px and 0xFF) / 255f

                // White balance + exposure.
                r = r * rGain * exposureMul
                g = g * gGain * exposureMul
                b = b * bGain * exposureMul

                // Highlights / shadows with luminance weighting.
                var lum = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1.5f)
                if (shadows != 0f) {
                    val weight = (1f - lum.coerceAtMost(1f))
                    val w2 = weight * weight
                    if (shadows > 0f) {
                        val add = shadows * 0.26f * w2
                        r += (1f - r) * add
                        g += (1f - g) * add
                        b += (1f - b) * add
                    } else {
                        val k = 1f + shadows * 0.42f * w2
                        r *= k; g *= k; b *= k
                    }
                }
                if (highlights != 0f) {
                    val weight = lum.coerceIn(0f, 1f)
                    val w2 = weight * weight
                    if (highlights > 0f) {
                        val add = highlights * 0.22f * w2
                        r += (1f - r) * add
                        g += (1f - g) * add
                        b += (1f - b) * add
                    } else {
                        val k = 1f + highlights * 0.42f * w2
                        r *= k; g *= k; b *= k
                    }
                }

                // Contrast around mid-grey.
                if (contrastFactor != 1f) {
                    r = (r - 0.5f) * contrastFactor + 0.5f
                    g = (g - 0.5f) * contrastFactor + 0.5f
                    b = (b - 0.5f) * contrastFactor + 0.5f
                }

                // Saturation.
                lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                if (saturationFactor != 1f) {
                    r = lum + (r - lum) * saturationFactor
                    g = lum + (g - lum) * saturationFactor
                    b = lum + (b - lum) * saturationFactor
                }

                // Split toning.
                val lc = lum.coerceIn(0f, 1f)
                val wShadow = (1f - lc) * (1f - lc)
                val wHighlight = lc * lc
                r += effect.shadowR * wShadow + effect.highlightR * wHighlight
                g += effect.shadowG * wShadow + effect.highlightG * wHighlight
                b += effect.shadowB * wShadow + effect.highlightB * wHighlight

                // Fade / lifted blacks.
                if (fade > 0f) {
                    val k = 1f - fade * 0.14f
                    val lift = fade * 0.11f
                    r = r * k + lift
                    g = g * k + lift
                    b = b * k + lift
                }

                r = r.coerceIn(0f, 1f)
                g = g.coerceIn(0f, 1f)
                b = b.coerceIn(0f, 1f)

                // Optional 3D LUT (blended with intensity).
                if (lut != null && lutAmount > 0f) {
                    lut.sampleInto(r, g, b, lutOut)
                    r += (lutOut[0].coerceIn(0f, 1f) - r) * lutAmount
                    g += (lutOut[1].coerceIn(0f, 1f) - g) * lutAmount
                    b += (lutOut[2].coerceIn(0f, 1f) - b) * lutAmount
                }

                // Vignette.
                if (vignette > 0f) {
                    val dx = (x + 0.5f) * invW - 0.5f
                    val dist = kotlin.math.sqrt(dx * dx + dy * dy) / 0.7071f
                    val t = ((dist - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    val vig = 1f - vignette * 0.55f * t * t * (3f - 2f * t)
                    r *= vig; g *= vig; b *= vig
                }

                // Deterministic grain.
                if (grain > 0f) {
                    var n = x * 374761393 + y * 668265263
                    n = (n xor (n shr 13)) * 1274126177
                    n = n xor (n shr 16)
                    val noise = ((n and 0xFFFF) / 65535f - 0.5f) * 2f
                    val amount = grain * 0.075f * noise
                    r += amount; g += amount; b += amount
                }

                val outR = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                val outG = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                val outB = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                pixels[index] = Color.argb(alpha, outR, outG, outB)
                index++
            }
        }

        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        output.setPixels(pixels, 0, width, 0, 0, width, height)
        return output
    }
}
