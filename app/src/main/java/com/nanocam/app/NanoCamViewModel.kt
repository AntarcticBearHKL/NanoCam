package com.nanocam.app

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NanoCamViewModel(application: Application) : AndroidViewModel(application) {

    private val secureConfig = SecureConfig(application)
    private val store = WorkStore(application)
    private val lookStore = LookStore(application)
    private val client = OpenRouterClient()

    private val _ui = MutableStateFlow(AppUiState())
    val ui: StateFlow<AppUiState> = _ui.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var validationJob: Job? = null
    private var generationJob: Job? = null
    private var generationDeferred: CompletableDeferred<Result<Artwork>>? = null
    private var captureWaiter: CompletableDeferred<Result<File>>? = null

    /** Registered by CameraScreen while it is composed; used by agent camera tools. */
    @Volatile
    var cameraBackend: CameraAgentBackend? = null

    private val agentConfig = AgentBridgeConfig(application)
    private var agentServer: AgentMcpServer? = null

    init {
        val config = secureConfig.load()
        val works = store.load()
        val luts = lookStore.listSaved()
        val agentToken = agentConfig.ensureToken()
        runCatching {
            File(application.cacheDir, "capture_tmp").listFiles()?.forEach { it.delete() }
        }
        _ui.value = AppUiState(
            config = config,
            works = works,
            savedLuts = luts,
            agent = AgentBridgeStatus(
                enabled = agentConfig.isEnabled(),
                token = agentToken,
                tools = AgentToolRegistry.toolCount(),
            ),
            connection = if (config.apiKey.isBlank()) {
                ApiConnection(ConnStatus.NO_KEY)
            } else {
                ApiConnection(ConnStatus.CHECKING)
            },
        )
        if (config.apiKey.isNotBlank()) validateKey(config.apiKey)
        startAgentBridgeIfEnabled()
    }

    override fun onCleared() {
        agentServer?.stop()
        agentServer = null
        super.onCleared()
    }

    // ---------------------------------------------------------------------
    // Agent bridge lifecycle & settings
    // ---------------------------------------------------------------------

    private fun startAgentBridgeIfEnabled() {
        if (!_ui.value.agent.enabled) {
            _ui.update { it.copy(agent = it.agent.copy(running = false, port = 0, error = null)) }
            return
        }
        runCatching {
            agentServer?.stop()
            val server = AgentMcpServer(getApplication(), this)
            server.start()
            agentServer = server
            _ui.update {
                it.copy(
                    agent = it.agent.copy(
                        running = true,
                        port = server.port,
                        token = agentConfig.ensureToken(),
                        tools = AgentToolRegistry.toolCount(),
                        error = null,
                    ),
                )
            }
        }.onFailure { t ->
            Log.w(TAG, "Agent bridge failed to start: ${t.message}")
            _ui.update {
                it.copy(
                    agent = it.agent.copy(
                        running = false,
                        port = 0,
                        error = t.message ?: "无法启动本地 Agent 桥接",
                    ),
                )
            }
        }
    }

    fun setAgentBridgeEnabled(enabled: Boolean) {
        agentConfig.setEnabled(enabled)
        _ui.update { it.copy(agent = it.agent.copy(enabled = enabled)) }
        if (enabled) {
            startAgentBridgeIfEnabled()
        } else {
            agentServer?.stop()
            agentServer = null
            _ui.update { it.copy(agent = it.agent.copy(running = false, port = 0, error = null)) }
        }
    }

    fun agentToken(): String = agentConfig.ensureToken()

    fun rotateAgentToken(): String {
        val token = agentConfig.rotateToken()
        _ui.update { it.copy(agent = it.agent.copy(token = token)) }
        return token
    }

    fun notify(message: String) {
        _events.tryEmit(message)
    }

    // ---------------------------------------------------------------------
    // Configuration
    // ---------------------------------------------------------------------

    fun openSettings() {
        _ui.update { it.copy(settingsOpen = true) }
    }

    fun closeSettings() {
        _ui.update { it.copy(settingsOpen = false) }
    }

    fun saveApiKey(raw: String) {
        val key = raw.trim()
        if (key.isBlank()) return
        secureConfig.save(AppConfig(apiKey = key))
        _ui.update {
            it.copy(
                config = AppConfig(apiKey = key),
                connection = ApiConnection(ConnStatus.CHECKING, message = null),
            )
        }
        validateKey(key)
    }

    fun clearApiKey() {
        validationJob?.cancel()
        validationJob = null
        secureConfig.save(AppConfig(apiKey = ""))
        _ui.update {
            it.copy(
                config = AppConfig(apiKey = ""),
                connection = ApiConnection(ConnStatus.NO_KEY),
            )
        }
    }

    fun reloadConfigAndValidate() {
        val config = secureConfig.load()
        _ui.update { it.copy(config = config) }
        validateKey(config.apiKey)
    }

    fun validateKey(key: String = _ui.value.config.apiKey) {
        validationJob?.cancel()
        if (key.isBlank()) {
            _ui.update { it.copy(connection = ApiConnection(ConnStatus.NO_KEY)) }
            return
        }
        validationJob = viewModelScope.launch {
            _ui.update {
                it.copy(connection = ApiConnection(ConnStatus.CHECKING, message = it.connection.message))
            }
            try {
                val info = client.fetchKeyInfo(key)
                if (_ui.value.config.apiKey != key) return@launch
                val remaining = info.limitRemaining
                val message = when {
                    info.isFreeTier -> "Key 有效 · 当前为免费层账户。Nano Banana 3 是付费模型，请确认 OpenRouter 账户余额充足。"
                    remaining != null -> "Key 有效 · Key 可用额度 ${formatUsd(remaining)}"
                    else -> "Key 有效 · 可以开始改图"
                }
                _ui.update {
                    if (it.config.apiKey != key) it
                    else it.copy(
                        connection = ApiConnection(
                            status = ConnStatus.CONNECTED,
                            message = message,
                            limitRemaining = remaining,
                        ),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (_ui.value.config.apiKey != key) return@launch
                _ui.update {
                    it.copy(
                        connection = ApiConnection(
                            status = ConnStatus.FAILED,
                            message = keyErrorMessage(t),
                        ),
                    )
                }
            }
        }
    }

    private fun keyErrorMessage(t: Throwable): String = when (t) {
        is OpenRouterException -> when (t.statusCode) {
            401, 403 -> "API Key 无效、已过期或已被禁用，请重新生成后再试。"
            429 -> "请求过于频繁，请稍等片刻再试。"
            else -> t.apiMessage?.let { "OpenRouter 返回错误：$it" }
                ?: "OpenRouter 暂时不可用（HTTP ${t.statusCode}）"
        }
        is IOException -> "网络连接失败，请检查网络后重试。"
        else -> "验证失败：${t.message ?: "未知错误"}"
    }

    // ---------------------------------------------------------------------
    // Navigation
    // ---------------------------------------------------------------------

    fun openWorks() {
        _ui.update { it.copy(screen = Screen.Works, studio = null) }
    }

    fun closeWorks() {
        _ui.update { it.copy(screen = Screen.Camera, studio = null) }
    }

    fun openCoach() {
        _ui.update { it.copy(screen = Screen.Coach, settingsOpen = false) }
    }

    fun closeCoach() {
        _ui.update { it.copy(screen = Screen.Camera, settingsOpen = false) }
    }

    fun openDarkroom() {
        val studio = _ui.value.studio ?: return
        if (_ui.value.darkroomExporting) return
        val result = studio.result
        val session = if (studio.phase == StudioPhase.DONE && result != null) {
            DarkroomSession(
                basePath = result.resultPath,
                originalSourcePath = result.sourcePath,
                sourceWork = result,
                suggestedResolution = result.resolution,
                suggestedAspectRatio = result.aspectRatio,
            )
        } else {
            DarkroomSession(
                basePath = studio.sourcePath,
                originalSourcePath = studio.sourcePath,
                sourceWork = null,
                suggestedResolution = studio.resolution,
                suggestedAspectRatio = studio.aspectRatio,
            )
        }
        _ui.update { it.copy(screen = Screen.Darkroom, darkroom = session) }
    }

    fun closeDarkroom() {
        if (_ui.value.darkroomExporting) return
        _ui.update { it.copy(screen = Screen.Studio, darkroom = null) }
    }

    fun leaveStudio() {
        val studio = _ui.value.studio
        if (studio?.phase == StudioPhase.GENERATING) {
            generationJob?.cancel()
            generationJob = null
        }
        _ui.update {
            it.copy(
                screen = studio?.returnTo ?: Screen.Camera,
                studio = null,
            )
        }
    }

    fun openArtwork(artwork: Artwork) {
        val latest = _ui.value.works.firstOrNull { it.id == artwork.id } ?: artwork
        _ui.update {
            it.copy(
                screen = Screen.Studio,
                studio = StudioState(
                    sourcePath = latest.sourcePath,
                    prompt = latest.prompt,
                    presetId = latest.presetId,
                    resolution = latest.resolution,
                    aspectRatio = latest.aspectRatio,
                    phase = StudioPhase.DONE,
                    result = latest,
                    parentId = latest.parentId,
                    returnTo = Screen.Works,
                    compareOriginal = false,
                ),
            )
        }
    }

    // ---------------------------------------------------------------------
    // Photo intake
    // ---------------------------------------------------------------------

    fun openCapturedPhoto(file: File, mirror: Boolean) {
        if (_ui.value.preparingPhoto) {
            file.delete()
            captureWaiter?.complete(Result.failure(AgentToolException("相机正忙，请稍后再拍")))
            captureWaiter = null
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(preparingPhoto = true) }
            try {
                val dest = store.newCaptureFile()
                withContext(Dispatchers.IO) {
                    ImageUtils.normalizeFile(file, dest, maxEdge = 3072, quality = 92, mirror = mirror)
                }
                withContext(Dispatchers.IO) { file.delete() }
                _ui.update {
                    it.copy(
                        preparingPhoto = false,
                        screen = Screen.Studio,
                        studio = StudioState(
                            sourcePath = dest.absolutePath,
                            returnTo = Screen.Camera,
                        ),
                    )
                }
                captureWaiter?.complete(Result.success(dest))
                captureWaiter = null
            } catch (ce: CancellationException) {
                captureWaiter?.complete(Result.failure(ce))
                captureWaiter = null
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Normalize capture failed: ${t.message}")
                withContext(Dispatchers.IO) { file.delete() }
                _ui.update { it.copy(preparingPhoto = false) }
                _events.tryEmit("照片处理失败，请再拍一张试试")
                captureWaiter?.complete(Result.failure(AgentToolException("照片处理失败：${t.message ?: "未知错误"}")))
                captureWaiter = null
            }
        }
    }

    /**
     * Used by the Agent camera tool: waits until the captured file has been
     * normalized and the Studio screen has been opened with it.
     */
    suspend fun captureFromCamera(file: File, mirror: Boolean): File {
        val deferred = CompletableDeferred<Result<File>>()
        withContext(Dispatchers.Main.immediate) {
            if (captureWaiter != null || _ui.value.preparingPhoto) {
                throw AgentToolException("相机正忙，请稍后再试")
            }
            captureWaiter = deferred
            openCapturedPhoto(file, mirror)
        }
        return deferred.await().getOrThrow()
    }

    fun importFromUri(uri: Uri) {
        if (_ui.value.preparingPhoto) return
        val returnTo = if (_ui.value.screen == Screen.Works) Screen.Works else Screen.Camera
        viewModelScope.launch {
            _ui.update { it.copy(preparingPhoto = true) }
            try {
                val dest = store.newCaptureFile()
                withContext(Dispatchers.IO) {
                    ImageUtils.normalizeUri(
                        resolver = getApplication<Application>().contentResolver,
                        uri = uri,
                        dest = dest,
                        maxEdge = 3072,
                        quality = 92,
                    )
                }
                _ui.update {
                    it.copy(
                        preparingPhoto = false,
                        screen = Screen.Studio,
                        studio = StudioState(
                            sourcePath = dest.absolutePath,
                            returnTo = returnTo,
                        ),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Import photo failed: ${t.message}")
                _ui.update { it.copy(preparingPhoto = false) }
                _events.tryEmit("无法导入这张照片，请换一张试试")
            }
        }
    }

    // ---------------------------------------------------------------------
    // Studio editing state
    // ---------------------------------------------------------------------

    private fun updateStudio(transform: (StudioState) -> StudioState) {
        _ui.update { state ->
            val studio = state.studio ?: return@update state
            state.copy(studio = transform(studio))
        }
    }

    fun updatePrompt(value: String) {
        val text = value.replace("\n\n\n", "\n\n").take(MAX_PROMPT_LENGTH)
        updateStudio { studio ->
            val preset = presetById(studio.presetId)
            val stillMatches = preset != null && preset.prompt == text
            studio.copy(
                prompt = text,
                presetId = if (stillMatches) studio.presetId else null,
                error = null,
            )
        }
    }

    fun selectPreset(preset: Preset) {
        updateStudio { studio ->
            studio.copy(prompt = preset.prompt, presetId = preset.id, error = null)
        }
    }

    fun setResolution(value: String) {
        if (RESOLUTIONS.none { it.first == value }) return
        updateStudio { it.copy(resolution = value, error = null) }
    }

    fun setAspectRatio(value: String?) {
        if (value != null && value !in ASPECT_RATIOS) return
        updateStudio { it.copy(aspectRatio = value, error = null) }
    }

    fun dismissError() {
        updateStudio { it.copy(error = null) }
    }

    fun setCompareOriginal(value: Boolean) {
        updateStudio { studio ->
            if (studio.phase == StudioPhase.DONE) studio.copy(compareOriginal = value) else studio
        }
    }

    fun editAgain() {
        val studio = _ui.value.studio ?: return
        val result = studio.result ?: return
        updateStudio {
            it.copy(
                sourcePath = result.resultPath,
                prompt = "",
                presetId = null,
                aspectRatio = null,
                phase = StudioPhase.EDITING,
                result = null,
                error = null,
                continuedFrom = result.id,
                parentId = result.id,
                compareOriginal = false,
                startedAt = 0L,
            )
        }
    }

    fun tweakPrompt() {
        updateStudio { studio ->
            if (studio.phase != StudioPhase.DONE) return@updateStudio studio
            studio.copy(
                phase = StudioPhase.EDITING,
                result = null,
                error = null,
                compareOriginal = false,
                startedAt = 0L,
            )
        }
    }

    // ---------------------------------------------------------------------
    // Generation
    // ---------------------------------------------------------------------

    fun generate() {
        val state = _ui.value
        val studio = state.studio ?: return
        if (studio.phase != StudioPhase.EDITING) return
        val prompt = studio.prompt.trim()
        if (prompt.isBlank()) {
            _events.tryEmit("先写一句想怎么改，或选一个风格")
            return
        }
        val apiKey = state.config.apiKey
        if (apiKey.isBlank()) {
            _ui.update { it.copy(settingsOpen = true) }
            _events.tryEmit("先连接 OpenRouter，再来改图")
            return
        }
        startGeneration(studio, prompt, apiKey)
    }

    private fun startGeneration(
        studio: StudioState,
        prompt: String,
        apiKey: String,
    ): CompletableDeferred<Result<Artwork>> {
        val requestAt = System.currentTimeMillis()
        val startedNanos = System.nanoTime()
        val snapshot = studio.copy(
            prompt = prompt,
            error = null,
            phase = StudioPhase.GENERATING,
            startedAt = requestAt,
            compareOriginal = false,
        )
        generationJob?.cancel()
        val deferred = CompletableDeferred<Result<Artwork>>()
        generationDeferred = deferred
        _ui.update { it.copy(studio = snapshot) }

        generationJob = viewModelScope.launch {
            try {
                val imageResult = client.editImage(
                    apiKey = apiKey,
                    sourceFile = File(snapshot.sourcePath),
                    prompt = prompt,
                    resolution = snapshot.resolution,
                    aspectRatio = snapshot.aspectRatio,
                )
                ensureActive()
                val elapsedMs = ((System.nanoTime() - startedNanos) / 1_000_000L).coerceAtLeast(0L)
                val artwork = withContext(Dispatchers.IO) {
                    persistArtwork(snapshot, prompt, imageResult, elapsedMs)
                }
                ensureActive()
                val nextWorks = withContext(Dispatchers.IO) {
                    store.save(listOf(artwork) + _ui.value.works.filter { it.id != artwork.id })
                }
                _ui.update { current ->
                    val currentStudio = current.studio
                    if (currentStudio == null || currentStudio.startedAt != requestAt) {
                        current.copy(works = nextWorks)
                    } else {
                        current.copy(
                            works = nextWorks,
                            studio = currentStudio.copy(
                                sourcePath = artwork.sourcePath,
                                phase = StudioPhase.DONE,
                                result = artwork,
                                error = null,
                                startedAt = 0L,
                                compareOriginal = false,
                            ),
                        )
                    }
                }
                deferred.complete(Result.success(artwork))
            } catch (ce: CancellationException) {
                deferred.complete(Result.failure(ce))
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Generation failed: ${t.javaClass.simpleName}: ${t.message}")
                val failure = mapGenerationError(t)
                _ui.update { current ->
                    val currentStudio = current.studio
                    if (currentStudio == null || currentStudio.startedAt != requestAt) {
                        current
                    } else {
                        current.copy(
                            studio = currentStudio.copy(
                                phase = StudioPhase.EDITING,
                                error = failure,
                                startedAt = 0L,
                            ),
                        )
                    }
                }
                val message = failure.title + (failure.detail?.let { "：$it" } ?: "")
                deferred.complete(Result.failure(AgentToolException(message)))
            }
        }
        return deferred
    }

    fun cancelGeneration() {
        generationJob?.cancel()
        generationJob = null
        updateStudio { studio ->
            if (studio.phase == StudioPhase.GENERATING) {
                studio.copy(phase = StudioPhase.EDITING, error = null, startedAt = 0L)
            } else {
                studio
            }
        }
    }

    private fun persistArtwork(
        studio: StudioState,
        prompt: String,
        result: ImageResult,
        elapsedMs: Long,
    ): Artwork {
        val id = "w_${System.currentTimeMillis()}_${(1000..9999).random()}"
        val dir = store.newArtworkDir(id)
        try {
            val source = File(studio.sourcePath)
            if (!source.exists()) throw IOException("原图文件不存在")
            val sourceExt = WorkStore.extensionOf(source.name).let { ext ->
                if (ext in setOf("jpg", "jpeg", "png", "webp")) ext else "jpg"
            }
            val sourceDest = File(dir, "source.$sourceExt")
            source.copyTo(sourceDest, overwrite = true)

            val mime = sniffMime(result.mimeType, result.bytes)
            val ext = WorkStore.mimeToExtension(mime)
            val resultFile = File(dir, "result.$ext")
            resultFile.writeBytes(result.bytes)

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(resultFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw OpenRouterException(0, "返回的图片无法解码")
            }

            val preset = presetById(studio.presetId)
            // The draft capture has been copied into the artwork folder; it can go now.
            val capturesDir = File(getApplication<Application>().filesDir, "captures")
            if (source.parentFile?.absolutePath == capturesDir.absolutePath) {
                runCatching { source.delete() }
            }

            return Artwork(
                id = id,
                createdAt = System.currentTimeMillis(),
                sourcePath = sourceDest.absolutePath,
                resultPath = resultFile.absolutePath,
                mimeType = mime,
                prompt = prompt,
                presetId = studio.presetId,
                presetLabel = preset?.label,
                resolution = studio.resolution,
                aspectRatio = studio.aspectRatio,
                provider = result.provider,
                generationId = result.generationId,
                costUsd = result.costUsd,
                elapsedMs = elapsedMs,
                savedToGallery = false,
                parentId = studio.parentId,
            )
        } catch (t: Throwable) {
            runCatching { dir.deleteRecursively() }
            throw t
        }
    }

    private fun sniffMime(declared: String?, bytes: ByteArray): String {
        val normalized = declared?.lowercase()?.trim()
        if (normalized in setOf("image/png", "image/jpeg", "image/jpg", "image/webp")) {
            return if (normalized == "image/jpg") "image/jpeg" else normalized!!
        }
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) return "image/png"
        if (bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) return "image/jpeg"
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) return "image/webp"
        return "image/png"
    }

    private fun mapGenerationError(t: Throwable): GenFailure = when (t) {
        is OpenRouterException -> when (t.statusCode) {
            401 -> GenFailure(
                title = "OpenRouter API Key 无效或已过期",
                detail = t.apiMessage?.take(180),
                goToSettings = true,
            )
            402 -> GenFailure(
                title = if (t.limitSource == "openrouter_in_flight_budget") {
                    "请求太集中，请稍等几秒再试"
                } else {
                    "OpenRouter 余额不足，暂时无法生成"
                },
                detail = t.apiMessage?.take(180) ?: "请到 OpenRouter 充值后再试",
            )
            403 -> GenFailure(
                title = if (t.limitSource == "openrouter_key_limit") {
                    "当前 API Key 已达到消费上限"
                } else {
                    "请求被 OpenRouter 拒绝"
                },
                detail = t.apiMessage?.take(180),
                goToSettings = t.limitSource == "openrouter_key_limit",
            )
            404 -> GenFailure(
                title = "Nano Banana 3 暂时不可用",
                detail = t.apiMessage?.take(180) ?: "请稍后重试",
            )
            413 -> GenFailure(
                title = "照片太大，请求被拒绝",
                detail = "请换一张照片，或降低清晰度后重试",
            )
            429 -> GenFailure(
                title = "请求太频繁，请稍后再试",
                detail = t.apiMessage?.take(180),
            )
            400 -> GenFailure(
                title = "请求参数有误",
                detail = t.apiMessage?.take(180),
            )
            500, 502, 503, 504 -> GenFailure(
                title = "Nano Banana 3 服务暂时开小差",
                detail = t.apiMessage?.take(180) ?: "生成未完成，请稍后重试",
            )
            0 -> GenFailure(
                title = "生成失败",
                detail = t.apiMessage?.take(180),
            )
            else -> GenFailure(
                title = "生成失败（HTTP ${t.statusCode}）",
                detail = t.apiMessage?.take(180),
            )
        }
        is IOException -> GenFailure(
            title = "网络连接失败",
            detail = "请检查网络后重试",
        )
        is OutOfMemoryError -> GenFailure(
            title = "内存不足",
            detail = "请降低输出清晰度后重试",
        )
        else -> GenFailure(
            title = "生成失败",
            detail = t.message?.take(180),
        )
    }

    // ---------------------------------------------------------------------
    // LUT library & Darkroom
    // ---------------------------------------------------------------------

    fun loadLut(id: String): CubeLut? = lookStore.load(id)

    fun importLut(uri: Uri) {
        viewModelScope.launch {
            try {
                val (displayName, bytes) = withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    val name = runCatching {
                        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        }
                    }.getOrNull() ?: uri.lastPathSegment ?: "custom.cube"
                    val input = resolver.openInputStream(uri) ?: throw IOException("无法读取所选文件")
                    val data = input.use { stream ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val read = stream.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > CubeLut.MAX_BYTES) throw IllegalArgumentException("LUT 文件超过 8 MB 限制")
                            out.write(buffer, 0, read)
                        }
                        out.toByteArray()
                    }
                    name to data
                }
                val saved = withContext(Dispatchers.IO) { lookStore.importBytes(displayName, bytes) }
                val luts = withContext(Dispatchers.IO) { lookStore.listSaved() }
                _ui.update { it.copy(savedLuts = luts) }
                _events.tryEmit("已导入 LUT：${saved.name}")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Import LUT failed: ${t.message}")
                _events.tryEmit("导入 LUT 失败：${t.message ?: "请确认是 3D .cube 文件"}")
            }
        }
    }

    suspend fun agentImportLut(fileName: String, base64: String): SavedLut {
        val bytes = withContext(Dispatchers.Default) {
            runCatching { Base64.decode(base64, Base64.DEFAULT) }
                .getOrElse { throw AgentToolException("LUT 不是有效的 base64 数据") }
        }
        val saved = withContext(Dispatchers.IO) { lookStore.importBytes(fileName, bytes) }
        val luts = withContext(Dispatchers.IO) { lookStore.listSaved() }
        _ui.update { it.copy(savedLuts = luts) }
        return saved
    }

    fun exportGradedDarkroom(recipe: GradeRecipe, summary: String) {
        val session = _ui.value.darkroom ?: return
        if (_ui.value.darkroomExporting) return
        _ui.update { it.copy(darkroomExporting = true) }
        viewModelScope.launch {
            try {
                val artwork = gradeAndPersist(session, recipe.normalized(), summary)
                val nextWorks = withContext(Dispatchers.IO) {
                    store.save(listOf(artwork) + _ui.value.works.filter { it.id != artwork.id })
                }
                val returnTo = _ui.value.studio?.returnTo ?: Screen.Camera
                _ui.update { current ->
                    current.copy(
                        works = nextWorks,
                        darkroom = null,
                        darkroomExporting = false,
                        screen = Screen.Studio,
                        studio = StudioState(
                            sourcePath = artwork.sourcePath,
                            prompt = artwork.prompt,
                            presetId = null,
                            resolution = artwork.resolution,
                            aspectRatio = artwork.aspectRatio,
                            phase = StudioPhase.DONE,
                            result = artwork,
                            parentId = artwork.parentId,
                            returnTo = returnTo,
                            compareOriginal = false,
                        ),
                    )
                }
                _events.tryEmit("调色完成，已生成新作品")
            } catch (ce: CancellationException) {
                _ui.update { it.copy(darkroomExporting = false) }
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Darkroom export failed: ${t.message}")
                _ui.update { it.copy(darkroomExporting = false) }
                _events.tryEmit("导出调色失败：${t.message ?: "请重试"}")
            }
        }
    }

    private suspend fun gradeAndPersist(
        session: DarkroomSession,
        recipe: GradeRecipe,
        summary: String,
    ): Artwork {
        val startedNs = System.nanoTime()
        val base = withContext(Dispatchers.IO) {
            ImageUtils.decodeScaled(session.basePath, 4096)
                ?: throw IOException("无法读取待调色的图片")
        }
        val lookId = recipe.lookId
        val lut = if (lookId != null && lookId.startsWith("lut:")) {
            val id = lookId.removePrefix("lut:")
            withContext(Dispatchers.IO) { lookStore.load(id) }
                ?: throw IllegalArgumentException("找不到 LUT：$id")
        } else {
            null
        }
        val rendered = withContext(Dispatchers.Default) {
            try {
                GradeEngine.render(base, recipe, lut)
            } finally {
                if (!base.isRecycled) base.recycle()
            }
        }
        val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
        return withContext(Dispatchers.IO) {
            val id = "w_${System.currentTimeMillis()}_${(1000..9999).random()}"
            val dir = store.newArtworkDir(id)
            try {
                val original = File(session.originalSourcePath)
                if (!original.exists()) throw IOException("原始图片文件不存在")
                val ext = WorkStore.extensionOf(original.name).let {
                    if (it in setOf("jpg", "jpeg", "png", "webp")) it else "jpg"
                }
                val sourceDest = File(dir, "source.$ext")
                original.copyTo(sourceDest, overwrite = true)
                val resultFile = File(dir, "result.jpg")
                var opaque = rendered
                if (rendered.hasAlpha()) {
                    val flattened = Bitmap.createBitmap(rendered.width, rendered.height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(flattened)
                    canvas.drawColor(Color.WHITE)
                    canvas.drawBitmap(rendered, 0f, 0f, null)
                    opaque = flattened
                }
                try {
                    FileOutputStream(resultFile).use { out ->
                        if (!opaque.compress(Bitmap.CompressFormat.JPEG, 95, out)) {
                            throw IOException("写入调色结果失败")
                        }
                    }
                } finally {
                    if (opaque !== rendered && !opaque.isRecycled) opaque.recycle()
                    if (!rendered.isRecycled) rendered.recycle()
                }
                val capturesDir = File(getApplication<Application>().filesDir, "captures")
                if (original.parentFile?.absolutePath == capturesDir.absolutePath) {
                    runCatching { original.delete() }
                }
                Artwork(
                    id = id,
                    createdAt = System.currentTimeMillis(),
                    sourcePath = sourceDest.absolutePath,
                    resultPath = resultFile.absolutePath,
                    mimeType = "image/jpeg",
                    prompt = "暗房调色 · " + summary.take(180),
                    presetId = "darkroom",
                    presetLabel = "暗房",
                    resolution = session.suggestedResolution,
                    aspectRatio = session.suggestedAspectRatio,
                    provider = null,
                    generationId = null,
                    costUsd = null,
                    elapsedMs = elapsedMs,
                    savedToGallery = false,
                    parentId = session.sourceWork?.id,
                )
            } catch (t: Throwable) {
                runCatching { dir.deleteRecursively() }
                throw t
            }
        }
    }

    suspend fun agentApplyLook(
        workId: String?,
        sourcePath: String?,
        lookId: String?,
        lutId: String?,
        intensity: Float,
        adjustments: GradeAdjustments,
    ): Artwork = withContext(Dispatchers.Main.immediate) {
        val state = _ui.value
        val work: Artwork?
        val basePath: String
        val originalPath: String
        val suggestedResolution: String
        val suggestedAspect: String?
        if (!workId.isNullOrBlank()) {
            work = state.works.firstOrNull { it.id == workId }
                ?: throw AgentToolException("找不到作品：$workId")
            basePath = work.resultPath
            originalPath = work.sourcePath
            suggestedResolution = work.resolution
            suggestedAspect = work.aspectRatio
        } else if (!sourcePath.isNullOrBlank()) {
            val file = validateAgentFile(sourcePath)
            work = null
            basePath = file.absolutePath
            originalPath = file.absolutePath
            suggestedResolution = "1K"
            suggestedAspect = null
        } else {
            work = state.works.firstOrNull()
                ?: throw AgentToolException("还没有作品可以调色，请先用 camera.capture 或 ai.edit 生成作品")
            basePath = work.resultPath
            originalPath = work.sourcePath
            suggestedResolution = work.resolution
            suggestedAspect = work.aspectRatio
        }

        val resolvedLookId: String? = when {
            !lutId.isNullOrBlank() -> "lut:$lutId"
            lookId.isNullOrBlank() || lookId == "none" -> null
            lookId.startsWith("lut:") -> lookId
            FilmLooks.byId(lookId) != null -> lookId
            else -> throw AgentToolException(
                "未知风格：$lookId。可用内置风格：${FilmLooks.ALL.filter { it.id != "none" }.joinToString { it.id }}",
            )
        }
        var lookName: String? = null
        if (resolvedLookId != null) {
            if (resolvedLookId.startsWith("lut:")) {
                val id = resolvedLookId.removePrefix("lut:")
                val saved = withContext(Dispatchers.IO) { lookStore.findSaved(id) }
                    ?: throw AgentToolException("找不到 LUT：$id（可先用 looks.list 查看，或用 looks.import_lut 导入）")
                lookName = saved.name
            } else {
                lookName = FilmLooks.byId(resolvedLookId)?.name
            }
        }

        val clean = clampAdjustments(adjustments)
        val recipe = GradeRecipe(
            lookId = resolvedLookId,
            intensity = intensity.coerceIn(0f, 1f),
            adjustments = clean,
        )
        val summary = recipe.summary(lookName)
        val session = DarkroomSession(
            basePath = basePath,
            originalSourcePath = originalPath,
            sourceWork = work,
            suggestedResolution = suggestedResolution,
            suggestedAspectRatio = suggestedAspect,
        )
        val artwork = gradeAndPersist(session, recipe, summary)
        val nextWorks = withContext(Dispatchers.IO) {
            store.save(listOf(artwork) + _ui.value.works.filter { it.id != artwork.id })
        }
        val returnTo = _ui.value.studio?.returnTo ?: if (_ui.value.screen == Screen.Camera) Screen.Camera else Screen.Works
        _ui.update { current ->
            current.copy(
                works = nextWorks,
                darkroom = null,
                darkroomExporting = false,
                screen = Screen.Studio,
                studio = StudioState(
                    sourcePath = artwork.sourcePath,
                    prompt = artwork.prompt,
                    presetId = null,
                    resolution = artwork.resolution,
                    aspectRatio = artwork.aspectRatio,
                    phase = StudioPhase.DONE,
                    result = artwork,
                    parentId = artwork.parentId,
                    returnTo = returnTo,
                    compareOriginal = false,
                ),
            )
        }
        artwork
    }

    private fun clampAdjustments(a: GradeAdjustments): GradeAdjustments = a.copy(
        exposureEv = a.exposureEv.coerceIn(-2f, 2f),
        contrast = a.contrast.coerceIn(-1f, 1f),
        highlights = a.highlights.coerceIn(-1f, 1f),
        shadows = a.shadows.coerceIn(-1f, 1f),
        saturation = a.saturation.coerceIn(-1f, 1f),
        temperature = a.temperature.coerceIn(-1f, 1f),
        tint = a.tint.coerceIn(-1f, 1f),
        fade = a.fade.coerceIn(0f, 1f),
        vignette = a.vignette.coerceIn(0f, 1f),
        grain = a.grain.coerceIn(0f, 1f),
    )

    // ---------------------------------------------------------------------
    // Agent operations (called by AgentToolRegistry on the main dispatcher)
    // ---------------------------------------------------------------------

    private fun validateAgentFile(rawPath: String): File {
        val filesDir = getApplication<Application>().filesDir.canonicalFile
        val candidate = File(rawPath)
        val file = (if (candidate.isAbsolute) candidate else File(filesDir, rawPath)).canonicalFile
        if (!file.path.startsWith(filesDir.path + File.separator)) {
            throw AgentToolException("仅允许访问 NanoCam 应用私有目录内的文件")
        }
        if (!file.exists() || !file.isFile) throw AgentToolException("文件不存在：$rawPath")
        return file
    }

    private fun resolveAgentSourcePath(workId: String?, sourcePath: String?, useOriginal: Boolean): String {
        if (!workId.isNullOrBlank()) {
            val work = _ui.value.works.firstOrNull { it.id == workId }
                ?: throw AgentToolException("找不到作品：$workId")
            return if (useOriginal) work.sourcePath else work.resultPath
        }
        if (!sourcePath.isNullOrBlank()) return validateAgentFile(sourcePath).absolutePath
        val latest = _ui.value.works.firstOrNull()
            ?: throw AgentToolException("还没有可编辑的作品，请先用 camera.capture 拍照或用 works.list 选择作品")
        return if (useOriginal) latest.sourcePath else latest.resultPath
    }

    /** Best-effort: bring NanoCam's task to the foreground for an agent-driven flow. */
    private fun bringAppToFront() {
        runCatching {
            val app = getApplication<Application>()
            val intent = Intent(app, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            }
            app.startActivity(intent)
        }
    }

    suspend fun agentOpenScreen(target: String) {
        withContext(Dispatchers.Main.immediate) {
            runCatching { bringAppToFront() }
            when (target.trim().lowercase(Locale.US)) {
                "camera", "home" -> _ui.update {
                    it.copy(screen = Screen.Camera, studio = null, darkroom = null, settingsOpen = false)
                }
                "works", "gallery" -> _ui.update {
                    it.copy(screen = Screen.Works, studio = null, darkroom = null, settingsOpen = false)
                }
                "studio", "editor" -> {
                    if (_ui.value.studio == null) {
                        val latest = _ui.value.works.firstOrNull()
                            ?: throw AgentToolException("还没有作品，请先拍照或导入图片")
                        openArtwork(latest)
                    } else {
                        _ui.update { it.copy(screen = Screen.Studio, darkroom = null, settingsOpen = false) }
                    }
                }
                "darkroom", "grade", "filters" -> {
                    if (_ui.value.studio == null) {
                        val latest = _ui.value.works.firstOrNull()
                            ?: throw AgentToolException("还没有作品，无法打开暗房")
                        openArtwork(latest)
                    }
                    _ui.update { it.copy(settingsOpen = false) }
                    openDarkroom()
                }
                "coach", "learn", "academy" -> _ui.update {
                    it.copy(screen = Screen.Coach, darkroom = null, settingsOpen = false)
                }
                "settings" -> _ui.update {
                    it.copy(settingsOpen = true)
                }
                else -> throw AgentToolException("未知页面：$target（可用 camera / works / studio / darkroom / coach / settings）")
            }
        }
    }

    suspend fun agentOpenWork(workId: String): Artwork {
        val work = _ui.value.works.firstOrNull { it.id == workId }
            ?: throw AgentToolException("找不到作品：$workId")
        withContext(Dispatchers.Main.immediate) {
            runCatching { bringAppToFront() }
            openArtwork(work)
        }
        return _ui.value.works.firstOrNull { it.id == workId } ?: work
    }

    suspend fun agentEdit(
        workId: String?,
        sourcePath: String?,
        useOriginal: Boolean,
        prompt: String?,
        presetId: String?,
        resolution: String?,
        aspectRatio: String?,
    ): Artwork = withContext(Dispatchers.Main.immediate) {
        if (generationJob?.isActive == true) {
            throw AgentToolException("已有生成任务正在进行，请等待完成，或先调用 ai.cancel")
        }
        val state = _ui.value
        val apiKey = state.config.apiKey
        if (apiKey.isBlank()) throw AgentToolException("尚未配置 OpenRouter API Key，请先在设置里完成配置")
        val preset = presetById(presetId)
        if (!presetId.isNullOrBlank() && preset == null) {
            throw AgentToolException("未知预设：$presetId。可用预设：${PRESETS.joinToString { it.id }}")
        }
        val finalPrompt = (if (!prompt.isNullOrBlank()) prompt else preset?.prompt.orEmpty()).trim()
        if (finalPrompt.isBlank()) throw AgentToolException("prompt 不能为空；也可以传入 presetId")
        val finalRes = (resolution ?: DEFAULT_RESOLUTION).trim().uppercase(Locale.US)
        if (RESOLUTIONS.none { it.first == finalRes }) {
            throw AgentToolException("resolution 仅支持 1K / 2K / 4K")
        }
        val finalAspect = aspectRatio?.trim()?.takeIf { it.isNotEmpty() && it != "auto" && it != "original" }
        if (finalAspect != null && finalAspect !in ASPECT_RATIOS) {
            throw AgentToolException("aspectRatio 仅支持 ${ASPECT_RATIOS.joinToString("/")}，或传 auto/original")
        }
        val source = resolveAgentSourcePath(workId, sourcePath, useOriginal)
        val returnTo = state.studio?.returnTo ?: Screen.Camera
        val studio = StudioState(
            sourcePath = source,
            prompt = finalPrompt,
            presetId = preset?.id,
            resolution = finalRes,
            aspectRatio = finalAspect,
            phase = StudioPhase.EDITING,
            returnTo = returnTo,
        )
        _ui.update { it.copy(screen = Screen.Studio, studio = studio, darkroom = null) }
        val deferred = startGeneration(studio, finalPrompt, apiKey)
        val result = try {
            deferred.await()
        } catch (ce: CancellationException) {
            throw AgentToolException("生成已取消")
        }
        result.getOrElse { error ->
            if (error is CancellationException) throw AgentToolException("生成已取消")
            throw (error as? AgentToolException ?: AgentToolException(error.message ?: "生成失败"))
        }
    }

    suspend fun agentExportWork(workId: String): Artwork {
        val artwork = _ui.value.works.firstOrNull { it.id == workId }
            ?: throw AgentToolException("找不到作品：$workId")
        if (artwork.savedToGallery) return artwork
        withContext(Dispatchers.IO) { exportToGallery(artwork) }
        val updatedWorks = withContext(Dispatchers.IO) {
            store.save(_ui.value.works.map { if (it.id == workId) it.copy(savedToGallery = true) else it })
        }
        _ui.update { current ->
            val studio = current.studio?.let { st ->
                val res = st.result
                if (res != null && res.id == workId) st.copy(result = res.copy(savedToGallery = true)) else st
            }
            current.copy(works = updatedWorks, studio = studio)
        }
        return updatedWorks.firstOrNull { it.id == workId } ?: artwork.copy(savedToGallery = true)
    }

    // ---------------------------------------------------------------------
    // Saving
    // ---------------------------------------------------------------------

    fun saveToGallery(artwork: Artwork) {
        if (_ui.value.savingWorkId != null) return
        if (artwork.savedToGallery) return
        _ui.update { it.copy(savingWorkId = artwork.id) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { exportToGallery(artwork) }
                val updatedWorks = withContext(Dispatchers.IO) {
                    store.save(
                        _ui.value.works.map {
                            if (it.id == artwork.id) it.copy(savedToGallery = true) else it
                        },
                    )
                }
                _ui.update { current ->
                    val studio = current.studio?.let { st ->
                        val res = st.result
                        if (res != null && res.id == artwork.id) {
                            st.copy(result = res.copy(savedToGallery = true))
                        } else {
                            st
                        }
                    }
                    current.copy(works = updatedWorks, studio = studio, savingWorkId = null)
                }
                _events.tryEmit("已保存到系统相册 · Pictures/NanoCam")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Export failed: ${t.message}")
                _ui.update { it.copy(savingWorkId = null) }
                _events.tryEmit("保存失败，请检查存储空间后重试")
            }
        }
    }

    private fun exportToGallery(artwork: Artwork) {
        val resolver = getApplication<Application>().contentResolver
        val ext = WorkStore.extensionOf(artwork.resultPath)
        val mime = when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            else -> "image/png"
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "NanoCam_$stamp.$ext")
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NanoCam")
            put(MediaStore.Images.Media.DATE_ADDED, System.currentTimeMillis() / 1000L)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("无法创建相册文件")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                File(artwork.resultPath).inputStream().use { input -> input.copyTo(out) }
            } ?: throw IOException("无法写入相册文件")
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    companion object {
        private const val TAG = "NanoCam"
        const val MAX_PROMPT_LENGTH = 600
    }
}
