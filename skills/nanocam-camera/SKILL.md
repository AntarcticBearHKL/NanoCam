---
name: nanocam-camera
description: Control NanoCam (Android camera app) through its local MCP / HTTP agent bridge for real camera capture, manual/pro settings, Nano Banana 3 AI photo editing, local film/LUT color grading, gallery export, and photography coaching. Use when the user asks to take a photo, adjust camera settings, apply film looks/filters, AI-edit a photo via NanoCam, or learn photography with NanoCam Coach.
---

# NanoCam Camera Agent Skill

NanoCam is a native Android camera app with:
- Camera2 **Pro controls** (manual ISO / shutter / focus / white balance, histogram, zebra, focus peaking, grid, level)
- **Nano Banana 3** AI photo editing via OpenRouter (`ai.edit`, costs money)
- **Darkroom** film looks, 9 built-in LUT-style looks, custom `.cube` LUT import, manual grading (`looks.apply`, local & free)
- **Photo Coach** lessons, scene recipes and a 4-week plan (`coach.*`)
- Local artwork history (`works.*`)

All of it is exposed through a loopback MCP / HTTP bridge inside the app.

## Connection

1. Ask the user (or copy from NanoCam → Settings → **Agent 接入（MCP）**) for the **Agent Token** and confirm the bridge is enabled. The port defaults to `8787` (may be 8788–8798 if busy; check the settings card).
2. Start NanoCam and bring it to the **foreground** before camera work. Android blocks background apps from opening activities, so `app.open` alone cannot bring NanoCam forward:
   - PC / ADB: `adb forward tcp:8787 tcp:8787` then `adb shell am start -a android.intent.action.VIEW -d "nanocam://open?screen=camera"` (replace port with the settings port)
   - On-device agent (while your app is foreground): `startActivity(Intent(ACTION_VIEW, Uri.parse("nanocam://open?screen=camera")))`
   - Note: if NanoCam is backgrounded for a while, Android's cached-app freezer can freeze its process; calls then **time out** (not 401). Use a short handshake timeout (5–10 s), wake NanoCam with the deep link/`startActivity` above, then retry. Only `ai.edit` needs a long read timeout (≥180 s).
3. Talk MCP JSON-RPC 2.0 to `http://127.0.0.1:8787/mcp` with header `Authorization: Bearer <TOKEN>`, **or** use simple HTTP:
   - `GET /v1/tools` → tool descriptors
   - `POST /v1/invoke` with `{"tool":"camera.status","arguments":{}}`
   - `GET /health` (no auth) for liveness
4. Always call `tools/list` / `GET /v1/tools` before use; input schemas are authoritative.

## Core rules

- **Never invent camera results.** Only report what a tool returned. If a tool returns `isError: true`, show the message and adjust (e.g. capability unsupported, app not foreground, missing camera permission).
- **`ai.edit` costs money** (OpenRouter Nano Banana 3). Only call it when the user explicitly asked for AI editing/generation or approved the cost. Mention the estimated nature: 1K ≈ $0.04–0.05 typically; the actual `costUsd` is returned.
- **`looks.apply`, `camera.*` (except AI), `coach.*`, `works.*` are local and free.**
- `sourcePath` arguments only accept files inside NanoCam's private `files/` directory. Use `workId` whenever possible.
- Do not claim NanoCam supports RAW/DNG capture or video recording as agent tools; those are not implemented in v1.1.0.
- Do not expose tokens, API keys or private file paths unnecessarily.

## Standard flows

### 1) Take a photo and let Nano Banana 3 edit it (paid)

1. Ensure foreground + `app.open {"screen":"camera"}`. Confirm `cameraPreviewActive: true`; if false read `warning`.
2. `camera.status` → inspect `capabilities`.
3. Optional look-ahead setup:
   - `camera.configure {"overlays":{"grid":true,"histogram":true,"zebra":true}}`
   - `camera.set_pro {"iso":200,"shutter":"1/125","white_balance":"cloudy"}` (only if `capabilities.manualExposure` / WB modes allow; otherwise explain)
