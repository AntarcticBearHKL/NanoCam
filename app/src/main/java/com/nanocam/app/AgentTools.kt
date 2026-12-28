package com.nanocam.app

import android.app.Application
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class AgentToolSpec(
    val name: String,
    val title: String,
    val description: String,
    val inputSchema: JSONObject,
    val handler: suspend (AgentToolRegistry, JSONObject) -> JSONObject,
)

class AgentToolRegistry(
    private val app: Application,
    val viewModel: NanoCamViewModel,
) {
    val tools: List<AgentToolSpec> get() = SPECS

    suspend fun call(name: String, arguments: JSONObject?): JSONObject {
        val tool = SPECS.firstOrNull { it.name == name }
            ?: throw AgentToolException("未知工具：$name")
        val args = arguments ?: JSONObject()
        return try {
            tool.handler(this, args)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            when (t) {
                is AgentToolException -> throw t
                is IllegalArgumentException -> throw AgentToolException(t.message ?: "参数不合法")
                else -> throw AgentToolException(t.message ?: t.javaClass.simpleName)
            }
        }
    }

    companion object {
        fun toolCount(): Int = SPECS.size

        private val SCREEN_NAMES = listOf("camera", "works", "studio", "darkroom", "coach", "settings")

        private fun buildSpecs(): List<AgentToolSpec> {
            // -----------------------------------------------------------------
            // Schema helpers
            // -----------------------------------------------------------------
            fun str(desc: String, enum: List<String>? = null, default: String? = null): JSONObject {
                val o = JSONObject().put("type", "string").put("description", desc)
                if (enum != null) o.put("enum", JSONArray(enum))
                if (default != null) o.put("default", default)
                return o
            }
            fun num(desc: String, min: Double? = null, max: Double? = null, default: Double? = null): JSONObject {
                val o = JSONObject().put("type", "number").put("description", desc)
                if (min != null) o.put("minimum", min)
                if (max != null) o.put("maximum", max)
                if (default != null) o.put("default", default)
                return o
            }
            fun integer(desc: String, min: Int? = null, max: Int? = null, default: Int? = null): JSONObject {
                val o = JSONObject().put("type", "integer").put("description", desc)
                if (min != null) o.put("minimum", min)
                if (max != null) o.put("maximum", max)
                if (default != null) o.put("default", default)
                return o
            }
            fun bool(desc: String, default: Boolean? = null): JSONObject {
                val o = JSONObject().put("type", "boolean").put("description", desc)
                if (default != null) o.put("default", default)
                return o
            }
            fun obj(desc: String, props: JSONObject): JSONObject =
                JSONObject().put("type", "object").put("description", desc).put("properties", props)
            fun schema(props: JSONObject, required: List<String> = emptyList()): JSONObject {
                val o = JSONObject().put("type", "object").put("properties", props).put("additionalProperties", true)
                if (required.isNotEmpty()) o.put("required", JSONArray().apply { required.forEach { put(it) } })
                return o
            }

            val noArgs = schema(JSONObject())
            val overlayProps = JSONObject()
                .put("histogram", bool("显示实时直方图"))
                .put("zebra", bool("过曝提示（高亮标黄）"))
                .put("peaking", bool("峰值对焦（合焦边缘标绿）"))
                .put("grid", bool("3×3 构图网格"))
                .put("level", bool("水平仪"))
            val adjustProps = JSONObject()
                .put("exposureEv", num("曝光补偿，-2..2 EV", -2.0, 2.0))
                .put("contrast", num("对比度，-1..1", -1.0, 1.0))
                .put("highlights", num("高光，-1..1（正=提亮，负=压暗）", -1.0, 1.0))
                .put("shadows", num("阴影，-1..1（正=提亮，负=加深）", -1.0, 1.0))
                .put("saturation", num("饱和度，-1..1", -1.0, 1.0))
                .put("temperature", num("色温，-1..1（负=冷，正=暖）", -1.0, 1.0))
                .put("tint", num("色调，-1..1（负=绿，正=品红）", -1.0, 1.0))
                .put("fade", num("褪色（抬黑位），0..1", 0.0, 1.0))
                .put("vignette", num("暗角，0..1", 0.0, 1.0))
                .put("grain", num("颗粒，0..1", 0.0, 1.0))

            return listOf(
                AgentToolSpec(
                    name = "app.state",
                    title = "NanoCam 状态",
                    description = "查看 NanoCam 当前界面、OpenRouter 配置、作品数量、LUT 数量、Studio 状态，以及相机（若已打开）的镜头/闪光灯/变焦/专业参数/能力。",
                    inputSchema = noArgs,
                    handler = { reg, _ -> toolAppState(reg) },
                ),
                AgentToolSpec(
                    name = "app.open",
                    title = "打开页面",
                    description = "在 NanoCam 内部切换到指定页面：camera / works / studio / darkroom / coach / settings。要使用 camera.* 工具前请先让 NanoCam 显示在前台并调用 app.open({screen:'camera'})。注意：Android 禁止后台应用直接弹出界面；若 App 在后台，本工具仍会返回 warning 且 cameraPreviewActive=false，此时请由代理端发送 VIEW Intent 深链 nanocam://open?screen=camera（电脑端：adb shell am start -a android.intent.action.VIEW -d \"nanocam://open?screen=camera\"）。",
                    inputSchema = schema(
                        JSONObject().put("screen", str("目标页面", SCREEN_NAMES)),
                        listOf("screen"),
                    ),
                    handler = { reg, args ->
                        val screen = args.optString("screen").trim().lowercase()
                        if (screen !in SCREEN_NAMES) throw AgentToolException("screen 仅支持 ${SCREEN_NAMES.joinToString("/")}")
                        reg.viewModel.agentOpenScreen(screen)
                        var cameraReady = false
                        if (screen == "camera") {
                            delay(450)
                            var waited = 0
                            while (waited < 20 && reg.viewModel.cameraBackend == null) {
                                delay(100)
                                waited++
                            }
                            cameraReady = reg.viewModel.cameraBackend != null
                        }
                        val stateJson = toolAppState(reg)
                        val cameraPreviewActive = stateJson.optJSONObject("camera")?.optBoolean("previewActive") == true
                        JSONObject()
                            .put("ok", true)
                            .put("screen", screen)
                            .put("cameraReady", cameraReady)
                            .put("cameraPreviewActive", cameraPreviewActive)
                            .put(
                                "warning",
                                if (screen == "camera" && !cameraPreviewActive) {
                                    "NanoCam 尚未在前台显示相机预览（可能应用在后台，Android 限制后台弹出 Activity）。请由代理端打开深链 nanocam://open?screen=camera，或电脑端执行 adb shell am start -a android.intent.action.VIEW -d \"nanocam://open?screen=camera\" 后重试。"
                                } else {
                                    JSONObject.NULL
                                },
                            )
                            .put("state", stateJson)
                    },
                ),

                // -------------------------------------------------------------
                // Camera
                // -------------------------------------------------------------
                AgentToolSpec(
                    name = "camera.status",
                    title = "相机状态与能力",
                    description = "读取当前相机的镜头、闪光灯、变焦、是否正在准备/拍摄、专业参数（ISO/快门/对焦/白平衡/辅助显示）以及设备 Camera2 能力（是否支持手动曝光/对焦、ISO/快门范围、白平衡模式、RAW 硬件能力、硬件等级）。",
                    inputSchema = noArgs,
                    handler = { reg, _ -> requireCamera(reg).status() },
                ),
                AgentToolSpec(
                    name = "camera.configure",
                    title = "配置相机",
                    description = "调整镜头、闪光灯、变焦或取景辅助（直方图/过曝提示/峰值对焦/网格/水平仪）。只需传要修改的字段。镜头切换会重置手动曝光与手动对焦为自动。",
                    inputSchema = schema(
                        JSONObject()
                            .put("lens", str("镜头", listOf("back", "front")))
                            .put("flash", str("闪光灯", listOf("off", "auto", "on")))
                            .put("zoom", num("变焦倍率，1.0 到设备最大值", 1.0, 20.0))
                            .put("overlays", obj("取景辅助开关（任意子集）", overlayProps)),
                    ),
                    handler = { reg, args ->
                        withContext(Dispatchers.Main.immediate) {
                            requireCamera(reg).configure(args)
                        }
                    },
                ),
                AgentToolSpec(
                    name = "camera.set_pro",
                    title = "设置专业参数",
                    description = "手动曝光/对焦/白平衡。iso 传整数或 \"auto\"；shutter 传 \"1/125\"、\"0.008\"、\"8ms\" 或 \"auto\"；focus 传 \"auto\"、\"infinity\" 或屈光度数值（1/焦距米，0=无限远）；white_balance 传 auto/daylight/cloudy/tungsten/fluorescent/shade；reset=true 恢复自动。传 iso 或 shutter 任一数值即进入手动曝光；不传的字段保持当前值。设备不支持时会返回明确错误。",
                    inputSchema = schema(
                        JSONObject()
                            .put(
                                "iso",
                                JSONObject().put("description", "ISO 整数，或 \"auto\"")
                                    .put("type", JSONArray().put("integer").put("string")),
                            )
                            .put(
                                "shutter",
                                JSONObject().put("description", "快门：\"1/125\"、\"0.008\"、\"8ms\"、秒数，或 \"auto\"")
                                    .put("type", JSONArray().put("string").put("number")),
                            )
                            .put(
                                "focus",
                                JSONObject().put("description", "\"auto\"、\"infinity\" 或屈光度数值（0=无限远）")
                                    .put("type", JSONArray().put("string").put("number")),
                            )
                            .put("white_balance", str("白平衡预设", listOf("auto", "daylight", "cloudy", "tungsten", "fluorescent", "shade")))
                            .put("reset", bool("true = 恢复自动曝光/自动对焦/自动白平衡（保留取景辅助开关）")),
                    ),
                    handler = { reg, args ->
                        withContext(Dispatchers.Main.immediate) {
                            requireCamera(reg).setPro(args)
                        }
                    },
                ),
                AgentToolSpec(
                    name = "camera.capture",
                    title = "拍照",
                    description = "按快门拍照，等待照片归一化并进入 Studio 编辑界面，返回新照片在应用私有目录中的 sourcePath。随后可调用 ai.edit 或 looks.apply（不传 workId 时部分工具默认最新作品，但刚拍的照片可先 ai.edit）。",
                    inputSchema = noArgs,
                    handler = { reg, _ ->
                        withContext(Dispatchers.Main.immediate) {
                            requireCamera(reg).capture()
                        }
                    },
                ),

                // -------------------------------------------------------------
                // AI editing
                // -------------------------------------------------------------
                AgentToolSpec(
                    name = "ai.presets",
                    title = "AI 改图预设",
                    description = "列出 Nano Banana 3 改图预设（id、名称、emoji、提示词）。",
                    inputSchema = noArgs,
                    handler = { _, _ ->
                        JSONObject().put(
                            "presets",
                            JSONArray().apply {
                                PRESETS.forEach { put(JSONObject().put("id", it.id).put("label", it.label).put("emoji", it.emoji).put("prompt", it.prompt)) }
                            },
                        )
                    },
                ),
                AgentToolSpec(
                    name = "ai.edit",
                    title = "Nano Banana 3 改图",
                    description = "调用 OpenRouter 的 Nano Banana 3 对作品/图片进行 AI 编辑（通常 10–90 秒，可能产生费用）。可用 prompt 或 presetId；不传 workId/sourcePath 时默认用最新作品的结果图；useOriginal=true 改用其原始图。成功后返回新作品（含 id 与 resultPath），界面会停在 Studio 的结果页。",
                    inputSchema = schema(
                        JSONObject()
                            .put("prompt", str("改图提示词；不传则使用 presetId 对应提示词"))
                            .put("presetId", str("预设 id，可先调用 ai.presets", PRESETS.map { it.id }))
                            .put("workId", str("要编辑的作品 id（默认最新作品）"))
                            .put("sourcePath", str("NanoCam 应用私有目录内的图片路径（可选）"))
                            .put("useOriginal", bool("true = 使用所选作品的原始图而不是成片", false))
                            .put("resolution", str("输出清晰度", listOf("1K", "2K", "4K"), "1K"))
                            .put("aspectRatio", str("画幅；不传或 auto/original 保留原画幅", listOf("auto", "original") + ASPECT_RATIOS)),
                    ),
                    handler = { reg, args ->
                        val artwork = reg.viewModel.agentEdit(
                            workId = args.optString("workId").takeIf { it.isNotBlank() },
                            sourcePath = args.optString("sourcePath").takeIf { it.isNotBlank() },
                            useOriginal = args.optBoolean("useOriginal", false),
                            prompt = args.optString("prompt").takeIf { it.isNotBlank() },
                            presetId = args.optString("presetId").takeIf { it.isNotBlank() },
                            resolution = args.optString("resolution").takeIf { it.isNotBlank() },
                            aspectRatio = args.optString("aspectRatio").takeIf { it.isNotBlank() },
                        )
                        JSONObject()
                            .put("ok", true)
                            .put("message", "Nano Banana 3 改图完成")
                            .put("artwork", artworkJson(artwork))
                            .put("hint", "可以调用 looks.apply 继续在暗房调色，或 works.export 保存到系统相册")
                    },
                ),
                AgentToolSpec(
                    name = "ai.cancel",
                    title = "取消 AI 生成",
                    description = "取消正在进行的 Nano Banana 3 生成任务。",
                    inputSchema = noArgs,
                    handler = { reg, _ ->
                        withContext(Dispatchers.Main.immediate) { reg.viewModel.cancelGeneration() }
                        JSONObject().put("ok", true)
                    },
                ),

                // -------------------------------------------------------------
                // Works
                // -------------------------------------------------------------
                AgentToolSpec(
                    name = "works.list",
                    title = "作品列表",
                    description = "列出 NanoCam 本地作品历史（最新在前），包含 id、提示词、原始/成片路径、清晰度、画幅、保存状态与费用。",
                    inputSchema = schema(JSONObject().put("limit", integer("最多返回数量（1–24）", 1, 24, 24))),
                    handler = { reg, args ->
                        val limit = args.optInt("limit", 24).coerceIn(1, 24)
                        val works = reg.viewModel.ui.value.works.take(limit)
                        JSONObject()
                            .put("count", reg.viewModel.ui.value.works.size)
                            .put("works", JSONArray().apply { works.forEach { put(artworkJson(it)) } })
                    },
                ),
                AgentToolSpec(
                    name = "works.get",
                    title = "作品详情",
                    description = "按作品 id 获取完整元数据。",
                    inputSchema = schema(JSONObject().put("workId", str("作品 id")), listOf("workId")),
                    handler = { reg, args ->
                        val id = args.optString("workId")
                        val work = reg.viewModel.ui.value.works.firstOrNull { it.id == id }
                            ?: throw AgentToolException("找不到作品：$id")
                        JSONObject().put("artwork", artworkJson(work))
                    },
                ),
                AgentToolSpec(
                    name = "works.open",
                    title = "在 Studio 打开作品",
                    description = "把指定作品加载到 Studio 结果页（相机/作品页均可调用）。",
                    inputSchema = schema(JSONObject().put("workId", str("作品 id")), listOf("workId")),
                    handler = { reg, args ->
                        val work = reg.viewModel.agentOpenWork(args.optString("workId"))
                        JSONObject().put("ok", true).put("screen", "studio").put("artwork", artworkJson(work))
                    },
                ),
                AgentToolSpec(
                    name = "works.export",
                    title = "保存到系统相册",
                    description = "把指定作品的成片导出到系统相册 Pictures/NanoCam，并标记为已保存。",
                    inputSchema = schema(JSONObject().put("workId", str("作品 id")), listOf("workId")),
                    handler = { reg, args ->
                        val work = reg.viewModel.agentExportWork(args.optString("workId"))
                        JSONObject()
                            .put("ok", true)
                            .put("location", "Pictures/NanoCam")
                            .put("artwork", artworkJson(work))
                    },
                ),

                // -------------------------------------------------------------
                // Darkroom / film looks / LUT
                // -------------------------------------------------------------
                AgentToolSpec(
                    name = "looks.list",
                    title = "风格 / LUT 列表",
                    description = "列出暗房内置胶片风格（id、名称、分组、说明）和已导入的自定义 .cube LUT（apply 时使用 \"lut:<lutId>\"）。",
                    inputSchema = noArgs,
                    handler = { reg, _ ->
                        val looks = JSONArray()
                        FilmLooks.ALL.forEach { look ->
                            looks.put(
                                JSONObject()
                                    .put("id", look.id)
                                    .put("name", look.name)
                                    .put("group", look.group)
                                    .put("tagline", look.tagline)
                                    .put("type", "builtin"),
                            )
                        }
                        reg.viewModel.ui.value.savedLuts.forEach { saved ->
                            looks.put(
                                JSONObject()
                                    .put("id", "lut:${saved.id}")
                                    .put("lutId", saved.id)
                                    .put("name", saved.name)
                                    .put("group", "自定义 LUT")
                                    .put("tagline", "3D LUT ${saved.size}³")
                                    .put("type", "lut"),
                            )
                        }
                        JSONObject().put("looks", looks)
                    },
                ),
                AgentToolSpec(
                    name = "looks.import_lut",
                    title = "导入 .cube LUT",
                    description = "导入一个 3D .cube LUT（base64 文本内容，≤ 8 MB，LUT_3D_SIZE 2–65）。导入后可把它作为 lookId=\"lut:<id>\" 用于 looks.apply。",
                    inputSchema = schema(
                        JSONObject()
                            .put("fileName", str("显示文件名，如 kodak_portra.cube"))
                            .put("base64", str("整个 .cube 文件内容的 Base64 编码")),
                        listOf("fileName", "base64"),
                    ),
                    handler = { reg, args ->
                        val fileName = args.optString("fileName").ifBlank { "custom.cube" }
                        val base64 = args.optString("base64")
                        if (base64.isBlank()) throw AgentToolException("base64 不能为空")
                        val saved = reg.viewModel.agentImportLut(fileName, base64)
                        JSONObject()
                            .put("ok", true)
                            .put(
                                "lut",
                                JSONObject()
                                    .put("id", "lut:${saved.id}")
                                    .put("lutId", saved.id)
                                    .put("name", saved.name)
                                    .put("size", saved.size),
                            )
                    },
                ),
                AgentToolSpec(
                    name = "looks.apply",
                    title = "暗房胶片 / LUT 调色",
                    description = "对作品成片（默认最新作品）或应用私有目录图片做非破坏性调色，生成一个新作品（JPEG，原图保留）。选择内置 lookId（none 表示只用手动调整）或 lutId；intensity 为风格强度 0–1；adjustments 可做曝光/对比/高光/阴影/饱和/色温/色调/褪色/暗角/颗粒。返回新作品。",
                    inputSchema = schema(
                        JSONObject()
                            .put("workId", str("要调色的作品 id（默认最新作品）"))
                            .put("sourcePath", str("NanoCam 私有目录内的图片路径（可选，优先于 workId 默认值）"))
                            .put("lookId", str("内置风格 id（none 为不套风格，完整列表见 looks.list，如 warm-film / teal-orange / mono-silver）或 \"lut:<lutId>\""))
                            .put("lutId", str("已导入 LUT 的 id（等价于 lookId=\"lut:<id>\"）"))
                            .put("intensity", num("风格强度 0–1", 0.0, 1.0, 1.0))
                            .put("adjustments", obj("手动调整（任意子集）", adjustProps)),
                    ),
                    handler = { reg, args ->
                        val adj = parseAdjustments(args.optJSONObject("adjustments"))
                        val intensity = numberArg(args, "intensity", 1f)
                        val artwork = reg.viewModel.agentApplyLook(
                            workId = args.optString("workId").takeIf { it.isNotBlank() },
                            sourcePath = args.optString("sourcePath").takeIf { it.isNotBlank() },
                            lookId = args.optString("lookId").takeIf { it.isNotBlank() },
                            lutId = args.optString("lutId").takeIf { it.isNotBlank() },
                            intensity = intensity,
                            adjustments = adj,
                        )
                        JSONObject()
                            .put("ok", true)
                            .put("message", "暗房调色完成，已生成新作品")
                            .put("artwork", artworkJson(artwork))
                    },
                ),

                // -------------------------------------------------------------
                // Coach
                // -------------------------------------------------------------
                AgentToolSpec(
                    name = "coach.topics",
                    title = "摄影课程目录",
                    description = "列出 NanoCam 摄影学院的主题（id、标题、简介、分类、预计阅读分钟数）。",
                    inputSchema = noArgs,
                    handler = { _, _ ->
                        JSONObject().put(
                            "topics",
                            JSONArray().apply {
                                CoachContent.topics.forEach {
                                    put(
                                        JSONObject()
                                            .put("id", it.id)
                                            .put("title", it.title)
                                            .put("subtitle", it.subtitle)
                                            .put("category", it.category)
                                            .put("readMinutes", it.readMinutes),
                                    )
                                }
                            },
                        )
                    },
                ),
                AgentToolSpec(
                    name = "coach.read",
                    title = "阅读课程",
                    description = "按 topicId 阅读一节摄影/摄像课程正文与练习建议。",
                    inputSchema = schema(JSONObject().put("topicId", str("课程 id，可先调用 coach.topics")), listOf("topicId")),
                    handler = { _, args ->
                        val id = args.optString("topicId")
                        val topic = CoachContent.topic(id) ?: throw AgentToolException("找不到课程：$id")
                        JSONObject()
                            .put("id", topic.id)
                            .put("title", topic.title)
                            .put("category", topic.category)
                            .put("body", topic.body)
                            .put("practice", topic.practice)
                    },
                ),
                AgentToolSpec(
                    name = "coach.recipes",
                    title = "场景拍摄配方",
                    description = "获取所有场景配方，或按 scene（如 portrait / night / landscape / water / action / food / talking-head / vlog）筛选一个配方。",
                    inputSchema = schema(JSONObject().put("scene", str("可选：场景 id 或关键词，如 night / 夜景 / portrait"))),
                    handler = { _, args ->
                        val scene = args.optString("scene").takeIf { it.isNotBlank() }
                        val list = if (scene == null) CoachContent.recipes else listOfNotNull(CoachContent.recipe(scene))
                        if (list.isEmpty()) throw AgentToolException("没有找到场景配方：$scene")
                        JSONObject().put(
                            "recipes",
                            JSONArray().apply {
                                list.forEach { recipe ->
                                    val settings = JSONObject()
                                    recipe.settings.forEach { (k, v) -> settings.put(k, v) }
                                    put(
                                        JSONObject()
                                            .put("id", recipe.id)
                                            .put("scene", recipe.scene)
                                            .put("title", recipe.title)
                                            .put("summary", recipe.summary)
                                            .put("settings", settings)
                                            .put("steps", JSONArray().apply { recipe.steps.forEach { put(it) } })
                                            .put("warning", recipe.warning ?: JSONObject.NULL),
                                    )
                                }
                            },
                        )
                    },
                ),
                AgentToolSpec(
                    name = "coach.plan",
                    title = "四周训练计划",
                    description = "获取 NanoCam 摄影学院的四周练习计划。",
                    inputSchema = noArgs,
                    handler = { _, _ ->
                        JSONObject().put(
                            "weeks",
                            JSONArray().apply {
                                CoachContent.plan.forEach { week ->
                                    put(
                                        JSONObject()
                                            .put("week", week.week)
                                            .put("title", week.title)
                                            .put("goal", week.goal)
                                            .put("exercises", JSONArray().apply { week.exercises.forEach { put(it) } }),
                                    )
                                }
                            },
                        )
                    },
                ),
            )
        }

        val SPECS: List<AgentToolSpec> by lazy { buildSpecs() }

        private suspend fun requireCamera(reg: AgentToolRegistry): CameraAgentBackend {
            return reg.viewModel.cameraBackend
                ?: throw AgentToolException("相机页面未打开，请先调用 app.open({\"screen\":\"camera\"})")
        }

        private suspend fun toolAppState(reg: AgentToolRegistry): JSONObject {
            val state = reg.viewModel.ui.value
            val camera = reg.viewModel.cameraBackend?.let { backend ->
                runCatching { withContext(Dispatchers.Main.immediate) { backend.status() } }.getOrNull()
            }
            val studio = state.studio
            val result = JSONObject()
                .put("app", "NanoCam")
                .put("version", "1.1.0")
                .put("screen", screenName(state.screen))
                .put("apiKeyConfigured", state.config.apiKey.isNotBlank())
                .put("connection", state.connection.status.name.lowercase())
                .put("worksCount", state.works.size)
                .put("latestWorkId", state.works.firstOrNull()?.id ?: JSONObject.NULL)
                .put("savedLuts", state.savedLuts.size)
                .put(
                    "agentBridge",
                    JSONObject()
                        .put("enabled", state.agent.enabled)
                        .put("running", state.agent.running)
                        .put("port", state.agent.port)
                        .put("url", state.agent.url)
                        .put("tools", state.agent.tools),
                )
                .put("camera", camera ?: JSONObject.NULL)
            if (studio != null) {
                result.put(
                    "studio",
                    JSONObject()
                        .put("sourcePath", studio.sourcePath)
                        .put("prompt", studio.prompt)
                        .put("phase", studio.phase.name.lowercase())
                        .put("resultId", studio.result?.id ?: JSONObject.NULL)
                        .put("resolution", studio.resolution)
                        .put("aspectRatio", studio.aspectRatio ?: JSONObject.NULL),
                )
            }
            if (state.darkroom != null) {
                result.put(
                    "darkroom",
                    JSONObject()
                        .put("basePath", state.darkroom.basePath)
                        .put("sourceWorkId", state.darkroom.sourceWork?.id ?: JSONObject.NULL)
                        .put("exporting", state.darkroomExporting),
                )
            }
            return result
        }

        private fun screenName(screen: Screen): String = when (screen) {
            Screen.Camera -> "camera"
            Screen.Works -> "works"
            Screen.Studio -> "studio"
            Screen.Darkroom -> "darkroom"
            Screen.Coach -> "coach"
        }

        private fun artworkJson(a: Artwork): JSONObject = JSONObject()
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
            .put("savedToGallery", a.savedToGallery)
            .put("parentId", a.parentId ?: JSONObject.NULL)
            .put("costUsd", a.costUsd ?: JSONObject.NULL)
            .put("elapsedMs", a.elapsedMs)
            .put("provider", a.provider ?: JSONObject.NULL)
            .put("generationId", a.generationId ?: JSONObject.NULL)

        private fun numberArg(args: JSONObject, key: String, default: Float): Float {
            if (!args.has(key) || args.isNull(key)) return default
            return when (val raw = args.opt(key)) {
                is Number -> raw.toFloat()
                is String -> raw.toFloatOrNull() ?: throw AgentToolException("$key 必须是数字")
                else -> throw AgentToolException("$key 必须是数字")
            }
        }

        private fun parseAdjustments(obj: JSONObject?): GradeAdjustments {
            if (obj == null) return GradeAdjustments()
            return GradeAdjustments(
                exposureEv = numberArg(obj, "exposureEv", 0f),
                contrast = numberArg(obj, "contrast", 0f),
                highlights = numberArg(obj, "highlights", 0f),
                shadows = numberArg(obj, "shadows", 0f),
                saturation = numberArg(obj, "saturation", 0f),
                temperature = numberArg(obj, "temperature", 0f),
                tint = numberArg(obj, "tint", 0f),
                fade = numberArg(obj, "fade", 0f),
                vignette = numberArg(obj, "vignette", 0f),
                grain = numberArg(obj, "grain", 0f),
            )
        }
    }
}
