package com.nanocam.app

import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class DarkroomTab(val label: String) { LOOKS("风格"), ADJUST("手动调整") }

private data class LookOption(
    val id: String,
    val name: String,
    val tagline: String,
    val group: String,
    val swatch: Long,
    val isLut: Boolean,
)

/**
 * NanoCam Darkroom: live non-destructive film/LUT grading on a downscaled preview,
 * then a full-resolution render exported as a new artwork (originals are untouched).
 */
@Composable
fun DarkroomScreen(
    session: DarkroomSession,
    savedLuts: List<SavedLut>,
    exporting: Boolean,
    onBack: () -> Unit,
    onImportLut: () -> Unit,
    onExport: (GradeRecipe, String) -> Unit,
    loadLut: (String) -> CubeLut?,
) {
    val lookOptions = remember(savedLuts) {
        FilmLooks.ALL.map { LookOption(it.id, it.name, it.tagline, it.group, it.swatch, false) } +
            savedLuts.map { saved ->
                LookOption(
                    id = "lut:${saved.id}",
                    name = saved.name,
                    tagline = "自定义 3D LUT · ${saved.size}³ · ${saved.fileName}",
                    group = "自定义 LUT",
                    swatch = 0xFF9AD0FF,
                    isLut = true,
                )
            }
    }

    var tab by remember { mutableStateOf(DarkroomTab.LOOKS) }
    var selectedLookId by remember { mutableStateOf<String?>(null) }
    var intensity by remember { mutableStateOf(1f) }
    var adjustments by remember { mutableStateOf(GradeAdjustments()) }
    var knownLutIds by remember { mutableStateOf(savedLuts.map { it.id }.toSet()) }

    LaunchedEffect(savedLuts) {
        val currentIds = savedLuts.map { it.id }.toSet()
        val fresh = savedLuts.firstOrNull { it.id !in knownLutIds }
        knownLutIds = currentIds
        if (fresh != null) {
            selectedLookId = "lut:${fresh.id}"
            tab = DarkroomTab.LOOKS
        }
    }

    val recipe = GradeRecipe(lookId = selectedLookId, intensity = intensity, adjustments = adjustments)
    val normalizedRecipe = remember(recipe) { recipe.normalized() }
    val selectedLook = lookOptions.firstOrNull { it.id == selectedLookId }

    // Preview pipeline: decode a screen-sized base once, then debounce grade renders.
    var baseBitmap by remember(session.basePath) { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember(session.basePath) { mutableStateOf<Bitmap?>(null) }
    var rendering by remember { mutableStateOf(false) }
    var renderError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(session.basePath) {
        baseBitmap = withContext(Dispatchers.IO) {
            runCatching { ImageUtils.decodeScaled(session.basePath, 960) }.getOrNull()
        }
    }

    LaunchedEffect(normalizedRecipe, baseBitmap) {
        val base = baseBitmap ?: return@LaunchedEffect
        rendering = true
        delay(110)
        renderError = null
        val result = runCatching {
            val lut = normalizedRecipe.lookId
                ?.takeIf { it.startsWith("lut:") }
                ?.removePrefix("lut:")
                ?.let { id -> withContext(Dispatchers.IO) { loadLut(id) } }
            withContext(Dispatchers.Default) {
                GradeEngine.render(base, normalizedRecipe, lut)
            }
        }
        result.onSuccess { previewBitmap = it }
            .onFailure { renderError = it.message ?: "渲染失败" }
        rendering = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                onClick = onBack,
                size = 40.dp,
                container = Panel,
                tint = TextPrimary,
                borderColor = PanelStroke,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("暗房调色", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                Text("非破坏性调色 · 导出为新作品", color = TextMuted, fontSize = 10.sp)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Panel)
                    .border(1.dp, PanelStroke, RoundedCornerShape(999.dp))
                    .clickable {
                        selectedLookId = null
                        intensity = 1f
                        adjustments = GradeAdjustments()
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text("重置", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(8.dp))
        }

        // Preview
        val stageShape = RoundedCornerShape(26.dp)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clip(stageShape)
                .background(StageBg)
                .border(1.dp, PanelStroke, stageShape),
        ) {
            val preview = previewBitmap
            if (preview != null) {
                Image(
                    bitmap = preview.asImageBitmap(),
                    contentDescription = "调色预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (renderError == null) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Banana, strokeWidth = 2.dp)
                        Spacer(Modifier.height(8.dp))
                        Text("正在载入画面…", color = TextMuted, fontSize = 12.sp)
                    } else {
                        Text(renderError ?: "渲染失败", color = Danger, fontSize = 12.sp)
                    }
                }
            }

            // Top-left look badge
            val badgeText = if (selectedLook == null || intensity <= 0.005f) {
                "原片"
            } else {
                "${selectedLook?.name ?: "LUT"} ${(intensity * 100).roundToInt()}%"
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(badgeText, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }

            if (rendering && preview != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.60f))
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(10.dp), color = Banana, strokeWidth = 1.6.dp)
                    Spacer(Modifier.width(5.dp))
                    Text("渲染中", color = TextMuted, fontSize = 10.sp)
                }
            }
        }

        // Control panel
        val panelShape = RoundedCornerShape(28.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 10.dp)
                .clip(panelShape)
                .background(Panel)
                .border(1.dp, PanelStroke, panelShape)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DarkroomTab.entries.forEach { item ->
                        PillChip(
                            label = item.label,
                            selected = tab == item,
                            onClick = { tab = item },
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (tab == DarkroomTab.LOOKS && selectedLook != null) {
                    Text(
                        text = "${selectedLook.group} · ${selectedLook.tagline}",
                        color = TextFaint,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            if (tab == DarkroomTab.LOOKS) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(lookOptions, key = { it.id }) { option ->
                        val selected = option.id == selectedLookId
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) Banana else PanelRaised)
                                .border(1.dp, if (selected) Banana else PanelStroke, RoundedCornerShape(999.dp))
                                .clickable { selectedLookId = option.id }
                                .padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(option.swatch)),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (option.isLut) "LUT · ${option.name}" else option.name,
                                color = if (selected) BananaInk else TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                    item(key = "import_lut") {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(BananaSoft)
                                .border(1.dp, Banana.copy(alpha = 0.34f), RoundedCornerShape(999.dp))
                                .clickable(onClick = onImportLut)
                                .padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddPhotoAlternate,
                                contentDescription = null,
                                tint = Banana,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("导入 .cube", color = Banana, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (selectedLookId == null) {
                    Text(
                        text = "选择一种胶片风格或导入自己的 .cube LUT；也可以切到「手动调整」逐项调色。",
                        color = TextFaint,
                        fontSize = 10.sp,
                        lineHeight = 15.sp,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("风格强度", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${(intensity * 100).roundToInt()}%",
                            color = Banana,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Slider(
                        value = intensity,
                        onValueChange = { intensity = it },
                        valueRange = 0f..1f,
                        colors = darkSliderColors(),
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 156.dp, max = 176.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    AdjustSlider(
                        label = "曝光",
                        valueText = String.format(java.util.Locale.US, "%+.2f EV", adjustments.exposureEv),
                        value = adjustments.exposureEv,
                        range = -2f..2f,
                        onChange = { adjustments = adjustments.copy(exposureEv = it) },
                    )
                    AdjustSlider(
                        label = "对比度",
                        valueText = percentSigned(adjustments.contrast),
                        value = adjustments.contrast,
                        range = -1f..1f,
                        onChange = { adjustments = adjustments.copy(contrast = it) },
                    )
                    AdjustSlider(
                        label = "高光",
                        valueText = percentSigned(adjustments.highlights),
                        value = adjustments.highlights,
                        range = -1f..1f,
                        onChange = { adjustments = adjustments.copy(highlights = it) },
                    )
                    AdjustSlider(
                        label = "阴影",
                        valueText = percentSigned(adjustments.shadows),
                        value = adjustments.shadows,
                        range = -1f..1f,
                        onChange = { adjustments = adjustments.copy(shadows = it) },
                    )
                    AdjustSlider(
                        label = "饱和度",
                        valueText = percentSigned(adjustments.saturation),
                        value = adjustments.saturation,
                        range = -1f..1f,
                        onChange = { adjustments = adjustments.copy(saturation = it) },
                    )
                    AdjustSlider(
                        label = "色温（冷 ↔ 暖）",
                        valueText = percentSigned(adjustments.temperature),
                        value = adjustments.temperature,
                        range = -1f..1f,
                        onChange = { adjustments = adjustments.copy(temperature = it) },
                    )
                    AdjustSlider(
                        label = "色调（绿 ↔ 品红）",
                        valueText = percentSigned(adjustments.tint),
                        value = adjustments.tint,
                        range = -1f..1f,
                        onChange = { adjustments = adjustments.copy(tint = it) },
                    )
                    AdjustSlider(
                        label = "褪色",
                        valueText = percentPlain(adjustments.fade),
                        value = adjustments.fade,
                        range = 0f..1f,
                        onChange = { adjustments = adjustments.copy(fade = it) },
                    )
                    AdjustSlider(
                        label = "暗角",
                        valueText = percentPlain(adjustments.vignette),
                        value = adjustments.vignette,
                        range = 0f..1f,
                        onChange = { adjustments = adjustments.copy(vignette = it) },
                    )
                    AdjustSlider(
                        label = "颗粒",
                        valueText = percentPlain(adjustments.grain),
                        value = adjustments.grain,
                        range = 0f..1f,
                        onChange = { adjustments = adjustments.copy(grain = it) },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    val summary = normalizedRecipe.summary(selectedLook?.name)
                    onExport(normalizedRecipe, summary)
                },
                enabled = previewBitmap != null && !exporting && !rendering,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(17.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Banana,
                    contentColor = BananaInk,
                    disabledContainerColor = PanelRaised,
                    disabledContentColor = TextFaint,
                ),
                elevation = null,
                contentPadding = PaddingValues(0.dp),
            ) {
                if (exporting) {
                    CircularProgressIndicator(modifier = Modifier.size(17.dp), color = BananaInk, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("正在全分辨率导出…", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                } else {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(7.dp))
                    Text("导出为新作品", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

@Composable
private fun AdjustSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(valueText, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = darkSliderColors(),
            modifier = Modifier.height(32.dp),
        )
    }
}

@Composable
private fun darkSliderColors() = SliderDefaults.colors(
    thumbColor = Banana,
    activeTrackColor = Banana,
    inactiveTrackColor = PanelRaised,
    disabledThumbColor = TextFaint,
    disabledActiveTrackColor = PanelRaised,
    disabledInactiveTrackColor = PanelRaised,
)

private fun percentSigned(value: Float): String {
    val rounded = (value * 100f).roundToInt()
    return (if (rounded >= 0) "+" else "") + rounded
}

private fun percentPlain(value: Float): String = (value * 100f).roundToInt().toString()
