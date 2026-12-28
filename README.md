# NanoCam 1.1.0

> 一台打开就能拍的相机：专业参数直接在取景界面调，拍完用 **Nano Banana 3** 改图，再进本地暗房做胶片/LUT 调色；内置摄影学院，并通过 **MCP / HTTP** 把全部能力开放给 Agent。

原生 Android（Kotlin + Jetpack Compose + CameraX + Camera2 Interop），不是 WebView 套壳。

| 相机 | 专业控制（取景内） | 暗房调色 | 摄影学院 |
| --- | --- | --- | --- |
| ![相机](docs/screenshots/camera.png) | ![专业控制](docs/screenshots/pro-dock.png) | ![暗房](docs/screenshots/darkroom.png) | ![摄影学院](docs/screenshots/coach.png) |

## 1. 功能总览

### 相机（直接可调，无抽屉）
- 全屏 CameraX 预览：快门、前后镜头、闪光灯自动/开/关、1×/2×/3× 变焦、轻触对焦、双指缩放。
- **专业控制内嵌在拍照界面**：点击右上角滑杆图标，取景画面上直接展开半透明控制面板（不是底部弹窗/抽屉），可边看画面边调：
  - **手动曝光**：ISO 与快门并排滑杆，点「自动/手动」即切；带「画面过暗往右、过亮往左」提示。
  - **手动对焦**：对焦距离滑杆（∞ → 最近），显示实际距离（如 ≈1.20m），配合峰值对焦使用。
  - **白平衡**：自动/日光/阴天/白炽灯/荧光灯/阴影 直接点选（按设备支持的 AWB 模式展示）。
  - **取景辅助**：直方图、过曝提示（斑马纹高亮）、峰值对焦、3×3 网格、水平仪 一键开关。
  - 手动生效时收起面板仍在取景界面上显示摘要胶囊（如 `ISO 200 · 1/125s · WB 阴天`），闪光灯自动关闭并变灰提示。
- 相机能力透明：实时探测 Camera2 硬件等级、ISO 范围、快门范围、手动对焦能力、白平衡模式、RAW 硬件支持；不支持的镜头显示原因并禁用滑杆。
- 双路径安全：设备不支持手动能力时自动停留在自动模式；切镜头自动恢复自动曝光/对焦/白平衡。

### AI 改图（Nano Banana 3 / OpenRouter）
- `google/gemini-nano-banana-3`，通过 OpenRouter Image API（`POST /api/v1/images`）发送参考图 + 提示词。
- 10 个内置改图预设（日系动漫、3D 手办、赛博朋克、厚涂油画、复古胶片、水彩手账、像素游戏、电影剧照、换棚拍背景、去除路人）+ 任意手写提示词。
- 1K / 2K / 4K 清晰度，原始画幅或 9 种比例。
- 生成中扫描线动画、状态文案、计时、取消生成；展示耗时、API 实际花费；支持继续改图、原图对比、保存相册、分享、错误中文提示。
- Key 用 Android Keystore AES/GCM 加密保存，`allowBackup=false`，不写入源码/APK/日志。

### 暗房调色（本地免费）
- 创作台右上角进入，**非破坏性**编辑：原片不被修改，导出为新作品（JPEG q95，最长边 4096）。
- **9 个原创内置胶片/电影风格**：暖阳胶片、青橙电影、银盐黑白、褪色复古、奶油人像、日系清透、落日金调、霓虹夜色、通透风光（+原片），支持 0–100% 强度混合。
- **自定义 `.cube` 3D LUT**：导入校验（2–65 级、DOMAIN、数据完整性，≤8 MB），可保存并叠加强度。
- **手动调整**：曝光（±2 EV）、对比度、高光、阴影、饱和度、色温、色调、褪色、暗角、颗粒；约 0.9 秒实时预览（960px 预览，110ms 防抖），全分辨率导出。
- 所有能力同时暴露为 Agent 工具。

### 摄影学院（Coach）
- 9 节原创中文课程：曝光三角、直方图/斑马纹/EV、对焦与景深、白平衡、RAW 与计算摄影、构图、用光、视频入门、暗房调色。
- 8 个场景配方（人像、夜景、风光、慢门流水、运动抓拍、美食静物、口播视频、旅行 Vlog/B-roll），每份含参数、步骤与避坑提示。
- 四周训练计划（曝光 → 构图 → 用光 → 后期与视频）。
- 由相机顶栏毕业帽图标或设置页进入。

