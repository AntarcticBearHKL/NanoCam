package com.nanocam.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Local, self-contained creation history. Every artwork owns a folder containing
 * its source image, full-resolution result and metadata. Nothing is uploaded
 * anywhere except the single reference image sent to OpenRouter when generating.
 */
class WorkStore(context: Context) {
    private val filesDir: File = context.filesDir
    private val worksDir: File = File(filesDir, "works")
    private val capturesDir: File = File(filesDir, "captures")
    private val indexFile: File = File(filesDir, "works.json")

    fun load(): List<Artwork> {
        worksDir.mkdirs()
        val parsed = mutableListOf<Artwork>()
        if (indexFile.exists()) {
            runCatching {
                val root = JSONObject(indexFile.readText())
                val array = root.optJSONArray("works") ?: JSONArray()
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val artwork = fromJson(item)
                    if (File(artwork.resultPath).exists()) parsed += artwork
                }
            }
        }
        val sorted = parsed.distinctBy { it.id }.sortedByDescending { it.createdAt }

        // Remove folders that are no longer part of the index.
        val known = sorted.map { it.id }.toSet()
        worksDir.listFiles()?.forEach { child ->
            if (child.isDirectory && child.name !in known) {
                runCatching { child.deleteRecursively() }
            }
        }
        // Draft captures do not survive a process restart.
        runCatching { capturesDir.listFiles()?.forEach { it.delete() } }
        return sorted.take(MAX_WORKS)
    }

    /**
     * Persists the index after trimming to the newest [MAX_WORKS] entries and
     * deleting folders of dropped artworks. Returns the retained list.
     */
    fun save(works: List<Artwork>): List<Artwork> {
        worksDir.mkdirs()
        val retained = works.sortedByDescending { it.createdAt }.take(MAX_WORKS)
        val keep = retained.map { it.id }.toSet()
        worksDir.listFiles()?.forEach { child ->
            if (child.isDirectory && child.name !in keep) {
                runCatching { child.deleteRecursively() }
            }
        }
        val array = JSONArray()
        retained.forEach { array.put(toJson(it)) }
        val root = JSONObject()
            .put("version", 1)
            .put("works", array)
        val tmp = File(filesDir, "works.json.tmp")
        tmp.writeText(root.toString())
        if (indexFile.exists()) indexFile.delete()
        if (!tmp.renameTo(indexFile)) {
            tmp.copyTo(indexFile, overwrite = true)
            tmp.delete()
        }
        return retained
    }

    fun newArtworkDir(id: String): File {
        val dir = File(worksDir, id)
        dir.mkdirs()
        return dir
    }

    fun newCaptureFile(): File {
        capturesDir.mkdirs()
        return File(capturesDir, "src_${System.currentTimeMillis()}_${(1000..9999).random()}.jpg")
    }

    fun workDir(id: String): File = File(worksDir, id)

    private fun toJson(a: Artwork): JSONObject = JSONObject()
        .put("id", a.id)
        .put("createdAt", a.createdAt)
        .put("sourcePath", a.sourcePath)
        .put("resultPath", a.resultPath)
        .put("mimeType", a.mimeType)
        .put("prompt", a.prompt)
        .put("presetId", a.presetId ?: JSONObject.NULL)
        .put("presetLabel", a.presetLabel ?: JSONObject.NULL)
        .put("resolution", a.resolution)
        .put("aspectRatio", a.aspectRatio ?: JSONObject.NULL)
        .put("provider", a.provider ?: JSONObject.NULL)
        .put("generationId", a.generationId ?: JSONObject.NULL)
        .put("costUsd", a.costUsd ?: JSONObject.NULL)
        .put("elapsedMs", a.elapsedMs)
        .put("savedToGallery", a.savedToGallery)
        .put("parentId", a.parentId ?: JSONObject.NULL)

    private fun fromJson(o: JSONObject): Artwork = Artwork(
        id = o.getString("id"),
        createdAt = o.optLong("createdAt"),
        sourcePath = o.optString("sourcePath"),
        resultPath = o.optString("resultPath"),
        mimeType = o.optString("mimeType", "image/png"),
        prompt = o.optString("prompt"),
        presetId = o.stringOrNull("presetId"),
        presetLabel = o.stringOrNull("presetLabel"),
        resolution = o.optString("resolution", DEFAULT_RESOLUTION),
        aspectRatio = o.stringOrNull("aspectRatio"),
        provider = o.stringOrNull("provider"),
        generationId = o.stringOrNull("generationId"),
        costUsd = o.doubleOrNull("costUsd"),
        elapsedMs = o.optLong("elapsedMs"),
        savedToGallery = o.optBoolean("savedToGallery", false),
        parentId = o.stringOrNull("parentId"),
    )

    private fun JSONObject.stringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() }
    }

    private fun JSONObject.doubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        return runCatching { optDouble(key) }.getOrNull()?.takeIf { !it.isNaN() }
    }

    companion object {
        const val MAX_WORKS = 24

        fun mimeToExtension(mime: String): String = when (mime.lowercase()) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/webp" -> "webp"
            "image/png" -> "png"
            else -> "png"
        }

        fun extensionOf(path: String): String = path.substringAfterLast('.', "jpg").lowercase()
    }
}