4. `camera.capture {}` → returns `sourcePath` and enters Studio.
5. `ai.edit {"prompt":"<edit instruction>","resolution":"1K"}` (or `presetId`: `anime`, `figure`, `cyberpunk`, `oil`, `film`, `watercolor`, `pixel`, `cinema`, `studio`, `cleanup`). Waits 10–90 s and returns `artwork`.
6. Optional free grade on the new result: `looks.apply {"workId":"<artwork.id>","lookId":"warm-film","intensity":0.6}`.
7. `works.export {"workId":"<id>"}` saves to `Pictures/NanoCam`.

If the user wants a pure AI edit of an existing work, skip camera steps: `works.list` → `ai.edit {"workId":"...","prompt":"...","useOriginal":false}`.

### 2) Free local film/LUT grading

1. Pick a work: `works.list` (latest is first) or use the latest `workId` by default.
2. Optional: `looks.list` to see built-ins (`warm-film`, `teal-orange`, `mono-silver`, `retro-faded`, `cream-portrait`, `fresh-japan`, `golden-hour`, `neon-night`, `vivid-landscape`, `none`) and imported LUTs (`lut:<id>`).
3. `looks.apply {"workId":"...","lookId":"teal-orange","intensity":0.7,"adjustments":{"exposureEv":0.1,"contrast":0.15,"highlights":-0.1,"shadows":0.1,"vignette":0.2,"grain":0.1}}`
   - Ranges: exposureEv −2..2; contrast/highlights/shadows/saturation/temperature/tint −1..1; fade/vignette/grain 0..1.
4. Export the new artwork with `works.export` if asked.

To add a custom `.cube` LUT: base64-encode the file (≤8 MB, `LUT_3D_SIZE` 2–65) and call `looks.import_lut {"fileName":"look.cube","base64":"..."}`; then use `lookId:"lut:<lutId>"`. On Windows/curl, send Chinese prompts as UTF-8 (`--data-binary @file.json`).

### 3) Teach photography using Coach

- `coach.topics` → `coach.read {"topicId":"exposure"}` (topics: exposure, histogram, focus, white-balance, raw, composition, light, video, grading).
- `coach.recipes {"scene":"night"}` for scene recipes (portrait, night, landscape, water, action, food, talking-head, vlog).
- `coach.plan` for the 4-week practice plan.
- Good teaching loop: read a topic briefly → explain 2–3 key points → have the user practice with `camera.set_pro` / `camera.configure` / `looks.apply` → review the resulting artwork.

## Manual camera notes

- Set `camera.set_pro` fields only when `camera.status.capabilities` shows support. `shutter` accepts strings like `"1/125"` or `"0.5"` (seconds) or `"auto"`; `focus` uses **diopters** (0 = infinity, larger = closer, max = `capabilities.minFocusDiopters`); `white_balance` IDs: `auto`, `daylight`, `cloudy`, `tungsten`, `fluorescent`, `shade`.
- `iso` or `shutter` numeric enables manual exposure (both fields are one manual AE state). Passing `"auto"` to either disables it. `reset:true` returns AE/AF/AWB to auto while keeping overlays.
- Manual exposure forces flash off. Switching lens resets manual exposure/focus/white balance to auto.
- `camera.configure.lens` accepts `back`/`front`; `flash` accepts `off`/`auto`/`on`; `zoom` 1.0..maxZoom. After changing lens, wait a moment / re-read `camera.status` for new capabilities.
- `overlays` keys: `histogram`, `zebra`, `peaking`, `grid`, `level`.

## Useful examples

- "帮我拍一张，然后改成日系动漫": launch foreground → `app.open camera` → `camera.capture` → `ai.edit {"presetId":"anime","resolution":"1K"}` (confirm cost) → report work id + offer `works.export`.
- "给最新这张加个胶片感，别用 AI，不花钱": `works.list` → `looks.apply {"lookId":"warm-film","intensity":0.7,"adjustments":{"grain":0.1}}` → summary.
- "ISO 和快门怎么配合？": `coach.read {"topicId":"exposure"}` + `coach.recipes {"scene":"action"}` → concise explanation + optional hands-on camera setup.
- "看看相机支持什么手动参数": ensure foreground → `app.open camera` → `camera.status` → summarize hardwareLevel, manualExposure, manualFocus, ISO/shutter ranges, WB presets.

See `docs/agent-integration.md` for the complete protocol, tool catalog, curl examples and troubleshooting.