### Agent 系统适配
- **本地 MCP 服务器**：`http://127.0.0.1:8787/mcp`（JSON-RPC 2.0，Streamable HTTP 风格的 JSON 响应；`initialize` / `tools/list` / `tools/call` 等）。
- **简单 HTTP**：`GET /v1/tools`、`POST /v1/invoke`，方便 BiBiAgent 类内置 Agent 直接接入。
- **20 个工具**：App 状态/导航、相机状态/配置/专业参数/拍照、AI 预设/改图/取消、作品列表/详情/打开/保存相册、风格列表/LUT 导入/暗房调色、课程/配方/训练计划。
- **深链 & 前台唤起**：`nanocam://open?screen=camera|works|studio|darkroom|coach|settings`，PC/ADB Agent 可用 `adb shell am start -a android.intent.action.VIEW -d "nanocam://open?screen=camera"` 把 App 带到前台。Android 16 的后台缓存冻结会让桥接请求超时，Agent 应先用深链把 NanoCam 带回前台再调用（握手超时设 5–10 秒，`ai.edit` 用长超时）。
- **安全**：只监听 `127.0.0.1`，每次安装随机 Bearer Token，设置页可显示/复制/开关桥接；文件工具仅允许访问 App 私有目录。
- 设置 → 「Agent 接入（MCP）」显示运行状态、端口、工具数、Token 与一键复制的 MCP 配置。
- 完整协议、工具目录、示例与排错见 [docs/agent-integration.md](docs/agent-integration.md)；Agent 技能见 [skills/nanocam-camera/SKILL.md](skills/nanocam-camera/SKILL.md)；冒烟脚本见 [tools/nanocam_agent_smoke.py](tools/nanocam_agent_smoke.py)。

## 2. 开源融合策略（为什么这样合并）

调研结论：没有一个开源项目同时具备「专业手动 + 机内 LUT + RAW 后期 + 教学 + Agent」；并且许可证差异很大。直接复制粘贴多个项目的代码会带来严重的 GPL 传染与架构冲突。因此 NanoCam 采用 **「原创实现核心功能 + 借鉴最佳交互/能力设计」** 的融合方式（见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）：

| 来源项目（许可证） | 融合到 NanoCam 的能力 |
| --- | --- |
| Open Camera（GPL-3.0+）、FreeDCam（GPL-2.0） | 手动 ISO/快门/对焦、直方图、过曝提示、峰值对焦、网格、水平仪、能力探测交互 |
| Photon Camera / bjzhou（Apache-2.0）、Zoom Box（GPL-3.0）、ImageToolbox（Apache-2.0） | 机内/后期 3D LUT、风格强度、自定义 `.cube` 导入、调色参数体系 |
| LightCraft（MIT/Apache-2.0）、Spektrafilm（GPL-3.0） | 暗房 develop 链：白平衡→曝光→高光/阴影→对比→饱和→分离色调→褪色→LUT→暗角/颗粒 |
| Focal Point Photoclass、Marc Levoy 课程、Cambridge in Colour、Strobist | 摄影学院课程结构、场景配方、四周练习计划（全部原创中文表述） |
| 无（NanoCam 原有能力） | Nano Banana 3 改图、作品历史、分享/导出 |

**新增代码均为 NanoCam 原创**，没有复制上述 GPL/CC-NC 项目的源码或素材；因此 v1.1.0 不改变原有代码的许可归属。如果后续要直接搬入 GPL 引擎（如 LightCraft Rust、PhotonCamera 多帧堆栈、LibRaw），需先把对应模块按 GPLv3 兼容方式开源并保留版权声明；Photo All（CC BY-NC）与 FilterCamera（PolyForm Noncommercial）不适合商业产品。

### 下一阶段（Phase 2）可继续融合的能力与前置条件
1. **RAW / DNG 捕获与暗房显影**：CameraX 1.4.2 `ImageCapture` 尚不支持 RAW 输出；需引入独立 Camera2 RAW 会话 + DNG 保存；若内嵌 LibRaw/LightCraft 引擎（Rust/NDK）需处理 NDK 构建与 GPL/Apache 许可。目前 `camera.status.capabilities.rawSupported` 已能提示硬件支持（测试机 A009P 为 true）。
2. **实时取景 LUT 预览**：Android 13+ 可用 AGSL RuntimeShader + TextureView `RenderEffect` 做实时胶片预览；API 29–32 需 GLES 离屏预览。当前暗房提供实时预览、拍照直出后再调色。
3. **多帧 HDR / 夜景合成**：参考 PhotonCamera 的 RAW 堆栈思路，需 NDK/Vulkan 与大量机型调校。
4. **视频专业模块**：Log/10-bit/高帧率与防抖高度依赖 OEM Camera2 支持；参考 Open Camera、Aperture、eszdman PhotonCamera 的机型适配策略。
5. **内置对话式 Agent 页面**：当前通过 MCP/HTTP 接入外部 Agent；若需要类似 BiBiAgent 的内嵌聊天页，可复用其工具循环思路 + OpenRouter 文本模型，但会增加 Token 成本与复杂度。

