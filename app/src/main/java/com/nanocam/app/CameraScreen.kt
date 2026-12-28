package com.nanocam.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ZoomState
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlipCameraAndroid
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
fun CameraScreen(
    viewModel: NanoCamViewModel,
    state: AppUiState,
    onOpenSettings: () -> Unit,
    onOpenWorks: () -> Unit,
    onOpenCoach: () -> Unit,
    onPickImage: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val hasAnyCamera = remember {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }
    val hasFrontCamera = remember {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT)
    }
    var hasPermission by remember { mutableStateOf(hasCameraPermission(context)) }
    var requestedOnce by rememberSaveable { mutableStateOf(false) }
    var deniedOnce by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        requestedOnce = true
        hasPermission = granted
        if (!granted) deniedOnce = true
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermission = hasCameraPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        if (hasAnyCamera && !hasPermission && !requestedOnce) {
            requestedOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val cameraController = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
            setTapToFocusEnabled(true)
            setPinchToZoomEnabled(true)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        }
    }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            controller = cameraController
        }
    }
    val overlayController = remember { CameraOverlayController() }

    var lensFacing by rememberSaveable { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    if (!hasFrontCamera && lensFacing == CameraSelector.LENS_FACING_FRONT) {
        lensFacing = CameraSelector.LENS_FACING_BACK
    }
    var flashMode by rememberSaveable { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var bindAttempt by remember { mutableIntStateOf(0) }
    var capabilities by remember { mutableStateOf(CameraCapabilities()) }
    var proState by remember { mutableStateOf(ProCameraState()) }
    var showProDock by rememberSaveable { mutableStateOf(false) }

    // Live histogram / zebra / focus peaking analyzer.
    DisposableEffect(cameraController) {
        val analysisExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "nanocam-image-analysis").apply { isDaemon = true }
        }
        cameraController.setImageAnalysisAnalyzer(analysisExecutor) { imageProxy ->
            try {
                imageProxy.image?.let { image -> overlayController.analyze(image, imageProxy.imageInfo.rotationDegrees) }
            } catch (_: Throwable) {
                // Analysis is best-effort; never interrupt capture for an overlay frame.
            } finally {
                runCatching { imageProxy.close() }
            }
        }
        onDispose {
            // Do not call clearImageAnalysisAnalyzer() here: it may restart the camera
            // after the unbind effect below has already released it.
            analysisExecutor.shutdown()
        }
    }

    LaunchedEffect(hasPermission, bindAttempt) {
        if (hasPermission && hasAnyCamera) {
            cameraError = null
            runCatching {
                cameraController.bindToLifecycle(lifecycleOwner)
            }.onFailure {
                cameraError = it.message?.take(120)
            }
        }
    }
    LaunchedEffect(hasPermission, lensFacing) {
        if (hasPermission && hasAnyCamera) {
            val target = if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }
            runCatching { cameraController.cameraSelector = target }.onFailure {
                if (lensFacing != CameraSelector.LENS_FACING_BACK) {
                    lensFacing = CameraSelector.LENS_FACING_BACK
                }
            }
        }
    }

    // Probe Camera2 capabilities for the active lens (after bind / lens switch).
    LaunchedEffect(hasPermission, lensFacing, bindAttempt) {
        if (!hasPermission || !hasAnyCamera) return@LaunchedEffect
        var probed: CameraCapabilities? = null
        for (attempt in 0 until 8) {
            delay(160)
            val caps = runCatching {
                val info = cameraController.cameraInfo ?: error("camera info not ready")
                probeCameraCapabilities(info)
            }.getOrNull()
            if (caps != null) {
                probed = caps
                break
            }
        }
        val caps = probed ?: CameraCapabilities()
        capabilities = caps
        val isoList = isoChoices(caps)
        val shutterList = shutterChoices(caps)
        val defaultIso = isoList.minByOrNull { abs(it - 200) } ?: 200
        val defaultShutter = shutterList.minByOrNull { abs(it - 16_666_667L) } ?: 16_666_667L
        proState = proState.copy(
            manualExposure = false,
            manualFocus = false,
            focusDiopters = 0f,
            wbMode = CaptureRequest.CONTROL_AWB_MODE_AUTO,
            iso = defaultIso,
            exposureNs = defaultShutter,
        )
    }

    LaunchedEffect(proState, capabilities, hasPermission, lensFacing, bindAttempt) {
        if (!hasPermission || !hasAnyCamera) return@LaunchedEffect
        val effective = proState.copy(
            manualExposure = proState.manualExposure && capabilities.canManualExposure,
            manualFocus = proState.manualFocus && capabilities.canManualFocus,
        )
        if (effective != proState) {
            proState = effective
            return@LaunchedEffect
        }
        if (cameraController.cameraControl == null) {
            delay(200)
        }
        if (cameraController.cameraControl == null) return@LaunchedEffect
        runCatching { applyProCaptureOptions(cameraController, proState) }.onFailure {
            Log.w("NanoCam", "Pro capture options rejected: ${it.message}")
        }
    }
    LaunchedEffect(flashMode, lensFacing, proState.manualExposure) {
        cameraController.imageCaptureFlashMode = if (lensFacing == CameraSelector.LENS_FACING_FRONT || proState.manualExposure) {
            ImageCapture.FLASH_MODE_OFF
        } else {
            flashMode
        }
    }
    LaunchedEffect(proState.histogram, proState.zebra, proState.peaking) {
        overlayController.updateConfig(proState)
    }
    DisposableEffect(hasPermission) {
        onDispose {
            runCatching { cameraController.unbind() }
        }
    }

    var zoomState by remember { mutableStateOf<ZoomState?>(null) }
    DisposableEffect(cameraController, lifecycleOwner) {
        val observer = Observer<ZoomState> { zoomState = it }
        cameraController.zoomState.observe(lifecycleOwner, observer)
        onDispose { cameraController.zoomState.removeObserver(observer) }
    }
    val zoomRatio = zoomState?.zoomRatio ?: 1f
    val maxZoom = zoomState?.maxZoomRatio ?: 1f
    val zoomOptions = remember(maxZoom) {
        buildList {
            add(1f)
            if (maxZoom >= 1.8f) add(2f)
            if (maxZoom >= 2.8f) add(3f)
        }
    }

    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }
    var isCapturing by remember { mutableStateOf(false) }
    var showFlash by remember { mutableStateOf(false) }
    val flashAlpha by animateFloatAsState(
        targetValue = if (showFlash) 0.82f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "shutterFlash",
    )
    LaunchedEffect(showFlash) {
        if (showFlash) {
            delay(65)
            showFlash = false
        }
    }

    val previewActive = hasPermission && hasAnyCamera && cameraError == null

    /**
     * Shared shutter path used by both the on-screen shutter button and the Agent
     * bridge. Runs takePicture and reports the captured JPEG + mirror flag.
     */
    fun startCapture(
        onSaved: (File, Boolean) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (isCapturing) {
            onError("相机正忙，请稍后再试")
            return
        }
        isCapturing = true
        showFlash = true
        val dir = File(context.cacheDir, "capture_tmp").apply { mkdirs() }
        val file = File(dir, "cap_${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        val facingAtCapture = lensFacing
        try {
            cameraController.takePicture(
                options,
                mainExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        isCapturing = false
                        onSaved(file, facingAtCapture == CameraSelector.LENS_FACING_FRONT)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        isCapturing = false
                        file.delete()
                        onError("拍照失败，请重试")
                    }
                },
            )
        } catch (t: Throwable) {
            isCapturing = false
            file.delete()
            onError("相机还没准备好，请稍等片刻")
        }
    }

    val backend = remember(cameraController) {
        object : CameraAgentBackend {
            private fun flashId(): String = when (flashMode) {
                ImageCapture.FLASH_MODE_ON -> "on"
                ImageCapture.FLASH_MODE_OFF -> "off"
                else -> "auto"
            }

            override fun status(): JSONObject {
                val currentZoom = (zoomState?.zoomRatio ?: 1f).toDouble()
                val maxZoomNow = (zoomState?.maxZoomRatio ?: 1f).toDouble()
                val caps = capabilities
                val wbId = WB_PRESETS.firstOrNull { it.mode == proState.wbMode }?.id ?: "auto"
                val flashNow = flashId()
                val flashEffective = if (lensFacing == CameraSelector.LENS_FACING_FRONT || proState.manualExposure) "off" else flashNow
                val resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                return JSONObject()
                    .put("screen", "camera")
                    .put("previewActive", hasPermission && hasAnyCamera && cameraError == null && resumed)
                    .put("appInForeground", resumed)
                    .put("cameraError", cameraError ?: JSONObject.NULL)
                    .put("lens", if (lensFacing == CameraSelector.LENS_FACING_FRONT) "front" else "back")
                    .put("flash", flashNow)
                    .put("flashEffective", flashEffective)
                    .put("zoom", currentZoom)
                    .put("maxZoom", maxZoomNow)
                    .put("capturing", isCapturing)
                    .put("preparingPhoto", viewModel.ui.value.preparingPhoto)
                    .put(
                        "capabilities",
                        JSONObject()
                            .put("hardwareLevel", caps.hardwareLevel)
                            .put("manualExposure", caps.canManualExposure)
                            .put("manualFocus", caps.canManualFocus)
                            .put("minFocusDiopters", caps.minFocusDiopters.toDouble())
                            .put("isoRange", org.json.JSONArray().put(caps.isoMin).put(caps.isoMax))
                            .put("shutterRangeNs", org.json.JSONArray().put(caps.exposureMinNs).put(caps.exposureMaxNs))
                            .put("whiteBalance", org.json.JSONArray().apply { caps.availableWb.forEach { put(it.id) } })
                            .put("flashAvailable", caps.flashAvailable)
                            .put("rawSupported", caps.rawSupported),
                    )
                    .put(
                        "pro",
                        JSONObject()
                            .put("manualExposure", proState.manualExposure)
                            .put("iso", proState.iso)
                            .put("exposureNs", proState.exposureNs)
                            .put("shutter", formatShutterNs(proState.exposureNs))
                            .put("manualFocus", proState.manualFocus)
                            .put("focusDiopters", proState.focusDiopters.toDouble())
                            .put("focusLabel", formatFocus(proState.focusDiopters))
                            .put("whiteBalance", wbId)
                            .put("histogram", proState.histogram)
                            .put("zebra", proState.zebra)
                            .put("peaking", proState.peaking)
                            .put("grid", proState.grid)
                            .put("level", proState.level),
                    )
                    .put("hint", "可继续调用 camera.configure / camera.set_pro，或 camera.capture 拍照")
            }

            override fun configure(args: JSONObject): JSONObject {
                val lensArg = args.optString("lens").trim().lowercase(Locale.US)
                if (lensArg.isNotEmpty()) {
                    val target = when (lensArg) {
                        "back" -> CameraSelector.LENS_FACING_BACK
                        "front" -> CameraSelector.LENS_FACING_FRONT
                        else -> throw AgentToolException("lens 仅支持 back / front")
                    }
                    if (target == CameraSelector.LENS_FACING_FRONT && !hasFrontCamera) {
                        throw AgentToolException("当前设备没有前置摄像头")
                    }
                    if (target != lensFacing) {
                        lensFacing = target
                        runCatching { cameraController.setZoomRatio(1f) }
                    }
                }
                if (args.has("flash") && !args.isNull("flash")) {
                    flashMode = when (args.optString("flash").trim().lowercase(Locale.US)) {
                        "off" -> ImageCapture.FLASH_MODE_OFF
                        "auto" -> ImageCapture.FLASH_MODE_AUTO
                        "on" -> ImageCapture.FLASH_MODE_ON
                        else -> throw AgentToolException("flash 仅支持 off / auto / on")
                    }
                }
                if (args.has("zoom") && !args.isNull("zoom")) {
                    val zoomValue = when (val raw = args.opt("zoom")) {
                        is Number -> raw.toFloat()
                        is String -> raw.toFloatOrNull() ?: throw AgentToolException("zoom 必须是数字")
                        else -> throw AgentToolException("zoom 必须是数字")
                    }
                    val maxZoomNow = zoomState?.maxZoomRatio ?: 10f
                    if (zoomValue < 1f || zoomValue > maxZoomNow + 0.01f) {
                        throw AgentToolException("zoom 超出范围：1.0–${String.format(Locale.US, "%.1f", maxZoomNow)}")
                    }
                    runCatching { cameraController.setZoomRatio(zoomValue) }
                        .onFailure { throw AgentToolException("当前无法设置变焦：${it.message ?: "相机未就绪"}") }
                }
                args.optJSONObject("overlays")?.let { overlays ->
                    var next = proState
                    if (overlays.has("histogram")) next = next.copy(histogram = overlays.optBoolean("histogram", next.histogram))
                    if (overlays.has("zebra")) next = next.copy(zebra = overlays.optBoolean("zebra", next.zebra))
                    if (overlays.has("peaking")) next = next.copy(peaking = overlays.optBoolean("peaking", next.peaking))
                    if (overlays.has("grid")) next = next.copy(grid = overlays.optBoolean("grid", next.grid))
                    if (overlays.has("level")) next = next.copy(level = overlays.optBoolean("level", next.level))
                    proState = next
                }
                return status()
            }

            override fun setPro(args: JSONObject): JSONObject {
                if (args.optBoolean("reset", false)) {
                    proState = proState.copy(
                        manualExposure = false,
                        manualFocus = false,
                        wbMode = CaptureRequest.CONTROL_AWB_MODE_AUTO,
                    )
                    return status()
                }
                var next = proState

                if (args.has("white_balance") && !args.isNull("white_balance")) {
                    val id = args.optString("white_balance").trim().lowercase(Locale.US)
                    val preset = WB_PRESETS.firstOrNull { it.id == id }
                        ?: throw AgentToolException("white_balance 仅支持 auto / daylight / cloudy / tungsten / fluorescent / shade")
                    if (preset.mode != CaptureRequest.CONTROL_AWB_MODE_AUTO && preset.mode !in capabilities.awbModes) {
                        throw AgentToolException(
                            "当前镜头不支持白平衡预设 $id（可用：${capabilities.availableWb.joinToString { it.id }}）",
                        )
                    }
                    next = next.copy(wbMode = preset.mode)
                }

                val isoArg = args.opt("iso")
                val shutterArg = args.opt("shutter")
                val isoAuto = (args.has("iso") && args.isNull("iso")) ||
                    (isoArg is String && isoArg.trim().equals("auto", ignoreCase = true))
                val shutterAuto = (args.has("shutter") && args.isNull("shutter")) ||
                    (shutterArg is String && shutterArg.trim().equals("auto", ignoreCase = true)) ||
                    args.optBoolean("autoExposure", false)
                if (isoAuto || shutterAuto) {
                    next = next.copy(manualExposure = false)
                } else {
                    var changed = false
                    if (args.has("iso")) {
                        if (!capabilities.canManualExposure) {
                            throw AgentToolException("当前设备/镜头未开放手动 ISO/快门（Camera2 ${capabilities.hardwareLevel}）")
                        }
                        val isoVal = when (isoArg) {
                            is Number -> isoArg.toInt()
                            is String -> isoArg.trim().toIntOrNull()
                                ?: throw AgentToolException("iso 必须是整数或 \"auto\"")
                            else -> throw AgentToolException("iso 必须是整数或 \"auto\"")
                        }
                        if (isoVal !in capabilities.isoMin..capabilities.isoMax) {
                            throw AgentToolException("ISO 超出范围：${capabilities.isoMin}–${capabilities.isoMax}")
                        }
                        next = next.copy(iso = isoVal)
                        changed = true
                    }
                    if (args.has("shutter")) {
                        if (!capabilities.canManualExposure) {
                            throw AgentToolException("当前设备/镜头未开放手动 ISO/快门（Camera2 ${capabilities.hardwareLevel}）")
                        }
                        val ns = parseShutterToNs(shutterArg ?: throw AgentToolException("shutter 不能为空"))
                        if (ns < capabilities.exposureMinNs || ns > capabilities.exposureMaxNs) {
                            throw AgentToolException(
                                "快门超出范围：${formatShutterNs(capabilities.exposureMinNs)}–${formatShutterNs(capabilities.exposureMaxNs)}",
                            )
                        }
                        next = next.copy(exposureNs = ns)
                        changed = true
                    }
                    if (changed) next = next.copy(manualExposure = true)
                }

                if (args.has("focus") && !args.isNull("focus")) {
                    val raw = args.opt("focus")
                    if (raw is String && raw.trim().equals("auto", ignoreCase = true)) {
                        next = next.copy(manualFocus = false)
                    } else {
                        if (!capabilities.canManualFocus) {
                            throw AgentToolException("当前镜头不支持手动对焦")
                        }
                        val diopters = when (raw) {
                            is Number -> raw.toFloat()
                            is String -> {
                                if (raw.trim().equals("infinity", ignoreCase = true)) 0f
                                else raw.trim().toFloatOrNull() ?: throw AgentToolException("focus 必须是 auto、infinity 或屈光度数值")
                            }
                            else -> throw AgentToolException("focus 必须是 auto、infinity 或屈光度数值")
                        }
                        if (diopters < -0.001f || diopters > capabilities.minFocusDiopters + 0.001f) {
                            throw AgentToolException(
                                "focus 超出范围：0–${String.format(Locale.US, "%.2f", capabilities.minFocusDiopters)} 屈光度（0=无限远）",
                            )
                        }
                        next = next.copy(
                            manualFocus = true,
                            focusDiopters = diopters.coerceIn(0f, capabilities.minFocusDiopters),
                        )
                    }
                }

                proState = next
                return status()
            }

            override suspend fun capture(): JSONObject {
                val pair = withContext(Dispatchers.Main.immediate) {
                    val resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                    if (!(hasPermission && hasAnyCamera && cameraError == null && resumed)) {
                        throw AgentToolException("相机预览未就绪：请确认 NanoCam 在前台、已授予相机权限并停留在相机页面")
                    }
                    suspendCancellableCoroutine<Pair<File, Boolean>> { continuation ->
                        startCapture(
                            onSaved = { file, mirror ->
                                if (continuation.isActive) continuation.resume(file to mirror)
                            },
                            onError = { message ->
                                if (continuation.isActive) continuation.resumeWithException(AgentToolException(message))
                            },
                        )
                    }
                }
                val dest = viewModel.captureFromCamera(pair.first, pair.second)
                val dimensions = withContext(Dispatchers.IO) {
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(dest.absolutePath, options)
                    options.outWidth to options.outHeight
                }
                val cameraStatus = withContext(Dispatchers.Main.immediate) { status() }
                return JSONObject()
                    .put("ok", true)
                    .put("sourcePath", dest.absolutePath)
                    .put("width", dimensions.first)
                    .put("height", dimensions.second)
                    .put("camera", cameraStatus)
                    .put("hint", "照片已进入 Studio。可调用 ai.edit 进行 Nano Banana 3 改图，或调用 looks.apply 免费调色。")
            }
        }
    }
    DisposableEffect(backend) {
        viewModel.cameraBackend = backend
        onDispose {
            if (viewModel.cameraBackend === backend) viewModel.cameraBackend = null
        }
    }

    val proActive = proState.manualExposure || proState.manualFocus || proState.wbMode != CaptureRequest.CONTROL_AWB_MODE_AUTO
    val proStatusText = buildString {
        if (proState.manualExposure) {
            append("ISO ${proState.iso} · ${formatShutterNs(proState.exposureNs)}")
        }
        if (proState.manualFocus) {
            if (isNotEmpty()) append(" · ")
            append("MF ${formatFocus(proState.focusDiopters)}")
        }
        if (proState.wbMode != CaptureRequest.CONTROL_AWB_MODE_AUTO) {
            val label = WB_PRESETS.firstOrNull { it.mode == proState.wbMode }?.label ?: "自定义"
            if (isNotEmpty()) append(" · ")
            append("WB $label")
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (previewActive) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            CameraFallback(
                hasAnyCamera = hasAnyCamera,
                cameraError = cameraError,
                showSettingsLink = hasAnyCamera && !hasPermission && deniedOnce,
                onRequestPermission = {
                    requestedOnce = true
                    permissionLauncher.launch(Manifest.permission.CAMERA)
                },
                onOpenSystemSettings = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intent) }
                },
                onPickImage = onPickImage,
                onRetry = { bindAttempt += 1 },
            )
        }

        // Top scrim
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(220.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.78f),
                            Color.Black.copy(alpha = 0.34f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )

        if (previewActive) {
            // Bottom scrim
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(340.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.50f),
                                Color.Black.copy(alpha = 0.90f),
                            ),
                        ),
                    ),
            )
            // Grid / zebra / peaking / histogram / level overlays (under the controls).
            CameraOverlayLayer(
                pro = proState,
                overlays = overlayController,
                mirror = lensFacing == CameraSelector.LENS_FACING_FRONT,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrandMark()
                Spacer(Modifier.width(9.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Nano",
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                    )
                    Text(
                        text = "Cam",
                        color = Banana,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (previewActive && lensFacing == CameraSelector.LENS_FACING_BACK) {
                    val flashIcon = when (flashMode) {
                        ImageCapture.FLASH_MODE_ON -> Icons.Rounded.FlashOn
                        ImageCapture.FLASH_MODE_OFF -> Icons.Rounded.FlashOff
                        else -> Icons.Rounded.FlashAuto
                    }
                    val flashLabel = when (flashMode) {
                        ImageCapture.FLASH_MODE_ON -> "闪光灯：开启"
                        ImageCapture.FLASH_MODE_OFF -> "闪光灯：关闭"
                        else -> "闪光灯：自动"
                    }
                    RoundIconButton(
                        icon = flashIcon,
                        contentDescription = flashLabel,
                        onClick = {
                            if (proState.manualExposure) {
                                viewModel.notify("手动曝光时闪光灯自动关闭，可在专业模式关闭手动曝光")
                            } else {
                                flashMode = when (flashMode) {
                                    ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                                    ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                                    else -> ImageCapture.FLASH_MODE_AUTO
                                }
                            }
                        },
                        size = 40.dp,
                        tint = if (proState.manualExposure) TextFaint else Color.White,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                if (previewActive) {
                    RoundIconButton(
                        icon = Icons.Rounded.Tune,
                        contentDescription = when {
                            showProDock -> "收起专业控制"
                            proActive -> "展开专业控制（手动设置中）"
                            else -> "展开专业控制"
                        },
                        onClick = { showProDock = !showProDock },
                        size = 40.dp,
                        tint = if (showProDock || proActive) Banana else Color.White,
                        borderColor = if (showProDock || proActive) Banana.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.16f),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                RoundIconButton(
                    icon = Icons.Rounded.School,
                    contentDescription = "摄影学院",
                    onClick = onOpenCoach,
                    size = 40.dp,
                )
                Spacer(Modifier.width(8.dp))
                RoundIconButton(
                    icon = Icons.Rounded.Settings,
                    contentDescription = "OpenRouter 设置",
                    onClick = onOpenSettings,
                    size = 40.dp,
                )
            }
            Spacer(Modifier.height(10.dp))
            ConnectionPill(
                connection = state.connection,
                onClick = onOpenSettings,
            )
        }

        if (previewActive) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (showProDock) {
                    // Inline control dock: every professional parameter is adjusted
                    // right here over the live viewfinder — no modal sheet/drawer.
                    ProDock(
                        capabilities = capabilities,
                        state = proState,
                        onChange = { proState = it },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                } else {
                    if (proActive && proStatusText.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.Black.copy(alpha = 0.58f))
                                .border(1.dp, Banana.copy(alpha = 0.42f), RoundedCornerShape(999.dp))
                                .clickable { showProDock = true }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = proStatusText,
                                color = Banana,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    if (maxZoom > 1.25f) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            zoomOptions.forEach { option ->
                                val selected = abs(zoomRatio - option) < 0.12f
                                PillChip(
                                    label = "${option.toInt()}×",
                                    selected = selected,
                                    onClick = {
                                        runCatching { cameraController.setZoomRatio(option) }
                                    },
                                    selectedContainer = Banana,
                                    selectedContent = BananaInk,
                                    selectedBorder = Banana,
                                    container = Color.Black.copy(alpha = 0.44f),
                                    content = TextPrimary,
                                    border = Color.White.copy(alpha = 0.16f),
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 34.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    WorksThumbnail(
                        latest = state.works.firstOrNull(),
                        onClick = onOpenWorks,
                        modifier = Modifier.align(Alignment.CenterStart),
                    )
                    ShutterButton(
                        isCapturing = isCapturing || state.preparingPhoto,
                        onClick = {
                            startCapture(
                                onSaved = { file, mirror -> viewModel.openCapturedPhoto(file, mirror) },
                                onError = { message -> viewModel.notify(message) },
                            )
                        },
                        modifier = Modifier.align(Alignment.Center),
                    )
                    if (hasFrontCamera) {
                        RoundIconButton(
                            icon = Icons.Rounded.FlipCameraAndroid,
                            contentDescription = "翻转镜头",
                            onClick = {
                                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                    CameraSelector.LENS_FACING_FRONT
                                } else {
                                    CameraSelector.LENS_FACING_BACK
                                }
                                runCatching { cameraController.setZoomRatio(1f) }
                            },
                            size = 52.dp,
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }
                }
                if (!showProDock) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "轻触画面对焦 · 双指缩放",
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 11.sp,
                    )
                }
            }
        }

        if (flashAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = flashAlpha)),
            )
        }
    }
}

