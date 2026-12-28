package com.nanocam.app

import android.content.ClipData
import android.content.Intent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(
    viewModel: NanoCamViewModel,
    state: AppUiState,
) {
    val studio = state.studio ?: return
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val imeVisible = WindowInsets.isImeVisible
    val hasKey = state.config.apiKey.isNotBlank()

    DisposableEffect(studio.phase) {
        view.keepScreenOn = studio.phase == StudioPhase.GENERATING
        onDispose { view.keepScreenOn = false }
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            StudioTopBar(
                isGenerating = studio.phase == StudioPhase.GENERATING,
                onBack = { viewModel.leaveStudio() },
                onOpenDarkroom = { viewModel.openDarkroom() },
            )

            ImageStage(
                studio = studio,
                onCompareChange = { viewModel.setCompareOriginal(it) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )

            when (studio.phase) {
                StudioPhase.EDITING -> EditPanel(
                    studio = studio,
                    hasKey = hasKey,
                    compact = imeVisible,
                    onPromptChange = { viewModel.updatePrompt(it) },
                    onSelectPreset = { viewModel.selectPreset(it) },
                    onResolution = { viewModel.setResolution(it) },
                    onAspectRatio = { viewModel.setAspectRatio(it) },
                    onDismissError = { viewModel.dismissError() },
                    onOpenSettings = { viewModel.openSettings() },
                    onGenerate = {
                        focusManager.clearFocus()
                        keyboard?.hide()
                        viewModel.generate()
                    },
                )

                StudioPhase.GENERATING -> GeneratingPanel(
                    startedAt = studio.startedAt,
                    onCancel = { viewModel.cancelGeneration() },
                )

                StudioPhase.DONE -> {
                    val artwork = studio.result
                    if (artwork != null) {
                        ResultPanel(
                            artwork = artwork,
                            saving = state.savingWorkId == artwork.id,
                            onSave = { viewModel.saveToGallery(artwork) },
                            onShare = { shareArtwork(context, artwork, viewModel) },
                            onEditAgain = { viewModel.editAgain() },
                            onTweak = { viewModel.tweakPrompt() },
                        )
                    }
                }
            }
        }
    }
}

private fun shareArtwork(context: android.content.Context, artwork: Artwork, viewModel: NanoCamViewModel) {
    runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            File(artwork.resultPath),
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = artwork.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "NanoCam 成片", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享成片"))
    }.onFailure {
        viewModel.notify("无法分享这张成片")
    }
}

@Composable
private fun StudioTopBar(
    isGenerating: Boolean,
    onBack: () -> Unit,
    onOpenDarkroom: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 8.dp),
    ) {
        RoundIconButton(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = if (isGenerating) "取消并返回" else "返回",
            onClick = onBack,
            size = 40.dp,
            container = Panel,
            tint = TextPrimary,
            borderColor = PanelStroke,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        ModelPill(modifier = Modifier.align(Alignment.Center))
        if (!isGenerating) {
            RoundIconButton(
                icon = Icons.Rounded.Tune,
                contentDescription = "暗房调色",
                onClick = onOpenDarkroom,
                size = 40.dp,
                container = Panel,
                tint = Banana,
                borderColor = PanelStroke,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

@Composable
private fun ImageStage(
    studio: StudioState,
    onCompareChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val result = studio.result
    val showingResult = studio.phase == StudioPhase.DONE && result != null && !studio.compareOriginal
    val displayPath = result
        ?.takeIf { studio.phase == StudioPhase.DONE && !studio.compareOriginal }
        ?.resultPath
        ?: studio.sourcePath
    val bitmap = rememberArtworkBitmap(displayPath, 1600).value
    val shape = RoundedCornerShape(28.dp)

    Box(
        modifier = modifier
            .clip(shape)
            .background(StageBg)
            .border(1.dp, PanelStroke, shape),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = if (showingResult) "AI 成片" else "原图",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = Banana,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.height(8.dp))
                Text("正在载入画面…", color = TextMuted, fontSize = 12.sp)
            }
        }

        when {
            studio.phase == StudioPhase.DONE && result != null -> CompareToggle(
                compareOriginal = studio.compareOriginal,
                onSelect = onCompareChange,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            )
            studio.phase == StudioPhase.EDITING && studio.continuedFrom != null -> OverlayBadge(
                text = "基于上一张成片",
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            )
            else -> OverlayBadge(
                text = "原图",
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            )
        }

        if (studio.phase == StudioPhase.DONE && result != null) {
            OverlayBadge(
                text = result.resolution + (result.aspectRatio?.let { " · $it" } ?: " · 原始画幅"),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
            )
        }

        if (studio.phase == StudioPhase.GENERATING) {
            GeneratingOverlay(modifier = Modifier.matchParentSize())
        }
    }
}

@Composable
private fun CompareToggle(
    compareOriginal: Boolean,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.Black.copy(alpha = 0.64f))
            .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(999.dp))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompareSegment(
            label = "成片",
            selected = !compareOriginal,
            onClick = { onSelect(false) },
        )
        CompareSegment(
            label = "原图",
            selected = compareOriginal,
            onClick = { onSelect(true) },
        )
    }
}

