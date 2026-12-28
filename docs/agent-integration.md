# NanoCam Agent 接入指南（MCP / HTTP / 深链）

NanoCam 1.1.0 把相机、AI 改图、暗房调色和摄影学院统一抽象为一套 **Agent 工具总线**，并自带本地回环桥接服务。任何支持 MCP 的 Agent、或能发 HTTP 的 Agent（桌面 OpenCode / Claude / 自研 Agent，或手机上的 BiBiAgent 类 App）都可以调用。

> 所有工具都复用 App 内同一套实现：Agent 做的事和用户在界面上点按完全等价，不存在第二套“影子逻辑”。

## 1. 架构

```text
┌────────────────────────── 外部 Agent / MCP Client ──────────────────────────┐
│  OpenCode / Claude / 自定义 Agent / 手机上的 BiBiAgent                       │
└───────────────┬──────────────────────────────────────────────┬──────────────┘
                │ MCP JSON-RPC 2.0（POST /mcp）                 │ 简单 HTTP（POST /v1/invoke）
                ▼                                              ▼
┌──────────────────────── NanoCam App 进程（仅 127.0.0.1）─────────────────────┐
│ AgentMcpServer（Bearer Token）                                               │
│   → AgentToolRegistry（20 个带 JSON Schema 的工具）                          │
│        ├─ App/Navigation（app.state / app.open / 深链）                      │
│        ├─ CameraAgentBackend（CameraScreen 注册：配置 / 专业模式 / 拍照）    │
│        ├─ NanoCamViewModel（ai.edit / looks.apply / works.*）                │
│        └─ CoachContent（课程 / 配方 / 训练计划）                             │
│   → 与 Compose UI 共享同一份 ViewModel + CameraController                    │
└─────────────────────────────────────────────────────────────────────────────┘
```

- **只监听 `127.0.0.1`**（默认端口 8787，占用时自动尝试 8788–8798）。
- **必须携带每安装随机生成的 Bearer Token**（`Authorization: Bearer <token>`、`X-NanoCam-Token: <token>` 或 `?token=`）。可在 设置 → Agent 接入（MCP）查看/显示/复制/关闭。
- Token 不是 OpenRouter Key；它只是本地能力令牌，保存在 App 私有 SharedPreferences 中。Rotate API `rotateAgentToken()` 已预留，界面上可关闭桥接。
- 桥接默认开启；不申请任何额外 Android 权限。

## 2. 两步接入

### 第 1 步：把 NanoCam 带到前台

Android 10+ 限制后台应用弹出 Activity，所以 **`app.open` 只能切换 App 内部页面，不能把后台进程拉到前台**。使用相机类工具前必须先让 NanoCam 在前台（否则工具会返回明确的 `warning` / `cameraPreviewActive=false`，`camera.capture` 会报错）。

**电脑端（adb）最可靠：**

```bash
adb -s <serial> forward tcp:8787 tcp:8787
adb -s <serial> shell am start -a android.intent.action.VIEW -d "nanocam://open?screen=camera"
```

**手机上的 Agent（例如 BiBiAgent 前台调用）：**

```kotlin
context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("nanocam://open?screen=camera")).apply {
    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
})
```

深链：`nanocam://open?screen=camera|works|studio|darkroom|coach|settings`  
（也支持 `nanocam://camera` 等快捷 host。）

> **进程冻结提示**：Android 16 的缓存应用冻结（Cached App Freezer）会在 NanoCam 退到后台一段时间后冻结整个进程，此时 MCP 请求不会返回 401，而是**连接/读取超时**。Agent 客户端应把连接/握手超时设短（如 5–10 秒），超时后先用上面的深链/`startActivity` 把 NanoCam 带回前台（进程解冻、深链处理器会恢复相机页），再重试。`ai.edit` 单次调用本身可能耗时 10–90 秒，读取超时需 ≥180 秒。

### 第 2 步：拿到 Token 并选择接入方式

设置 → Agent 接入（MCP）→ 「复制 Token」或「复制 MCP 配置」。

