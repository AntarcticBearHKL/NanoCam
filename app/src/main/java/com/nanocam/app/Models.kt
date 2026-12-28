package com.nanocam.app

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

const val OPENROUTER_MODEL = "google/gemini-nano-banana-3"
const val OPENROUTER_MODEL_LABEL = "Nano Banana 3"
const val DEFAULT_RESOLUTION = "1K"

data class AppConfig(
    val apiKey: String = "",
)

enum class ConnStatus { NO_KEY, CHECKING, CONNECTED, FAILED }

data class ApiConnection(
    val status: ConnStatus = ConnStatus.NO_KEY,
    val message: String? = null,
    val limitRemaining: Double? = null,
)

sealed interface Screen {
    data object Camera : Screen
    data object Works : Screen
    data object Studio : Screen
    data object Darkroom : Screen
    data object Coach : Screen
}

data class DarkroomSession(
    /** Image being graded (result for a finished artwork, otherwise the source). */
    val basePath: String,
    /** Original source kept in the new graded artwork folder. */
    val originalSourcePath: String,
    /** Artwork the grading started from, when opened from a finished result. */
    val sourceWork: Artwork? = null,
    val suggestedResolution: String = DEFAULT_RESOLUTION,
    val suggestedAspectRatio: String? = null,
)

data class AgentBridgeStatus(
    val enabled: Boolean = true,
    val running: Boolean = false,
    val port: Int = 0,
    val token: String = "",
    val tools: Int = 0,
    val error: String? = null,
) {
    val url: String get() = if (port > 0) "http://127.0.0.1:$port/mcp" else ""
}

data class Artwork(
    val id: String,
    val createdAt: Long,
    val sourcePath: String,
    val resultPath: String,
    val mimeType: String,
    val prompt: String,
    val presetId: String? = null,
    val presetLabel: String? = null,
    val resolution: String = DEFAULT_RESOLUTION,
    val aspectRatio: String? = null,
    val provider: String? = null,
    val generationId: String? = null,
    val costUsd: Double? = null,
    val elapsedMs: Long = 0L,
    val savedToGallery: Boolean = false,
    val parentId: String? = null,
)

enum class StudioPhase { EDITING, GENERATING, DONE }

data class GenFailure(
    val title: String,
    val detail: String? = null,
    val goToSettings: Boolean = false,
)

data class StudioState(
    val sourcePath: String,
    val prompt: String = "",
    val presetId: String? = null,
    val resolution: String = DEFAULT_RESOLUTION,
    val aspectRatio: String? = null,
    val phase: StudioPhase = StudioPhase.EDITING,
    val result: Artwork? = null,
    val error: GenFailure? = null,
    val continuedFrom: String? = null,
    val parentId: String? = null,
    val returnTo: Screen = Screen.Camera,
    val compareOriginal: Boolean = false,
    val startedAt: Long = 0L,
)

data class AppUiState(
    val screen: Screen = Screen.Camera,
    val studio: StudioState? = null,
    val darkroom: DarkroomSession? = null,
    val works: List<Artwork> = emptyList(),
    val savedLuts: List<SavedLut> = emptyList(),
    val config: AppConfig = AppConfig(),
    val connection: ApiConnection = ApiConnection(),
    val preparingPhoto: Boolean = false,
    val savingWorkId: String? = null,
    val darkroomExporting: Boolean = false,
    val settingsOpen: Boolean = false,
    val agent: AgentBridgeStatus = AgentBridgeStatus(),
)

data class Preset(
    val id: String,
    val label: String,
    val emoji: String,
    val prompt: String,
)