## 3. 构建与安装

环境：JDK 17+、Android SDK Platform 36、Build-Tools 36.0.0（`local.properties` 已指向 `C:/Programs/AndroidSDK`）。

```powershell
cd D:\Dev\nanocam
.\gradlew.bat :app:assembleDebug
C:\Programs\AndroidSDK\platform-tools\adb.exe -s 00358366A005315 install -r app\build\outputs\apk\debug\app-debug.apk
```

APK：`app/build/outputs/apk/debug/app-debug.apk`（v1.1.0，debug 签名，约 64 MB）。

本地调试种子（一次性 extra，使用后即移除，不写入 APK）：
```bash
adb shell am start -n com.nanocam.app/.MainActivity --es seed_key_b64 <base64url-key>
adb shell am start -a android.intent.action.VIEW -d "nanocam://open?screen=camera" --ez seed_agent_bridge true
```

## 4. 真机验证（2026-12-18，A009P / Android 16 / Camera2 LEVEL_3）

| 验证项 | 结果 |
| --- | --- |
| 内嵌专业控制面板 + 手动曝光滑杆（非弹窗/抽屉） | 通过：取景界面直接展开控制面板；默认安全值 ISO 200 / 1/60s（可在取景内拖滑杆）；切换手动后预览与数值实时变化、顶部图标高亮；收起后面板摘要出现，`恢复自动` 即时还原 |
| Camera2 能力探测 | 通过：LEVEL_3，手动曝光/对焦、ISO 50–3200、快门 1/51880s–33.3s、WB 六预设、闪光灯、RAW 硬件均识别 |
| 实时直方图 / 网格 / 水平仪 / 过曝提示 / 峰值对焦 | 通过：网格与水平仪正常绘制，直方图实时刷新并显示「高光 OK」；Android 分析线程稳定 |
| 离开相机页释放相机 | 通过：修复了分析器清理导致相机未释放的问题；`dumpsys media.camera` 在进入摄影学院后无 NanoCam 客户端 |
| MCP `initialize` / `tools/list` | 通过：协议 2025-03-26，20 个工具 |
| Agent `camera.capture` | 通过：返回 1416×3072 `sourcePath` 并自动进入 Studio |
| Agent `looks.apply`（青橙电影 80% + 曝光/对比/饱和/暗角/颗粒） | 通过：约 0.95 秒生成新作品，文案与画面正确 |
| 暗房 UI 实时预览 + 导出新作品 | 通过：选「青橙电影」后实时预览更新，导出后进入结果页并 Toast「调色完成，已生成新作品」 |
| 自定义 `.cube` LUT 导入 + 叠加调色 | 通过：Base64 导入 2³ 恒等 LUT，`looks.apply` 强度 0.6 生成新作品 |
| Agent `ai.edit` 真实调用 Nano Banana 3 | 通过：1K 约 19.5 秒，费用 $0.0479，抽象光影被生成为沙丘画面 |
| `/v1/invoke` 简单 HTTP + `coach.read` | 通过 |
| 深链 `nanocam://open?screen=camera` 唤起前台 | 通过：从桌面切回 NanoCam，`cameraPreviewActive=true` |
| 后台调 `app.open camera` | 按 Android 限制不弹前台：工具返回 `cameraPreviewActive=false` 与明确 `warning`，Agent 按文档用深链唤起 |
| OpenRouter Key 保留与验证 | 安装升级后 Key 仍在，设置页显示 Agent 运行中、Token 脱敏、复制按钮与 MCP 配置 |
| Python 标准库冒烟脚本 `tools/nanocam_agent_smoke.py` | 通过：App 在前台时完成 `initialize` / `notifications/initialized` / `tools/list` / `tools/call`（`coach.topics`，中文正常）；App 在后台被冻结时超时属预期，按文档用深链唤起 |

## 5. OpenRouter 接入（Nano Banana 3）

```http
POST https://openrouter.ai/api/v1/images
Authorization: Bearer <OPENROUTER_API_KEY>
Content-Type: application/json
X-Title: NanoCam
```