- 界面显示：`运行中 · 127.0.0.1:8787 · 20 个工具`、`http://127.0.0.1:8787/mcp`
- 读取 Token（调试/自动化）：`adb shell run-as com.nanocam.app cat shared_prefs/nanocam_agent_bridge.xml`（仅 debug 包可 run-as）

#### A. MCP 客户端配置（Streamable HTTP / JSON 响应）

```json
{
  "mcpServers": {
    "nanocam": {
      "type": "http",
      "url": "http://127.0.0.1:8787/mcp",
      "headers": {
        "Authorization": "Bearer <TOKEN>"
      }
    }
  }
}
```

OpenCode 风格配置（字段名以你的客户端版本为准）：

```json
{
  "mcp": {
    "nanocam": {
      "type": "remote",
      "url": "http://127.0.0.1:8787/mcp",
      "headers": { "Authorization": "Bearer <TOKEN>" },
      "enabled": true
    }
  }
}
```

支持的 MCP 方法：`initialize`、`notifications/initialized`（202 无响应）、`ping`、`tools/list`、`tools/call`、`resources/list`（空）、`prompts/list`（空）。协议版本兼容 2024-11-05 / 2025-03-26 / 2025-06-18 / 2025-11-25；无状态，不需要 `Mcp-Session-Id`。工具错误按 MCP 规范以 `result.isError=true` 返回，同时提供 `structuredContent` 和文本 `content`。

> 桥接在 `127.0.0.1:8787`。如果宿主设备是手机而 Agent 在电脑上，务必先 `adb forward tcp:8787 tcp:8787`（USB 或无线 adb 均可）。

#### B. 极简 HTTP（不需要 MCP）

```http
GET  http://127.0.0.1:8787/v1/tools
POST http://127.0.0.1:8787/v1/invoke
Authorization: Bearer <TOKEN>
Content-Type: application/json; charset=utf-8
```

```json
{ "tool": "coach.read", "arguments": { "topicId": "exposure" } }
```

返回：`{"ok":true,"result":{...}}` 或 `{"ok":false,"error":"..."}`。  
`GET /health` 无需 Token，仅返回 `{"ok":true,"service":"nanocam-agent-bridge","version":"1.1.0"}`。

#### C. 给 BiBiAgent 类内置 Agent 用

1. 用 `GET /v1/tools` 或 MCP `tools/list` 拉取 20 个工具。
2. 转成 OpenAI function-calling schema：

```json
{
  "type": "function",
  "function": {
    "name": "<tool.name>",
    "description": "<tool.description>",
    "parameters": "<tool.inputSchema>"
  }
}
```

3. 收到工具调用后，把 `<name>` 与 `<arguments>` 发给 `POST /v1/invoke`（或 MCP `tools/call`）。
4. 把返回的 `result` JSON 作为 tool message 回填；`ai.edit` 是长耗时工具（10–90 秒），请把 HTTP 超时设为 ≥ 180 秒或放到后台线程。
5. 相机工具要求 NanoCam 在前台；BiBiAgent 在前台时可先 `startActivity` 打开 `nanocam://open?screen=camera`，完成拍照/生成后再回到自己的界面消费结果（作品保存在 NanoCam 私有目录，可通过 `works.export` 写入公共相册或读 `resultPath`——若跨 App 读取需要另行分享/导出）。

## 3. 工具目录（20 个）

