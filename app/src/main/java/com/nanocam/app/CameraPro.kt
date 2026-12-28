package com.nanocam.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.view.LifecycleCameraController
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.LifecycleOwner
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Capabilities & state
// ---------------------------------------------------------------------------

data class WbPreset(val mode: Int, val id: String, val label: String)

val WB_PRESETS: List<WbPreset> = listOf(
    WbPreset(CaptureRequest.CONTROL_AWB_MODE_AUTO, "auto", "自动"),
    WbPreset(CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT, "daylight", "日光"),
    WbPreset(CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT, "cloudy", "阴天"),
    WbPreset(CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT, "tungsten", "白炽灯"),
    WbPreset(CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT, "fluorescent", "荧光灯"),
    WbPreset(CaptureRequest.CONTROL_AWB_MODE_SHADE, "shade", "阴影"),
)

data class CameraCapabilities(
    val hardwareLevel: String = "未知",
    val canManualExposure: Boolean = false,
    val canManualFocus: Boolean = false,
    val isoMin: Int = 100,
    val isoMax: Int = 3200,
    val exposureMinNs: Long = 100_000L,
    val exposureMaxNs: Long = 1_000_000_000L,
    val minFocusDiopters: Float = 0f,
    val flashAvailable: Boolean = false,
    val rawSupported: Boolean = false,
    val awbModes: List<Int> = listOf(CaptureRequest.CONTROL_AWB_MODE_AUTO),
) {
    val availableWb: List<WbPreset>
        get() = WB_PRESETS.filter { it.mode == CaptureRequest.CONTROL_AWB_MODE_AUTO || it.mode in awbModes }
}

data class ProCameraState(
    val manualExposure: Boolean = false,
    val iso: Int = 200,
    val exposureNs: Long = 16_666_667L,
    val manualFocus: Boolean = false,
    val focusDiopters: Float = 0f,
    val wbMode: Int = CaptureRequest.CONTROL_AWB_MODE_AUTO,
    val histogram: Boolean = false,
    val zebra: Boolean = false,
    val peaking: Boolean = false,
    val grid: Boolean = false,
    val level: Boolean = false,
) {
    val overlayActive: Boolean get() = histogram || zebra || peaking
}

interface CameraAgentBackend {
    fun status(): JSONObject
    fun configure(args: JSONObject): JSONObject
    fun setPro(args: JSONObject): JSONObject
    suspend fun capture(): JSONObject
}

class AgentToolException(message: String) : Exception(message)