```json
{
  "model": "google/gemini-nano-banana-3",
  "prompt": "请基于提供的参考图片进行编辑…：\n<用户提示词>",
  "input_references": [{ "type": "image_url", "image_url": { "url": "data:image/jpeg;base64,..." } }],
  "response_format": "url",
  "resolution": "1K",
  "aspect_ratio": "1:1",
  "n": 1
}
```

- 按输出清晰度压缩参考图：1K→1792px、2K→2304px、4K→3072px，原始字节 ≤6 MB。
- 响应优先下载 `data[0].url`（缺失回退 `b64_json`），读取 `usage.cost` 与 `X-Provider-Name` / `X-Generation-Id`。
- Key 校验：`GET https://openrouter.ai/api/v1/key`。
- 计费由 OpenRouter 账户承担；只有 `ai.edit` 与界面「开始改图」会产生费用，`looks.apply` 等完全本地免费。

## 6. 项目结构

```text
app/src/main/java/com/nanocam/app/
  MainActivity.kt          入口；edge-to-edge；seed extra；nanocam:// 深链
  NanoCamApp.kt            根导航（Camera/Works/Studio/Darkroom/Coach）、图片与 LUT 选择器
  CameraScreen.kt          相机：CameraX 预览/拍照、能力探测、内嵌专业面板、Agent 后端
  CameraPro.kt             Camera2 能力探测/手动参数应用、直方图/过曝/峰值分析器、ProDock、取景辅助图层
  StudioScreen.kt          AI 改图舞台：预设/提示词/清晰度/画幅、生成/结果面板、暗房入口
  DarkroomScreen.kt        暗房：风格/LUT 选择、强度、手动调整、实时预览、导出
  CoachScreen.kt           摄影学院 UI（课程/配方/四周计划）
  CoachContent.kt          原创中文课程、8 场景配方、4 周训练计划
  FilmEngine.kt            原创调色引擎（GradeAdjustments/GradeEffect/FilmLooks/CubeLut/GradeEngine）
  LookStore.kt             自定义 .cube LUT 库（导入校验/加载）
  WorkStore.kt             作品落盘/索引（最多 24 个）
  ImageUtils.kt            EXIF 旋转/归一化/缩放/JPEG、API 参考图编码、LruCache
  OpenRouterClient.kt      OpenRouter Image API 与 Key 查询
  SecureConfig.kt          Android Keystore AES/GCM 加密保存 Key
  NanoCamViewModel.kt      状态机、生成、拍照归一化、暗房导出、LUT、Agent 操作
  AgentBridgeConfig.kt     Agent 开关与每安装随机 Token
  AgentTools.kt            20 个工具 JSON Schema + 处理器（MCP/HTTP 共用）
  AgentMcpServer.kt        127.0.0.1 回环 HTTP：/mcp、/v1/tools、/v1/invoke、/health
  Models.kt / Theme.kt / Components.kt / WorksScreen.kt / SettingsSheet.kt
docs/agent-integration.md  Agent 接入完整文档
skills/nanocam-camera/SKILL.md  Agent 技能定义
tools/nanocam_agent_smoke.py    MCP 冒烟/调用脚本（Python 标准库）
THIRD_PARTY_NOTICES.md     开源参考与许可说明
```

## 7. 数据与隐私

- 照片/成片仅存 App 私有目录 `files/works/<id>/` 与 `files/captures/`；只有用户主动保存/导出才写入公共相册 `Pictures/NanoCam`。
- 代理/桥接 Token、OpenRouter Key 均不写入日志。`ai.edit` 会把参考图与提示词发给 OpenRouter 及其模型提供方；其余工具完全本地运行。
- Agent 端口仅绑定 `127.0.0.1` 且需要 Token；不使用时在设置页关闭。`sourcePath` 工具仅接受 App 私有目录内文件。
- 历史最多保留 24 个作品；暗房导出/「保存到相册」请自行备份重要成片。

## 8. 参考与学习资源（README 之外）
- Focal Point Photoclass 2027（免费，10 单元/约 20 周，2027-01-01 开课）：https://focal-point.co/photoclass/
- Marc Levoy, Lectures on Digital Photography：https://sites.google.com/site/marclevoylectures/home
- Cambridge in Colour：https://www.cambridgeincolour.com/learn-photography-concepts.htm
- Strobist Lighting 101：https://strobist.blogspot.com/2006/03/lighting-101.html
- 开源项目参考与许可证：[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)