val PRESETS = listOf(
    Preset(
        id = "anime",
        label = "日系动漫",
        emoji = "🌸",
        prompt = "把整张照片转换成日系动漫电影画面：干净细腻的线条、通透的光影、柔和的色彩，保留人物五官特征、姿势、服装和原有构图。",
    ),
    Preset(
        id = "figure",
        label = "3D 手办",
        emoji = "🧸",
        prompt = "把照片中的主体变成一个精致的 3D 收藏级手办，保留原有姿势、服装和标志性特征，放在透明亚克力底座上，背景是柔和的桌面摄影棚。",
    ),
    Preset(
        id = "cyberpunk",
        label = "赛博朋克",
        emoji = "🌃",
        prompt = "把场景改造成雨夜赛博朋克都市：霓虹灯牌、湿润路面的反光、青蓝与洋红冷暖对比光，保留主体外貌、服装和构图。",
    ),
    Preset(
        id = "oil",
        label = "厚涂油画",
        emoji = "🖼️",
        prompt = "把整张照片重绘成厚涂油画风格：清晰可见的笔触和画布肌理、浓郁有层次的色彩，保留主体、构图和光影关系。",
    ),
    Preset(
        id = "film",
        label = "复古胶片",
        emoji = "🎞️",
        prompt = "把照片调成 90 年代复古胶片质感：细腻颗粒、温暖高光、略微褪色的青绿色暗部，真实自然，不改变主体和场景内容。",
    ),
    Preset(
        id = "watercolor",
        label = "水彩手账",
        emoji = "🖌️",
        prompt = "把照片转换成清透的旅行手账水彩插画：轻盈晕染、纸张纹理、柔和留白与手绘线条，保留主体特征和构图。",
    ),
    Preset(
        id = "pixel",
        label = "像素游戏",
        emoji = "👾",
        prompt = "把照片转换成 16-bit 复古像素艺术游戏画面：清晰的像素块、有限而鲜明的调色板、精细的光影层次，保留主体轮廓与构图。",
    ),
    Preset(
        id = "cinema",
        label = "电影剧照",
        emoji = "🎬",
        prompt = "把照片重新打光成电影剧照：柔和而有方向的暖色主光、冷色环境补光、浅景深、细腻的胶片色彩，主体清晰突出，保留人物特征。",
    ),
    Preset(
        id = "studio",
        label = "换棚拍背景",
        emoji = "📸",
        prompt = "保持画面中的主体完全不变，把它自然地放进干净明亮、有柔和窗光的极简摄影棚背景中，补全真实的接触阴影和反光。",
    ),
    Preset(
        id = "cleanup",
        label = "去除路人",
        emoji = "🧹",
        prompt = "移除照片背景里的所有路人和杂乱物体，只保留画面主体与干净的场景，自然补全被遮挡的背景，不改变主体。",
    ),
)

val RESOLUTIONS = listOf(
    "1K" to "1K 快速",
    "2K" to "2K 高清",
    "4K" to "4K 超清",
)

val ASPECT_RATIOS = listOf(
    "1:1",
    "3:4",
    "4:5",
    "2:3",
    "16:9",
    "9:16",
    "4:3",
    "3:2",
)

fun presetById(id: String?): Preset? = PRESETS.firstOrNull { it.id == id }

fun formatUsd(value: Double): String {
    if (value <= 0.0) return "$0"
    return if (value >= 1.0) {
        "$" + String.format(Locale.US, "%.2f", value)
    } else {
        "$" + String.format(Locale.US, "%.3f", value).trimEnd('0').trimEnd('.')
    }
}

fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000.0).coerceAtLeast(0.0)
    return if (totalSeconds < 60) {
        String.format(Locale.US, "%.1f 秒", totalSeconds)
    } else {
        val minutes = (totalSeconds / 60).toInt()
        val seconds = (totalSeconds % 60).roundToInt()
        "${minutes} 分 ${seconds} 秒"
    }
}

fun formatRelativeTime(timestamp: Long, now: Long = System.currentTimeMillis()): String {
    val diff = (now - timestamp).coerceAtLeast(0L)
    val minutes = diff / 60_000L
    val hours = diff / 3_600_000L
    val days = diff / 86_400_000L
    return when {
        minutes < 1 -> "刚刚"
        minutes < 60 -> "${minutes} 分钟前"
        hours < 24 -> "${hours} 小时前"
        days < 2 -> "昨天"
        days < 7 -> "${days} 天前"
        else -> SimpleDateFormat("M月d日", Locale.CHINA).format(Date(timestamp))
    }
}
