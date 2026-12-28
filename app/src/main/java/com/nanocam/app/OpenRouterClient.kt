package com.nanocam.app

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class OpenRouterException(
    val statusCode: Int,
    val apiMessage: String? = null,
    val limitSource: String? = null,
) : Exception(apiMessage ?: "OpenRouter HTTP $statusCode")

data class KeyInfo(
    val label: String?,
    val limitRemaining: Double?,
    val usage: Double?,
    val isFreeTier: Boolean,
)

data class ImageResult(
    val bytes: ByteArray,
    val mimeType: String?,
    val provider: String?,
    val generationId: String?,
    val costUsd: Double?,
)

/**
 * Thin client for OpenRouter's Image API, pinned to Nano Banana 3
 * (google/gemini-nano-banana-3). Uses the dedicated /api/v1/images endpoint
 * because it accepts reference images for image-to-image editing.
 */
class OpenRouterClient {

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .callTimeout(360, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun fetchKeyInfo(apiKey: String): KeyInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$BASE_URL/key")
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .header("X-Title", APP_TITLE)
            .get()
            .build()

        val response = http.newCall(request).await()
        response.use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                Log.w(TAG, "Key check failed HTTP ${res.code}: ${text.take(240)}")
                throw parseHttpError(res.code, text)
            }
            val data = runCatching { JSONObject(text).optJSONObject("data") }.getOrNull() ?: JSONObject()
            KeyInfo(
                label = data.stringOrNull("label"),
                limitRemaining = data.doubleOrNull("limit_remaining"),
                usage = data.doubleOrNull("usage"),
                isFreeTier = data.optBoolean("is_free_tier", false),
            )
        }
    }

    suspend fun editImage(
        apiKey: String,
        sourceFile: File,
        prompt: String,
        resolution: String,
        aspectRatio: String?,
    ): ImageResult = withContext(Dispatchers.IO) {
        if (!sourceFile.exists()) throw IOException("原图文件不存在")

        val inputEdge = when (resolution.uppercase()) {
            "4K" -> 3072
            "2K" -> 2304
            else -> 1792
        }
        val dataUrl = ImageUtils.encodeForApi(sourceFile, inputEdge)
        Log.d(TAG, "Prepared edit request: resolution=$resolution input=${dataUrl.length / 1024}KB")

        val payload = JSONObject()
            .put("model", OPENROUTER_MODEL)
            .put("prompt", wrapPrompt(prompt))
            .put(
                "input_references",
                JSONArray().put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", dataUrl)),
                ),
            )
            .put("response_format", "url")
            .put("resolution", resolution.uppercase())
            .put("n", 1)
        if (!aspectRatio.isNullOrBlank()) payload.put("aspect_ratio", aspectRatio)

        val request = Request.Builder()
            .url("$BASE_URL/images")
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .header("X-Title", APP_TITLE)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val response = http.newCall(request).await()
        response.use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                Log.w(TAG, "Image generation failed HTTP ${res.code}: ${text.take(300)}")
                throw parseHttpError(res.code, text)
            }
            Log.i(TAG, "Image generation succeeded: provider=${res.header("X-Provider-Name")} id=${res.header("X-Generation-Id")}")

            val root = JSONObject(text)
            val first = root.optJSONArray("data")?.optJSONObject(0)
                ?: throw OpenRouterException(0, "Nano Banana 3 没有返回图片")
            val mediaType = first.stringOrNull("media_type")
            val inline = first.stringOrNull("b64_json")
            val remoteUrl = first.stringOrNull("url")
            val bytes = when {
                inline != null -> Base64.decode(inline, Base64.DEFAULT)
                remoteUrl != null -> downloadBytes(remoteUrl)
                else -> throw OpenRouterException(0, "Nano Banana 3 没有返回图片")
            }
            if (bytes.isEmpty()) throw OpenRouterException(0, "返回的图片内容为空")

            ImageResult(
                bytes = bytes,
                mimeType = mediaType,
                provider = res.header("X-Provider-Name"),
                generationId = res.header("X-Generation-Id") ?: root.stringOrNull("id"),
                costUsd = root.optJSONObject("usage")?.doubleOrNull("cost"),
            )
        }
    }

    private suspend fun downloadBytes(url: String): ByteArray {
        if (!url.startsWith("https://")) throw OpenRouterException(0, "生成结果地址不安全")
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        val response = http.newCall(request).await()
        response.use { res ->
            if (!res.isSuccessful) {
                throw OpenRouterException(0, "下载生成结果失败（HTTP ${res.code}）")
            }
            return res.body?.bytes() ?: throw OpenRouterException(0, "下载生成结果失败")
        }
    }

    private fun wrapPrompt(prompt: String): String =
        "请基于提供的参考图片进行编辑，严格遵循以下修改要求，并让未提及的主体特征、构图与细节保持自然一致：\n${prompt.trim()}"

    private fun parseHttpError(code: Int, body: String): OpenRouterException {
        val root = runCatching { JSONObject(body) }.getOrNull()
        val error = root?.opt("error")
        val errObject = error as? JSONObject
        val message = when (error) {
            is JSONObject -> error.stringOrNull("message")
            is String -> error
            else -> null
        } ?: root?.stringOrNull("message") ?: body.take(200).ifBlank { null }
        val limitSource = errObject?.optJSONObject("metadata")?.stringOrNull("limit_source")
        return OpenRouterException(code, message, limitSource)
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation {
            runCatching { cancel() }
        }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) {
                    continuation.resume(response)
                } else {
                    runCatching { response.close() }
                }
            }
        })
    }

    private fun JSONObject.stringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() }
    }

    private fun JSONObject.doubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        return runCatching { optDouble(key) }.getOrNull()?.takeIf { !it.isNaN() }
    }

    companion object {
        const val BASE_URL = "https://openrouter.ai/api/v1"
        private const val TAG = "NanoCam"
        private const val APP_TITLE = "NanoCam"
        private const val USER_AGENT = "NanoCam-Android/1.0"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