@Composable
private fun CompareSegment(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) Banana else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) BananaInk else TextPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@Composable
private fun OverlayBadge(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            color = TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun GeneratingOverlay(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "scan")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 2100, easing = LinearEasing)),
        label = "scanProgress",
    )
    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(Color.Black.copy(alpha = 0.32f)),
    ) {
        val y = maxHeight * progress
        Box(
            modifier = Modifier
                .offset(y = maxOf(0.dp, y - 46.dp))
                .fillMaxWidth()
                .height(48.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Banana.copy(alpha = 0.14f)),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .offset(y = y)
                .fillMaxWidth()
                .height(2.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Banana.copy(alpha = 0.25f),
                            Banana,
                            Banana.copy(alpha = 0.25f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
    }
}

@Composable
private fun EditPanel(
    studio: StudioState,
    hasKey: Boolean,
    compact: Boolean,
    onPromptChange: (String) -> Unit,
    onSelectPreset: (Preset) -> Unit,
    onResolution: (String) -> Unit,
    onAspectRatio: (String?) -> Unit,
    onDismissError: () -> Unit,
    onOpenSettings: () -> Unit,
    onGenerate: () -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 10.dp)
            .clip(shape)
            .background(Panel)
            .border(1.dp, PanelStroke, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (!compact) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = Banana,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "想让 Nano Banana 3 怎么改？",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        OutlinedTextField(
            value = studio.prompt,
            onValueChange = onPromptChange,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (compact) 54.dp else 82.dp),
            placeholder = {
                Text(
                    text = "例如：把背景换成海边日落，保留人物…",
                    color = TextFaint,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            },
            textStyle = TextStyle(
                color = TextPrimary,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            ),
            minLines = if (compact) 1 else 2,
            maxLines = if (compact) 2 else 4,
            shape = RoundedCornerShape(18.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
            keyboardActions = KeyboardActions(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = PanelRaised,
                unfocusedContainerColor = PanelRaised,
                disabledContainerColor = PanelRaised,
                focusedBorderColor = Banana.copy(alpha = 0.72f),
                unfocusedBorderColor = PanelStroke,
                disabledBorderColor = PanelStroke,
                cursorColor = Banana,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedPlaceholderColor = TextFaint,
                unfocusedPlaceholderColor = TextFaint,
            ),
        )

        if (!compact) {
            Spacer(Modifier.height(10.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(PRESETS, key = { it.id }) { preset ->
                    val selected = studio.presetId == preset.id
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (selected) Banana else PanelRaised)
                            .border(
                                width = 1.dp,
                                color = if (selected) Banana else PanelStroke,
                                shape = RoundedCornerShape(999.dp),
                            )
                            .clickable { onSelectPreset(preset) }
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = preset.emoji, fontSize = 13.sp)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = preset.label,
                            color = if (selected) BananaInk else TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            OutputSettings(
                studio = studio,
                onResolution = onResolution,
                onAspectRatio = onAspectRatio,
            )

            if (!hasKey) {
                Spacer(Modifier.height(10.dp))
                KeyNotice(onClick = onOpenSettings)
            }

            studio.error?.let { failure ->
                Spacer(Modifier.height(10.dp))
                ErrorBanner(
                    failure = failure,
                    onDismiss = onDismissError,
                    onOpenSettings = onOpenSettings,
                )
            }

            Spacer(Modifier.height(12.dp))
        } else {
            Spacer(Modifier.height(10.dp))
        }

        GenerateButton(
            enabled = studio.prompt.isNotBlank() && hasKey,
            resolution = studio.resolution,
            retry = studio.error != null,
            onClick = onGenerate,
        )
    }
}

@Composable
private fun OutputSettings(
    studio: StudioState,
    onResolution: (String) -> Unit,
    onAspectRatio: (String?) -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "清晰度",
                color = TextMuted,
                fontSize = 12.sp,
                modifier = Modifier.width(46.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RESOLUTIONS.forEach { (value, label) ->
                    PillChip(
                        label = label,
                        selected = studio.resolution == value,
                        onClick = { onResolution(value) },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "画幅",
                color = TextMuted,
                fontSize = 12.sp,
                modifier = Modifier.width(46.dp),
            )
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "original") {
                    PillChip(
                        label = "原始",
                        selected = studio.aspectRatio == null,
                        onClick = { onAspectRatio(null) },
                    )
                }
                items(ASPECT_RATIOS, key = { it }) { ratio ->
                    PillChip(
                        label = ratio,
                        selected = studio.aspectRatio == ratio,
                        onClick = { onAspectRatio(ratio) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(
    failure: GenFailure,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    var modifier = Modifier
        .fillMaxWidth()
        .clip(shape)
        .background(Danger.copy(alpha = 0.12f))
        .border(1.dp, Danger.copy(alpha = 0.32f), shape)
    if (failure.goToSettings) {
        modifier = modifier.clickable(onClick = onOpenSettings)
    }
    Row(
        modifier = modifier.padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = Danger,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = failure.title,
                color = Color(0xFFFFB4B8),
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (!failure.detail.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = failure.detail,
                    color = TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (failure.goToSettings) {
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 1.dp),
            ) {
                Text("去设置", color = Banana, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = Banana,
                    modifier = Modifier.size(16.dp),
                )
            }
        } else {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭错误提示",
                    tint = TextMuted,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun GenerateButton(
    enabled: Boolean,
    resolution: String,
    retry: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Banana,
            contentColor = BananaInk,
            disabledContainerColor = PanelRaised,
            disabledContentColor = TextFaint,
        ),
        elevation = null,
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (retry) "重新生成" else "开始改图",
            fontSize = 16.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(TextFaint.copy(alpha = 0.14f))
                .padding(horizontal = 7.dp, vertical = 3.dp),
        ) {
            Text(
                text = resolution,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun GeneratingPanel(
    startedAt: Long,
    onCancel: () -> Unit,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(200)
        }
    }
    val elapsedSec = ((now - startedAt).coerceAtLeast(0L) / 1000L).toInt()
    val phrase = when {
        elapsedSec < 6 -> "正在读懂画面里的每个细节…"
        elapsedSec < 16 -> "正在重新构图、上色和打光…"
        elapsedSec < 30 -> "正在细化纹理和光影…"
        elapsedSec < 60 -> "快好了，正在做最后润色…"
        else -> "高分辨率渲染需要多一点时间，再等等…"
    }
    val transition = rememberInfiniteTransition(label = "sparkle")
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "sparklePulse",
    )

    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 10.dp)
            .clip(shape)
            .background(Panel)
            .border(1.dp, PanelStroke, shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse
                    }
                    .clip(RoundedCornerShape(13.dp))
                    .background(Banana),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = BananaInk,
                    modifier = Modifier.size(21.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Nano Banana 3 正在改图",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = phrase,
                    color = TextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatClock(elapsedSec),
                color = Banana,
                style = MonoStyle,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(14.dp))
        IndeterminateBar(modifier = Modifier.fillMaxWidth().height(4.dp))
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "通常需要 10–60 秒，请保持页面开启",
                color = TextFaint,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .border(1.dp, PanelStroke, RoundedCornerShape(999.dp))
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "取消生成",
                    color = TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun ResultPanel(
    artwork: Artwork,
    saving: Boolean,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onEditAgain: () -> Unit,
    onTweak: () -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 10.dp)
            .clip(shape)
            .background(Panel)
            .border(1.dp, PanelStroke, shape)
            .padding(horizontal = 16.dp, vertical = 15.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(BananaSoft)
                    .border(1.dp, Banana.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = Banana,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "成片已生成",
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = metaLine(artwork),
                    color = TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(PanelRaised)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Notes,
                contentDescription = null,
                tint = TextFaint,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(14.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = artwork.prompt,
                color = TextMuted,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onSave,
            enabled = !artwork.savedToGallery && !saving,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(17.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Banana,
                contentColor = BananaInk,
                disabledContainerColor = when {
                    saving -> Banana
                    artwork.savedToGallery -> Color(0xFF182A20)
                    else -> PanelRaised
                },
                disabledContentColor = when {
                    saving -> BananaInk
                    artwork.savedToGallery -> Success
                    else -> TextFaint
                },
            ),
            elevation = null,
            contentPadding = PaddingValues(0.dp),
        ) {
            when {
                saving -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        color = BananaInk,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("正在保存…", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                }
                artwork.savedToGallery -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("已保存到相册", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                }
                else -> {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("保存到相册", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onShare,
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, PanelStroke),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = PanelRaised.copy(alpha = 0.4f),
                    contentColor = TextPrimary,
                ),
                contentPadding = PaddingValues(0.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("分享", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onEditAgain,
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, PanelStroke),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = PanelRaised.copy(alpha = 0.4f),
                    contentColor = TextPrimary,
                ),
                contentPadding = PaddingValues(0.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("继续改这张", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onTweak)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = "调整描述再生成",
                color = TextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

private fun formatClock(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d", safe / 60, safe % 60)
}

private fun metaLine(artwork: Artwork): String {
    val parts = mutableListOf<String>()
    parts += artwork.resolution
    parts += artwork.aspectRatio?.let { "画幅 $it" } ?: "原始画幅"
    parts += "耗时 ${formatDuration(artwork.elapsedMs)}"
    artwork.costUsd?.let { parts += "花费 ${formatUsd(it)}" }
    return parts.joinToString(" · ")
}