@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
fun probeCameraCapabilities(cameraInfo: CameraInfo): CameraCapabilities {
    val info = Camera2CameraInfo.from(cameraInfo)
    val levelValue = info.getCameraCharacteristic(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
    val level = when (levelValue) {
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
        else -> "UNKNOWN"
    }
    val caps = info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
    val manualSensor = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
    val rawSupported = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
    val isoRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
    val expRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
    val minFocus = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
    val awb = info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.toList()
        ?: listOf(CaptureRequest.CONTROL_AWB_MODE_AUTO)
    val flash = info.getCameraCharacteristic(CameraCharacteristics.FLASH_INFO_AVAILABLE) ?: false
    return CameraCapabilities(
        hardwareLevel = level,
        canManualExposure = manualSensor && isoRange != null && expRange != null,
        canManualFocus = manualSensor && minFocus > 0f,
        isoMin = isoRange?.lower ?: 100,
        isoMax = isoRange?.upper ?: 3200,
        exposureMinNs = expRange?.lower ?: 100_000L,
        exposureMaxNs = expRange?.upper ?: 1_000_000_000L,
        minFocusDiopters = minFocus,
        flashAvailable = flash,
        rawSupported = rawSupported,
        awbModes = awb,
    )
}

private val ISO_CANDIDATES = intArrayOf(
    25, 32, 40, 50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800,
    1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400, 8000, 10000, 12800, 25600,
)

private val SHUTTER_CANDIDATES_NS = longArrayOf(
    125_000L, 166_667L, 250_000L, 333_333L, 500_000L, 666_667L, 1_000_000L, 1_250_000L,
    1_666_667L, 2_000_000L, 2_500_000L, 3_333_333L, 4_000_000L, 5_000_000L, 6_250_000L,
    8_000_000L, 10_000_000L, 12_500_000L, 16_666_667L, 20_000_000L, 25_000_000L,
    33_333_333L, 50_000_000L, 66_666_667L, 100_000_000L, 125_000_000L, 166_666_667L,
    250_000_000L, 500_000_000L, 1_000_000_000L, 2_000_000_000L, 4_000_000_000L,
    8_000_000_000L, 15_000_000_000L, 30_000_000_000L,
)

fun isoChoices(caps: CameraCapabilities): List<Int> {
    val list = ISO_CANDIDATES.filter { it in caps.isoMin..caps.isoMax }.toMutableList()
    if (caps.isoMin !in list) list.add(0, caps.isoMin)
    if (caps.isoMax !in list) list.add(caps.isoMax)
    return list.distinct().sorted()
}

fun shutterChoices(caps: CameraCapabilities): List<Long> {
    val min = caps.exposureMinNs.coerceAtLeast(50_000L)
    val max = caps.exposureMaxNs.coerceAtMost(30_000_000_000L)
    val list = SHUTTER_CANDIDATES_NS.filter { it in min..max }.toMutableList()
    if (min !in list) list.add(0, min)
    if (max !in list) list.add(max)
    return list.distinct().sorted()
}

fun formatShutterNs(ns: Long): String {
    if (ns <= 0L) return "—"
    val seconds = ns / 1_000_000_000.0
    if (seconds >= 1.0) {
        return if (abs(seconds - seconds.roundToInt()) < 0.02) "${seconds.roundToInt()}s"
        else String.format(Locale.US, "%.1fs", seconds)
    }
    val denominator = (1_000_000_000.0 / ns).roundToInt()
    return "1/${denominator}s"
}

/** Accepts "1/125", "1/125s", "0.008", "0.008s", "8ms" or a numeric JSON value (seconds). */
fun parseShutterToNs(value: Any): Long {
    return when (value) {
        is Number -> (value.toDouble() * 1_000_000_000.0).toLong()
        is String -> {
            val text = value.trim().lowercase(Locale.US).replace(" ", "")
            when {
                text.contains('/') -> {
                    val parts = text.split('/')
                    val numerator = parts.getOrNull(0)?.toDoubleOrNull()
                        ?: throw IllegalArgumentException("无法解析快门：$value")
                    val denominator = parts.getOrNull(1)?.removeSuffix("s")?.toDoubleOrNull()
                        ?: throw IllegalArgumentException("无法解析快门：$value")
                    if (denominator <= 0.0) throw IllegalArgumentException("无法解析快门：$value")
                    (numerator / denominator * 1_000_000_000.0).toLong()
                }
                text.endsWith("ms") -> ((text.removeSuffix("ms").toDoubleOrNull()
                    ?: throw IllegalArgumentException("无法解析快门：$value")) * 1_000_000.0).toLong()
                text.endsWith("s") -> ((text.removeSuffix("s").toDoubleOrNull()
                    ?: throw IllegalArgumentException("无法解析快门：$value")) * 1_000_000_000.0).toLong()
                else -> ((text.toDoubleOrNull()
                    ?: throw IllegalArgumentException("无法解析快门：$value")) * 1_000_000_000.0).toLong()
            }
        }
        else -> throw IllegalArgumentException("无法解析快门：$value")
    }
}

fun formatFocus(diopters: Float): String {
    if (diopters <= 0.001f) return "∞ 远景"
    val meters = 1f / diopters
    return if (meters < 0.35f) {
        "≈${(meters * 100f).roundToInt()}cm"
    } else {
        "≈" + String.format(Locale.US, "%.2fm", meters)
    }
}

/**
 * Applies manual exposure / focus / white balance to a LifecycleCameraController
 * using Camera2 interop. Must be called on the main thread after the controller
 * has been bound to a lifecycle.
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
fun applyProCaptureOptions(
    controller: LifecycleCameraController,
    pro: ProCameraState,
) {
    val cameraControl = controller.cameraControl ?: throw IllegalStateException("相机尚未就绪")
    val control = Camera2CameraControl.from(cameraControl)
    val builder = CaptureRequestOptions.Builder()
    var hasOptions = false
    if (pro.manualExposure) {
        builder.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
        builder.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, pro.iso)
        builder.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, pro.exposureNs)
        builder.setCaptureRequestOption(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
        hasOptions = true
    }
    if (pro.manualFocus) {
        builder.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
        builder.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, pro.focusDiopters)
        hasOptions = true
    }
    if (pro.wbMode != CaptureRequest.CONTROL_AWB_MODE_AUTO) {
        builder.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, pro.wbMode)
        hasOptions = true
    }
    if (hasOptions) {
        control.setCaptureRequestOptions(builder.build())
    } else {
        control.clearCaptureRequestOptions()
    }
}

// ---------------------------------------------------------------------------
// Live histogram, clipping hint and focus peaking (CameraX ImageAnalysis)
// ---------------------------------------------------------------------------

data class HistogramData(
    val bins: List<Int> = List(64) { 0 },
    val highPercent: Float = 0f,
    val lowPercent: Float = 0f,
)

class CameraOverlayController {
    var histogram by mutableStateOf(HistogramData())
        private set
    var overlayFrame by mutableStateOf<ImageBitmap?>(null)
        private set

    @Volatile private var histogramEnabled = false
    @Volatile private var zebraEnabled = false
    @Volatile private var peakingEnabled = false
    @Volatile private var lastProcessMs = 0L
    @Volatile private var hadFrame = false
    private val mainHandler = Handler(Looper.getMainLooper())

    fun updateConfig(pro: ProCameraState) {
        histogramEnabled = pro.histogram
        zebraEnabled = pro.zebra
        peakingEnabled = pro.peaking
        if (!zebraEnabled && !peakingEnabled && hadFrame) {
            hadFrame = false
            mainHandler.post { overlayFrame = null }
        }
    }

    fun analyze(image: android.media.Image, rotationDegrees: Int) {
        if (!histogramEnabled && !zebraEnabled && !peakingEnabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastProcessMs < 70L) return
        lastProcessMs = now

        val plane = image.planes[0]
        val buffer = plane.buffer
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (width <= 0 || height <= 0) return

        fun yAt(x: Int, y: Int): Int {
            val xx = x.coerceIn(0, width - 1)
            val yy = y.coerceIn(0, height - 1)
            val idx = yy * rowStride + xx * pixelStride
            if (idx !in 0 until buffer.limit()) return 0
            return buffer.get(idx).toInt() and 0xFF
        }

        if (histogramEnabled) {
            val bins = IntArray(64)
            var high = 0
            var low = 0
            var total = 0
            val step = 4
            var y = 0
            while (y < height) {
                var x = 0
                while (x < width) {
                    val v = yAt(x, y)
                    bins[(v * 63) / 255]++
                    if (v >= 242) high++
                    if (v <= 12) low++
                    total++
                    x += step
                }
                y += step
            }
            val data = HistogramData(
                bins = bins.toList(),
                highPercent = if (total > 0) high * 100f / total else 0f,
                lowPercent = if (total > 0) low * 100f / total else 0f,
            )
            mainHandler.post { histogram = data }
        }

        if (zebraEnabled || peakingEnabled) {
            val rotation = rotationDegrees
            val cell = 8
            val rotatedWidth = if (rotation == 90 || rotation == 270) height else width
            val rotatedHeight = if (rotation == 90 || rotation == 270) width else height
            val maskW = (rotatedWidth / cell).coerceIn(8, 200)
            val maskH = (rotatedHeight / cell).coerceIn(8, 200)
            val pixels = IntArray(maskW * maskH)
            var any = false
            val sxStep = rotatedWidth / maskW
            val syStep = rotatedHeight / maskH

            for (my in 0 until maskH) {
                val ry = my * syStep + syStep / 2
                for (mx in 0 until maskW) {
                    val rx = mx * sxStep + sxStep / 2
                    // Map rotated preview coordinate back to the sensor buffer.
                    var sx = rx
                    var sy = ry
                    when (rotation) {
                        90 -> { sx = ry; sy = height - 1 - rx }
                        180 -> { sx = width - 1 - rx; sy = height - 1 - ry }
                        270 -> { sx = width - 1 - ry; sy = rx }
                    }
                    val center = yAt(sx, sy)
                    var color = 0
                    if (zebraEnabled && center >= 240) {
                        color = AndroidColor.argb(185, 255, 214, 64)
                        any = true
                    } else if (peakingEnabled) {
                        val gx = yAt(sx + 2, sy) - yAt(sx - 2, sy)
                        val gy = yAt(sx, sy + 2) - yAt(sx, sy - 2)
                        val grad = abs(gx) + abs(gy)
                        if (grad >= 70 && center in 24..245) {
                            color = AndroidColor.argb(205, 108, 255, 170)
                            any = true
                        }
                    }
                    pixels[my * maskW + mx] = color
                }
            }
            if (any) {
                val bitmap = Bitmap.createBitmap(pixels, maskW, maskH, Bitmap.Config.ARGB_8888)
                val imageBitmap = bitmap.asImageBitmap()
                hadFrame = true
                mainHandler.post { overlayFrame = imageBitmap }
            } else {
                hadFrame = false
                mainHandler.post { overlayFrame = null }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Compose overlays
// ---------------------------------------------------------------------------

@Composable
fun CameraGridOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val lineColor = Color.White.copy(alpha = 0.32f)
        val stroke = 1.dp.toPx()
        for (i in 1..2) {
            val x = size.width * i / 3f
            drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), stroke)
            val y = size.height * i / 3f
            drawLine(lineColor, Offset(0f, y), Offset(size.width, y), stroke)
        }
    }
}

@Composable
fun HistogramOverlay(data: HistogramData, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .width(152.dp)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.58f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("直方图", color = Color.White.copy(alpha = 0.85f), fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                text = if (data.highPercent > 0.6f) "高光 ${data.highPercent.roundToInt()}%" else "高光 OK",
                color = if (data.highPercent > 0.6f) Warning else Success,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(4.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp),
        ) {
            val bins = data.bins
            if (bins.isEmpty()) return@Canvas
            val maxValue = (bins.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
            val barWidth = size.width / bins.size
            bins.forEachIndexed { index, value ->
                val h = (value / maxValue).coerceIn(0.02f, 1f) * size.height
                val color = when {
                    index >= 58 -> Banana
                    index <= 4 -> Color(0xFF8FA8FF)
                    else -> Color.White.copy(alpha = 0.72f)
                }
                drawRect(
                    color = color,
                    topLeft = Offset(index * barWidth, size.height - h),
                    size = androidx.compose.ui.geometry.Size(barWidth + 0.5f, h),
                )
            }
        }
    }
}

@Composable
fun LevelIndicatorOverlay(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var roll by remember { mutableFloatStateOf(0f) }
    var smoothedX by remember { mutableFloatStateOf(0f) }
    var smoothedY by remember { mutableFloatStateOf(9.8f) }
    DisposableEffect(context) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val x = event.values[0]
                val y = event.values[1]
                smoothedX = smoothedX * 0.82f + x * 0.18f
                smoothedY = smoothedY * 0.82f + y * 0.18f
                roll = Math.toDegrees(atan2(-smoothedX.toDouble(), smoothedY.toDouble())).toFloat()
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (sensorManager != null && accelerometer != null) {
            sensorManager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose {
            sensorManager?.unregisterListener(listener)
        }
    }
    val level = abs(roll) < 1.5f
    val accent = if (level) Banana else Color.White.copy(alpha = 0.85f)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.Black.copy(alpha = 0.44f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .width(150.dp)
                .height(22.dp),
        ) {
            val cy = size.height / 2f
            drawLine(Color.White.copy(alpha = 0.45f), Offset(0f, cy), Offset(size.width, cy), 1.5.dp.toPx(), StrokeCap.Round)
            drawLine(accent, Offset(size.width / 2f, cy - 8.dp.toPx()), Offset(size.width / 2f, cy + 8.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
            val bubbleX = (size.width / 2f + (roll / 12f).coerceIn(-1f, 1f) * (size.width / 2f - 8.dp.toPx()))
            drawCircle(accent.copy(alpha = 0.25f), 7.dp.toPx(), Offset(bubbleX, cy))
            drawCircle(accent, 4.dp.toPx(), Offset(bubbleX, cy))
        }
    }
}

@Composable
fun CameraOverlayLayer(
    pro: ProCameraState,
    overlays: CameraOverlayController,
    mirror: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        if (pro.grid) {
            CameraGridOverlay(Modifier.fillMaxSize())
        }
        if ((pro.zebra || pro.peaking) && overlays.overlayFrame != null) {
            Image(
                bitmap = overlays.overlayFrame!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { scaleX = if (mirror) -1f else 1f },
            )
        }
        if (pro.histogram) {
            HistogramOverlay(
                data = overlays.histogram,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 128.dp, end = 14.dp),
            )
        }
        if (pro.level) {
            LevelIndicatorOverlay(
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Inline Pro dock (always inside the camera UI, never a modal sheet/drawer)
// ---------------------------------------------------------------------------

@Composable
fun ProDock(
    capabilities: CameraCapabilities,
    state: ProCameraState,
    onChange: (ProCameraState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isoList = remember(capabilities) { isoChoices(capabilities) }
    val shutterList = remember(capabilities) { shutterChoices(capabilities) }
    val wbChoices = remember(capabilities) { capabilities.availableWb }
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.64f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Banana),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "专业控制",
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            val canReset = state.manualExposure ||
                state.manualFocus ||
                state.wbMode != CaptureRequest.CONTROL_AWB_MODE_AUTO
            Text(
                text = "恢复自动",
                color = if (canReset) Banana else Color.White.copy(alpha = 0.35f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = canReset) {
                        onChange(
                            state.copy(
                                manualExposure = false,
                                manualFocus = false,
                                wbMode = CaptureRequest.CONTROL_AWB_MODE_AUTO,
                            ),
                        )
                    }
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.height(6.dp))

        if (capabilities.canManualExposure) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // ISO
                Column(Modifier.weight(1f)) {
                    val isoIndex = isoList.indexOf(state.iso).coerceAtLeast(0)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("ISO", color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        if (state.manualExposure) {
                            Text(state.iso.toString(), color = Banana, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(4.dp))
                        }
                        ProModeChip(
                            label = if (state.manualExposure) "手动" else "自动",
                            active = state.manualExposure,
                            onClick = { onChange(state.copy(manualExposure = !state.manualExposure)) },
                        )
                    }
                    Slider(
                        value = isoIndex.toFloat(),
                        onValueChange = { raw ->
                            val picked = isoList[raw.roundToInt().coerceIn(0, isoList.lastIndex)]
                            onChange(state.copy(manualExposure = true, iso = picked))
                        },
                        enabled = state.manualExposure,
                        valueRange = 0f..(isoList.size - 1).coerceAtLeast(1).toFloat(),
                        steps = (isoList.size - 2).coerceAtLeast(0),
                        modifier = Modifier.height(30.dp),
                        colors = proSliderColors(),
                    )
                }
                // Shutter
                Column(Modifier.weight(1f)) {
                    val shutterIndex = shutterList.indexOf(state.exposureNs).let {
                        if (it >= 0) it else nearestLongIndex(shutterList, state.exposureNs)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("快门", color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        if (state.manualExposure) {
                            Text(
                                text = formatShutterNs(shutterList.getOrElse(shutterIndex) { state.exposureNs }),
                                color = Banana,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        ProModeChip(
                            label = if (state.manualExposure) "手动" else "自动",
                            active = state.manualExposure,
                            onClick = { onChange(state.copy(manualExposure = !state.manualExposure)) },
                        )
                    }
                    Slider(
                        value = shutterIndex.toFloat(),
                        onValueChange = { raw ->
                            val index = raw.roundToInt().coerceIn(0, shutterList.lastIndex)
                            onChange(state.copy(manualExposure = true, exposureNs = shutterList[index]))
                        },
                        enabled = state.manualExposure,
                        valueRange = 0f..(shutterList.size - 1).coerceAtLeast(1).toFloat(),
                        steps = (shutterList.size - 2).coerceAtLeast(0),
                        modifier = Modifier.height(30.dp),
                        colors = proSliderColors(),
                    )
                }
            }
            if (state.manualExposure) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "拖动滑杆调亮度：过暗往右、过亮往左；点亮「手动」可切回自动。",
                    color = Color.White.copy(alpha = 0.58f),
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                )
            }
        } else {
            Text(
                text = "当前镜头未开放手动 ISO/快门（Camera2 ${capabilities.hardwareLevel}）",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 10.sp,
                lineHeight = 14.sp,
            )
        }

        if (capabilities.canManualFocus) {
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "对焦",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(30.dp),
                )
                Slider(
                    value = state.focusDiopters.coerceIn(0f, capabilities.minFocusDiopters),
                    onValueChange = { value -> onChange(state.copy(manualFocus = true, focusDiopters = value)) },
                    enabled = state.manualFocus,
                    valueRange = 0f..capabilities.minFocusDiopters.coerceAtLeast(0.01f),
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp),
                    colors = proSliderColors(),
                )
                if (state.manualFocus) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = formatFocus(state.focusDiopters),
                        color = Banana,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.width(64.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                ProModeChip(
                    label = if (state.manualFocus) "手动" else "自动",
                    active = state.manualFocus,
                    onClick = { onChange(state.copy(manualFocus = !state.manualFocus)) },
                )
            }
        }

        if (wbChoices.size > 1) {
            Spacer(Modifier.height(3.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "白平衡",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(8.dp))
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(wbChoices, key = { it.id }) { preset ->
                        ProDockChip(
                            label = preset.label,
                            active = state.wbMode == preset.mode,
                            onClick = { onChange(state.copy(wbMode = preset.mode)) },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(5.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "辅助",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(8.dp))
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "hist") {
                    ProDockChip("直方图", state.histogram) { onChange(state.copy(histogram = !state.histogram)) }
                }
                item(key = "zebra") {
                    ProDockChip("过曝", state.zebra) { onChange(state.copy(zebra = !state.zebra)) }
                }
                item(key = "peaking") {
                    ProDockChip("峰值对焦", state.peaking) { onChange(state.copy(peaking = !state.peaking)) }
                }
                item(key = "grid") {
                    ProDockChip("网格", state.grid) { onChange(state.copy(grid = !state.grid)) }
                }
                item(key = "level") {
                    ProDockChip("水平仪", state.level) { onChange(state.copy(level = !state.level)) }
                }
            }
        }
    }
}

@Composable
private fun ProModeChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (active) Banana else Color.White.copy(alpha = 0.10f))
            .border(1.dp, if (active) Banana else Color.White.copy(alpha = 0.20f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) BananaInk else Color.White.copy(alpha = 0.86f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun ProDockChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (active) Banana else Color.White.copy(alpha = 0.10f))
            .border(1.dp, if (active) Banana else Color.White.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) BananaInk else Color.White.copy(alpha = 0.86f),
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun proSliderColors() = SliderDefaults.colors(
    thumbColor = Banana,
    activeTrackColor = Banana,
    inactiveTrackColor = Color.White.copy(alpha = 0.22f),
    disabledThumbColor = Color.White.copy(alpha = 0.4f),
    disabledActiveTrackColor = Color.White.copy(alpha = 0.18f),
    disabledInactiveTrackColor = Color.White.copy(alpha = 0.14f),
    activeTickColor = BananaInk.copy(alpha = 0.45f),
    inactiveTickColor = Color.Transparent,
    disabledActiveTickColor = Color.Transparent,
    disabledInactiveTickColor = Color.Transparent,
)

private fun nearestLongIndex(list: List<Long>, value: Long): Int {
    if (list.isEmpty()) return 0
    var best = 0
    var bestDiff = Long.MAX_VALUE
    list.forEachIndexed { index, item ->
        val diff = abs(item - value)
        if (diff < bestDiff) {
            bestDiff = diff
            best = index
        }
    }
    return best
}