@Composable
private fun WorksThumbnail(
    latest: Artwork?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberArtworkBitmap(latest?.resultPath, 256).value
    Box(
        modifier = modifier
            .size(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.50f))
            .border(1.5.dp, Color.White.copy(alpha = 0.78f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "打开作品" },
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.PhotoLibrary,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(24.dp),
            )
        }
        if (latest != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(Banana)
                    .border(1.5.dp, Color.Black.copy(alpha = 0.65f), CircleShape),
            )
        }
    }
}

@Composable
private fun ShutterButton(
    isCapturing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed || isCapturing) 0.90f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "shutterScale",
    )
    Box(
        modifier = modifier
            .size(84.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.25f))
            .border(4.dp, Banana, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = !isCapturing,
                onClick = onClick,
            )
            .semantics { contentDescription = "拍照" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(if (isCapturing) Banana.copy(alpha = 0.92f) else TextPrimary),
            contentAlignment = Alignment.Center,
        ) {
            if (isCapturing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    color = BananaInk,
                    strokeWidth = 2.6.dp,
                )
            }
        }
    }
}

@Composable
private fun CameraFallback(
    hasAnyCamera: Boolean,
    cameraError: String?,
    showSettingsLink: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onPickImage: () -> Unit,
    onRetry: () -> Unit,
) {
    val title: String
    val body: String
    when {
        !hasAnyCamera -> {
            title = "没有找到相机"
            body = "这台设备上没有可用的相机，不过你仍然可以从相册导入照片，让 Nano Banana 3 帮你改图。"
        }
        cameraError != null -> {
            title = "相机暂时不可用"
            body = "启动相机时遇到了问题：$cameraError"
        }
        else -> {
            title = "把镜头对准灵感"
            body = "NanoCam 需要相机权限才能拍照。拍完立刻用 Nano Banana 3 改图，把脑洞变成成片。"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF15151A),
                        Ink,
                        Color(0xFF17130A),
                    ),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp)
                .padding(top = 70.dp, bottom = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .clip(CircleShape)
                    .background(BananaSoft)
                    .border(1.dp, Banana.copy(alpha = 0.30f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    tint = Banana,
                    modifier = Modifier.size(38.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = body,
                color = TextMuted,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            if (hasAnyCamera && cameraError == null) {
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Banana,
                        contentColor = BananaInk,
                    ),
                    elevation = null,
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text("允许使用相机", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.height(12.dp))
            } else if (hasAnyCamera && cameraError != null) {
                Button(
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Banana,
                        contentColor = BananaInk,
                    ),
                    elevation = null,
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text("重试", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.height(12.dp))
            }
            OutlinedButton(
                onClick = onPickImage,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, PanelStroke),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Panel.copy(alpha = 0.70f),
                    contentColor = TextPrimary,
                ),
                contentPadding = PaddingValues(0.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("从相册选一张照片", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            if (showSettingsLink) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "已拒绝权限？去系统设置开启 ›",
                    color = Banana,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenSystemSettings)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

private fun hasCameraPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
