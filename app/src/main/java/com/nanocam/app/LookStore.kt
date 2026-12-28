package com.nanocam.app

import android.content.Context
import java.io.File

data class SavedLut(
    val id: String,
    val name: String,
    val size: Int,
    val fileName: String,
)

/**
 * Custom .cube 3D LUT library. Imported LUTs are validated, then stored as plain
 * UTF-8 files under app-private files/luts so other apps cannot read them.
 */
class LookStore(context: Context) {
    private val dir = File(context.filesDir, "luts")

    fun listSaved(): List<SavedLut> {
        if (!dir.exists()) return emptyList()
        return dir.listFiles { file -> file.isFile && file.name.endsWith(".cube", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.mapNotNull { file -> runCatching { readMeta(file) }.getOrNull() }
            ?: emptyList()
    }

    fun importBytes(displayName: String, bytes: ByteArray): SavedLut {
        require(bytes.isNotEmpty()) { "LUT 文件为空" }
        require(bytes.size <= CubeLut.MAX_BYTES) { "LUT 文件超过 8 MB 限制" }
        val text = bytes.toString(Charsets.UTF_8)
        val cleanName = cleanDisplayName(displayName)
        val parsed = CubeLut.parseText(text, fallbackTitle = cleanName)
        dir.mkdirs()
        val id = "lut_${System.currentTimeMillis()}_${(1000..9999).random()}"
        val file = File(dir, "$id.cube")
        file.writeBytes(bytes)
        val name = parsed.title.takeIf { it.isNotBlank() && it != "自定义 LUT" } ?: cleanName
        return SavedLut(id = id, name = name, size = parsed.size, fileName = file.name)
    }

    fun load(id: String): CubeLut? {
        if (!SAFE_ID.matches(id)) return null
        val file = File(dir, "$id.cube")
        if (!file.exists()) return null
        return runCatching {
            CubeLut.parseText(file.readText(), fallbackTitle = id)
        }.getOrNull()
    }

    fun findSaved(id: String): SavedLut? = listSaved().firstOrNull { it.id == id }

    fun delete(id: String): Boolean {
        if (!SAFE_ID.matches(id)) return false
        return File(dir, "$id.cube").delete()
    }

    private fun readMeta(file: File): SavedLut {
        var title = ""
        var size = 0
        file.bufferedReader().useLines { lines ->
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.startsWith("TITLE", ignoreCase = true) && title.isEmpty()) {
                    title = trimmed.substring(5).trim().trim('"')
                } else if (trimmed.startsWith("LUT_3D_SIZE", ignoreCase = true)) {
                    size = trimmed.split(Regex("\\s+")).getOrNull(1)?.toIntOrNull() ?: 0
                    break
                }
            }
        }
        require(size in 2..CubeLut.MAX_SIZE) { "无效的 LUT" }
        val id = file.nameWithoutExtension
        return SavedLut(
            id = id,
            name = title.ifBlank { id },
            size = size,
            fileName = file.name,
        )
    }

    private fun cleanDisplayName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .removeSuffix(".cube").removeSuffix(".CUBE")
            .replace(Regex("[\\p{Cntrl}]"), " ")
            .trim()
            .take(40)
        return base.ifBlank { "自定义 LUT" }
    }

    companion object {
        private val SAFE_ID = Regex("^[A-Za-z0-9_\\-]{1,80}$")
    }
}