| 工具 | 作用 | 关键参数 |
| --- | --- | --- |
| `app.state` | 当前页面、OpenRouter、作品/LUT 数量、Studio/Darkroom 状态、相机状态 | — |
| `app.open` | App 内切换页面（camera/works/studio/darkroom/coach/settings）；返回 `cameraPreviewActive` 与 `warning` | `screen` |
| `camera.status` | 镜头、闪光灯、变焦、专业参数、Camera2 能力（手动曝光/对焦、范围、WB、RAW 硬件） | — |
| `camera.configure` | 镜头/闪光灯/变焦/取景辅助开关 | `lens`, `flash`, `zoom`, `overlays{histogram,zebra,peaking,grid,level}` |
| `camera.set_pro` | 手动 ISO、快门、对焦、白平衡、恢复自动 | `iso`, `shutter`, `focus`, `white_balance`, `reset` |
| `camera.capture` | 按快门，等待归一化并进入 Studio，返回 `sourcePath`、宽高 | — |
| `ai.presets` | 列出 Nano Banana 3 改图预设 | — |
| `ai.edit` | 调用 Nano Banana 3 改图（计费，10–90 秒） | `prompt`, `presetId`, `workId?`, `sourcePath?`, `useOriginal?`, `resolution?`, `aspectRatio?` |
| `ai.cancel` | 取消进行中的生成 | — |
| `works.list` | 作品历史（最新在前） | `limit?` |
| `works.get` | 单个作品元数据 | `workId` |
| `works.open` | 在 Studio 打开指定作品 | `workId` |
| `works.export` | 成片保存到 `Pictures/NanoCam` | `workId` |
| `looks.list` | 内置胶片风格 + 已导入 LUT | — |
| `looks.import_lut` | 导入 3D `.cube`（Base64，≤8 MB，2–65 级） | `fileName`, `base64` |
| `looks.apply` | 暗房调色，生成新作品（免费、本地） | `workId?`, `sourcePath?`, `lookId?`, `lutId?`, `intensity?`, `adjustments{...}` |
| `coach.topics` | 摄影学院课程目录 | — |
| `coach.read` | 阅读一节课程正文与练习 | `topicId` |
| `coach.recipes` | 场景拍摄配方（可筛选） | `scene?` |
| `coach.plan` | 四周训练计划 | — |

完整 `inputSchema` 始终以 `tools/list` 返回为准（本表仅便于人类阅读）。

### `camera.set_pro` 语义

- `iso`: 整数（设备范围内）或 `"auto"`；`shutter`: `"1/125"`、`"0.008"`、`"8ms"`、秒数数字或 `"auto"`。
- 传 `iso` 或 `shutter` 任一数值即开启手动曝光（另一项沿用当前值）；传任一 `"auto"` 或 `autoExposure:true` 即关闭手动曝光。
- `focus`: `"auto"` 关闭手动对焦；`"infinity"` / `0` 对焦无限远；数字表示屈光度（1 / 对焦距离米），范围 `0..minFocusDiopters`（见 `camera.status.capabilities.minFocusDiopters`）。
- `white_balance`: `auto | daylight | cloudy | tungsten | fluorescent | shade`，不支持的预设会返回该镜头可用列表。
- `reset:true` 一次性恢复自动曝光/自动对焦/自动白平衡（取景辅助开关不变）。
- 设备不支持手动能力时返回明确错误；`camera.status` 会在调用前暴露能力，Agent 应先检查 `capabilities.manualExposure/manualFocus`。
- 手动曝光生效时闪光灯会被强制关闭（`flashEffective:"off"`）。

### `looks.apply` 的 `adjustments`

全部可选：`exposureEv`（-2..2）、`contrast`、`highlights`、`shadows`、`saturation`、`temperature`、`tint`（-1..1）、`fade`、`vignette`、`grain`（0..1）。  
内置 `lookId`：`none`、`warm-film`、`teal-orange`、`mono-silver`、`retro-faded`、`cream-portrait`、`fresh-japan`、`golden-hour`、`neon-night`、`vivid-landscape`；导入的 LUT 用 `lutId` 或 `lookId:"lut:<lutId>"`。  
输出为新作品（原图不修改，JPEG q95，默认最长边 4096）；`intensity` 控制风格强度 0–1。

## 4. 推荐 Agent 工作流

### 流程 A：拍照 → Nano Banana 3 改图 → 保存

```text
(前台前提) adb shell am start -a android.intent.action.VIEW -d "nanocam://open?screen=camera"
1. app.open {screen:"camera"}                        → 确认 cameraPreviewActive=true
2. camera.status                                     → 检查能力
3. camera.set_pro {iso:200, shutter:"1/125", white_balance:"cloudy"}   (可选)
   camera.configure {overlays:{grid:true, histogram:true}}             (可选)
4. camera.capture                                    → 返回 sourcePath，进入 Studio（此时相机预览释放）
5. ai.edit {prompt:"把背景换成海边日落，保留人物特征。", resolution:"1K"}
                                                     → 返回 artwork.id / artwork.resultPath
6. works.export {workId:"<id>"}                       → 保存到 Pictures/NanoCam
```

