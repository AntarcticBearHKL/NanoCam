package com.nanocam.app

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

object ImageUtils {

    fun normalizeFile(
        source: File,
        dest: File,
        maxEdge: Int = 3072,
        quality: Int = 92,
        mirror: Boolean = false,
    ): IntArray {
        val orientation = runCatching {
            ExifInterface(source.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        return normalize(
            open = { FileInputStream(source) },
            orientation = orientation,
            dest = dest,
            maxEdge = maxEdge,
            quality = quality,
            mirror = mirror,
        )
    }

    fun normalizeUri(
        resolver: ContentResolver,
        uri: Uri,
        dest: File,
        maxEdge: Int = 3072,
        quality: Int = 92,
    ): IntArray {
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        return normalize(
            open = { resolver.openInputStream(uri) ?: throw IOException("无法打开所选照片") },
            orientation = orientation,
            dest = dest,
            maxEdge = maxEdge,
            quality = quality,
            mirror = false,
        )
    }

    /**
     * Re-encodes a normalized source photo as a compact JPEG data URL for OpenRouter.
     * Keeps request bodies comfortably below the Image API's size limit.
     */
    fun encodeForApi(file: File, maxEdge: Int): String {
        var bitmap = decodeScaled(file.absolutePath, maxEdge) ?: throw IOException("无法读取原图")
        val opaque = flattenIfNeeded(bitmap)
        if (opaque !== bitmap) bitmap.recycle()
        bitmap = opaque
        val bytes = try {
            compressWithBudget(bitmap, MAX_INPUT_BYTES)
        } finally {
            bitmap.recycle()
        }
        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return "data:image/jpeg;base64,$base64"
    }

    fun decodeScaled(path: String, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(path, options) ?: return null
        val longest = maxOf(decoded.width, decoded.height)
        if (longest <= maxEdge) return decoded

        val scale = maxEdge.toFloat() / longest.toFloat()
        val width = (decoded.width * scale).toInt().coerceAtLeast(1)
        val height = (decoded.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(decoded, width, height, true)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun normalize(
        open: () -> InputStream,
        orientation: Int,
        dest: File,
        maxEdge: Int,
        quality: Int,
        mirror: Boolean,
    ): IntArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("无法读取这张照片")

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var decoded = open().use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("无法解码这张照片")

        val transformed = transform(decoded, orientation, maxEdge, mirror)
        if (transformed !== decoded) decoded.recycle()
        decoded = transformed

        val opaque = flattenIfNeeded(decoded)
        if (opaque !== decoded) decoded.recycle()
        decoded = opaque

        val width = decoded.width
        val height = decoded.height
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        try {
            FileOutputStream(tmp).use { out ->
                if (!decoded.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                    throw IOException("保存照片失败")
                }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        } finally {
            decoded.recycle()
            if (tmp.exists()) tmp.delete()
        }
        return intArrayOf(width, height)
    }

    private fun transform(source: Bitmap, orientation: Int, maxEdge: Int, mirror: Boolean): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> Unit
        }
        if (mirror) matrix.postScale(-1f, 1f)

        val width = source.width.toFloat()
        val height = source.height.toFloat()
        val mapped = RectF(0f, 0f, width, height)
        matrix.mapRect(mapped)
        val longest = maxOf(mapped.width(), mapped.height())
        if (longest > maxEdge) {
            val scale = maxEdge / longest
            matrix.postScale(scale, scale)
        }
        if (matrix.isIdentity) return source
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun flattenIfNeeded(source: Bitmap): Bitmap {
        if (!source.hasAlpha()) return source
        val opaque = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(opaque)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(source, 0f, 0f, null)
        return opaque
    }

    private fun compressWithBudget(bitmap: Bitmap, maxBytes: Int): ByteArray {
        val qualities = intArrayOf(90, 82, 74, 66)
        var result = ByteArray(0)
        for (quality in qualities) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            result = out.toByteArray()
            if (result.size <= maxBytes) return result
        }
        return result
    }

    private fun sampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        val threshold = (maxEdge * 0.75f).toInt().coerceAtLeast(1)
        while (maxOf(width, height) / (sample * 2) >= threshold) {
            sample *= 2
        }
        return sample
    }

    private const val MAX_INPUT_BYTES = 6_000_000
}

/**
 * Small memory cache for local artwork bitmaps. Full-resolution files stay on disk;
 * the UI only ever decodes screen-sized copies.
 */
object ImageLoader {
    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024L / 9L).toInt().coerceAtLeast(8 * 1024),
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun peek(path: String, maxEdge: Int): Bitmap? = cache.get(cacheKey(path, maxEdge))

    suspend fun load(path: String, maxEdge: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = cacheKey(path, maxEdge)
        cache.get(key)?.let { return@withContext it }
        if (!File(path).exists()) return@withContext null
        val bitmap = runCatching { ImageUtils.decodeScaled(path, maxEdge) }.getOrNull()
        if (bitmap != null) cache.put(key, bitmap)
        bitmap
    }

    private fun cacheKey(path: String, maxEdge: Int): String = "$path|$maxEdge"
}
