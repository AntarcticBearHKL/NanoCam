package com.nanocam.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    config: AppConfig,
    connection: ApiConnection,
    agent: AgentBridgeStatus,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onOpenCoach: () -> Unit,
    onToggleAgentBridge: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current

    var keyInput by remember { mutableStateOf(config.apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var justSaved by remember { mutableStateOf(false) }
    var showToken by remember { mutableStateOf(false) }
    var copiedLabel by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(copiedLabel) {
        if (copiedLabel != null) {
            delay(1600)
            copiedLabel = null
        }
    }

    LaunchedEffect(config.apiKey) {
        keyInput = config.apiKey
    }

    val trimmed = keyInput.trim()
    val busy = justSaved && connection.status == ConnStatus.CHECKING
    val waitingSuccess = justSaved && connection.status == ConnStatus.CONNECTED
    val canSave = trimmed.isNotEmpty() && !busy && !waitingSuccess

    LaunchedEffect(connection.status, justSaved) {
        if (justSaved && connection.status == ConnStatus.CONNECTED) {
            delay(700)
            onDismiss()
        }
    }

    val submit = {
        if (canSave) {
            justSaved = true
            focusManager.clearFocus()
            keyboard?.hide()
            onSave(trimmed)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Panel,
        contentColor = TextPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                width = 40.dp,
                height = 4.dp,
                color = TextFaint,
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "OpenRouter 设置",
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "连接你的 API Key，解锁 Nano Banana 3 改图",
                        color = TextMuted,
                        fontSize = 12.sp,
                    )
                }
                RoundIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "关闭设置",
                    onClick = onDismiss,
                    size = 36.dp,
                    container = PanelRaised,
                    tint = TextMuted,
                    borderColor = PanelStroke,
                )
            }

            Spacer(Modifier.height(14.dp))

            // Pinned model
            val modelShape = RoundedCornerShape(16.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(modelShape)
                    .background(PanelRaised.copy(alpha = 0.72f))
                    .border(1.dp, PanelStroke, modelShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Banana),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = BananaInk,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "模型 · $OPENROUTER_MODEL_LABEL",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = OPENROUTER_MODEL,
                        color = TextMuted,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(BananaSoft)
                        .border(1.dp, Banana.copy(alpha = 0.32f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "图像编辑",
                        color = Banana,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            ConnectionCard(connection = connection)

            Spacer(Modifier.height(14.dp))
            Text(
                text = "API Key",
                color = TextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
            )
            OutlinedTextField(
                value = keyInput,
                onValueChange = { value ->
                    keyInput = value.filterNot { it.isWhitespace() }
                    justSaved = false
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = {
                    Text(
                        text = "sk-or-v1-…",
                        color = TextFaint,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                },
                textStyle = TextStyle(
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace,
                ),
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (keyInput.isEmpty()) {
                            Text(
                                text = "粘贴",
                                color = Banana,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        val pasted = clipboard.getText()?.text
                                        if (!pasted.isNullOrBlank()) {
                                            keyInput = pasted.filterNot { it.isWhitespace() }
                                            justSaved = false
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable { showKey = !showKey },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showKey) "隐藏 Key" else "显示 Key",
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(16.dp),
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

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { submit() },
                enabled = canSave,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Banana,
                    contentColor = BananaInk,
                    disabledContainerColor = when {
                        busy -> Banana.copy(alpha = 0.62f)
                        waitingSuccess -> Color(0xFF182A20)
                        else -> PanelRaised
                    },
                    disabledContentColor = when {
                        busy -> BananaInk
                        waitingSuccess -> Success
                        else -> TextFaint
                    },
                ),
                elevation = null,
                contentPadding = PaddingValues(0.dp),
            ) {
                when {
                    busy -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(17.dp),
                            color = BananaInk,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("正在验证…", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    waitingSuccess -> {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("连接成功", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (trimmed.isNotEmpty() && trimmed == config.apiKey && config.apiKey.isNotBlank()) {
                                "重新验证"
                            } else {
                                "保存并验证"
                            },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { uriHandler.openUri("https://openrouter.ai/settings/keys") }
                    .padding(horizontal = 6.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "还没有 Key？去 OpenRouter 创建",
                    color = Banana,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = Banana,
                    modifier = Modifier.size(14.dp),
                )
            }

            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = TextFaint,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(13.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Key 仅保存在这台手机上，由 Android Keystore 加密，不会写入安装包或日志。改图时会将参考照片与提示词发送给 OpenRouter 及其模型提供方。",
                    color = TextFaint,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
            }

            if (config.apiKey.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            justSaved = false
                            onClear()
                            onDismiss()
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "移除已保存的 Key",
                        color = Danger.copy(alpha = 0.92f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Photo Coach entry.
            val coachShape = RoundedCornerShape(16.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(coachShape)
                    .background(PanelRaised.copy(alpha = 0.72f))
                    .border(1.dp, PanelStroke, coachShape)
                    .clickable(onClick = onOpenCoach)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(BananaSoft)
                        .border(1.dp, Banana.copy(alpha = 0.3f), RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.School,
                        contentDescription = null,
                        tint = Banana,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("摄影学院", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("曝光、构图、用光、视频参数与 4 周训练计划", color = TextMuted, fontSize = 11.sp, lineHeight = 15.sp)
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp),
                )
            }

            Spacer(Modifier.height(10.dp))

            // Agent bridge (local MCP + REST).
            val agentShape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(agentShape)
                    .background(PanelRaised.copy(alpha = 0.72f))
                    .border(1.dp, PanelStroke, agentShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Agent 接入（MCP）", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = when {
                                !agent.enabled -> "已关闭 · 开启后本机回环服务 127.0.0.1"
                                agent.running -> "运行中 · 127.0.0.1:${agent.port} · ${agent.tools} 个工具"
                                else -> "启动失败：${agent.error ?: "未知错误"}"
                            },
                            color = when {
                                agent.enabled && agent.running -> Success
                                agent.enabled && !agent.running -> Danger
                                else -> TextMuted
                            },
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                    Switch(
                        checked = agent.enabled,
                        onCheckedChange = onToggleAgentBridge,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = BananaInk,
                            checkedTrackColor = Banana,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = PanelRaised,
                            uncheckedBorderColor = PanelStroke,
                        ),
                    )
                }
                if (agent.enabled && agent.running) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = agent.url,
                        color = Banana,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (showToken) agent.token else "Token " + "•".repeat(12),
                            color = TextMuted,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                        )
                        Text(
                            text = if (showToken) "隐藏" else "显示",
                            color = Banana,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showToken = !showToken }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AgentActionChip(
                            label = if (copiedLabel == "token") "已复制 Token" else "复制 Token",
                            modifier = Modifier.weight(1f),
                        ) {
                            clipboard.setText(AnnotatedString(agent.token))
                            copiedLabel = "token"
                        }
                        AgentActionChip(
                            label = if (copiedLabel == "config") "已复制配置" else "复制 MCP 配置",
                            modifier = Modifier.weight(1f),
                        ) {
                            val config = buildMcpConfig(agent)
                            clipboard.setText(AnnotatedString(config))
                            copiedLabel = "config"
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "仅监听 127.0.0.1 并校验 Bearer Token。电脑端先 adb forward tcp:${agent.port} tcp:${agent.port}；手机上的 Agent 可直接连 URL。支持 MCP initialize / tools/list / tools/call。",
                        color = TextFaint,
                        fontSize = 10.sp,
                        lineHeight = 15.sp,
                    )
                }
            }
        }
    }
}

private fun buildMcpConfig(agent: AgentBridgeStatus): String = """
{
  "mcpServers": {
    "nanocam": {
      "type": "http",
      "url": "${agent.url}",
      "headers": {
        "Authorization": "Bearer ${agent.token}"
      }
    }
  }
}
""".trimIndent()

@Composable
private fun AgentActionChip(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(BananaSoft)
            .border(1.dp, Banana.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Banana, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun ConnectionCard(connection: ApiConnection) {
    val accent: Color
    val title: String
    val detail: String
    when (connection.status) {
        ConnStatus.NO_KEY -> {
            accent = Warning
            title = "尚未连接 OpenRouter"
            detail = "保存你的 API Key 后，就可以让 Nano Banana 3 改图。"
        }
        ConnStatus.CHECKING -> {
            accent = Banana
            title = "正在验证 API Key…"
            detail = "正在连接 OpenRouter。"
        }
        ConnStatus.CONNECTED -> {
            accent = Success
            title = "已连接 OpenRouter"
            detail = connection.message ?: "Key 有效 · 可以开始改图"
        }
        ConnStatus.FAILED -> {
            accent = Danger
            title = "连接失败"
            detail = connection.message ?: "请检查 Key 与网络后重试。"
        }
    }
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(accent.copy(alpha = 0.09f))
            .border(1.dp, accent.copy(alpha = 0.28f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            if (connection.status == ConnStatus.CHECKING) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    color = accent,
                    strokeWidth = 2.dp,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = detail,
                color = TextMuted,
                fontSize = 11.sp,
                lineHeight = 16.sp,
            )
        }
    }
}