### 流程 B：只做本地暗房调色（不花 API 费用）

```text
1. works.list {limit:5}                              → 取最新作品 id
2. looks.apply {workId:"<id>", lookId:"teal-orange", intensity:0.7,
                adjustments:{exposureEv:0.1, contrast:0.15, vignette:0.2, grain:0.1}}
3. works.export {workId:"<新作品 id>"}
```

### 流程 C：教学 / 带练

```text
coach.topics → coach.read {topicId:"exposure"} → coach.recipes {scene:"night"} → coach.plan
```

Agent 可以先读取课程的 `practice` 字段，然后引导用户用 `camera.set_pro` 做对应练习（例如 1/30s vs 1/500s）。

## 5. 调用示例

```bash
TOKEN="<TOKEN>"
# MCP initialize
curl -s http://127.0.0.1:8787/mcp -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json; charset=utf-8' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"curl","version":"1.0"}}}'

# 列工具
curl -s http://127.0.0.1:8787/mcp -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json; charset=utf-8' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}'

# 拍照
curl -s http://127.0.0.1:8787/mcp -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json; charset=utf-8' \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"camera.capture","arguments":{}}}'

# 简单 HTTP：读取课程
curl -s http://127.0.0.1:8787/v1/invoke -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json; charset=utf-8' \
  -d '{"tool":"coach.read","arguments":{"topicId":"video"}}'
```

Windows 下若用 curl 发送中文 JSON，请把 JSON 保存为 UTF-8 文件并用 `--data-binary @body.json`，避免终端编码把中文变成 `?`。

## 6. 错误与安全

- **未授权**：`401 {"error":"unauthorized"}`；确认已复制正确 Token，且没有多余空格。
- **请求超时 / 连接无响应**：NanoCam 进程在后台被系统冻结，或未执行 `adb forward`。先确认 `adb forward --list`，再用深链唤起前台；不要用 180 秒长超时去等握手（建议握手 5–10 秒，仅 `ai.edit` 用长超时）。
- **相机工具返回 `相机页面未打开`**：先让 NanoCam 前台并 `app.open {screen:"camera"}`；若在后台，使用深链唤到前台。
- **`相机预览未就绪`**：检查相机权限；确认 App 在前台（`appInForeground:true`）。
- **驱动不支持**：`camera.set_pro` 会返回能力错误和可用范围；失败不会破坏现有自动模式。
- **费用**：只有 `ai.edit` 会调用 OpenRouter 并产生费用；`looks.apply` 完全本地免费。MCP `initialize` 的 instructions 已提示 Agent 在用户未明确要求改图前先征求同意。
- **文件访问**：`sourcePath` 只接受 NanoCam 私有目录（`/data/user/0/com.nanocam.app/files/...`）内的文件，防止 Agent 越权读取其它文件。
- **不要暴露端口到公网**：服务只绑定 `127.0.0.1`；请勿用 adb reverse/端口转发把它暴露给不可信网络。不用时在设置中关闭「Agent 接入（MCP）」。
- **调试/自动化**：`--es seed_key_b64 <base64url>` 写入 OpenRouter Key；`--es seed_agent_bridge 1` 开启桥接；这些都只用于本地测试，不会写入 APK。
- **前台唤起**：见第 2 节；深链 `nanocam://open?screen=camera` 是 PC/ADB Agent 最可靠的方式。

## 7. 验证脚本

`tools/nanocam_agent_smoke.py` 用标准库实现了 MCP 握手、`tools/list`、`app.state`，也可指定任意工具调用：

```bash
adb forward tcp:8787 tcp:8787
python tools/nanocam_agent_smoke.py --token <TOKEN>
python tools/nanocam_agent_smoke.py --token <TOKEN> --tool coach.read --args '{"topicId":"exposure"}'
```
