# Third-party notices & open-source research notes

NanoCam 1.1.0's new modules (Pro camera controls, Darkroom film/LUT engine, Photo Coach, Agent/MCP bridge) were written originally for this project. The projects below were studied as **feature references**; no source files or assets were copied into NanoCam.

| Project | License | How it influenced NanoCam |
| --- | --- | --- |
| [Open Camera](https://opencamera.org.uk/) (Mark Harman) | GPL-3.0-or-later | Manual ISO/shutter/focus, histogram, zebra, focus peaking, level/grid UX |
| [FreeDCam](https://github.com/KillerInk/FreeDcam) | GPL-2.0 | Camera2 capability probing and manual-control workflow ideas |
| [PhotonCamera (eszdman)](https://github.com/eszdman/PhotonCamera) | GPL-3.0 | Emphasis on sensor capability transparency and manual control UX |
| [Photon Camera (bjzhou)](https://github.com/bjzhou/PhotonCamera) | Apache-2.0 | Real-time LUT / colour recipe product ideas, `.cube` / `.png` / `.xmp` LUT workflow reference |
| [Zoom Box Camera](https://github.com/Indukto/zoom-box) | GPL-3.0 | Film look presets, intensity slider and user-imported `.cube` UX ideas |
| [LineageOS Aperture](https://github.com/LineageOS/android_packages_apps_Aperture) | Apache-2.0 (REUSE) | Modern camera UI / Pro settings organization reference |
| [GrapheneOS Camera](https://github.com/GrapheneOS/Camera) | MIT | Privacy-first camera and QR scanning reference |
| [LightCraft for Android](https://github.com/bearcraft-studios/lightcraft-android) | MIT OR Apache-2.0 | Lightroom-style develop chain, masking/preset concepts |
| [Spektrafilm for Android](https://github.com/thetechgeekko/Spektrafilm-android) | GPL-3.0 | Film simulation workflow and LUT export concepts |
| [ImageToolbox](https://github.com/T8RIN/ImageToolbox) | Apache-2.0 | Filter chain / 3D LUT / batch processing feature benchmark |
| [FILCamera](https://github.com/c52e/filcamera) | GPL-3.0 | RAW + film simulation landscape research |
| [Photo All](https://github.com/YZH2006517/Photo-All-Android) | CC BY-NC 4.0 | Feature/UX research only; non-commercial license, no code or assets used |
| [Rawr](https://github.com/adityawarmanfw/rawr) | GPL-3.0 | RAW / Vulkan film pipeline research |

## License boundary for future fusion

- **Do not paste GPL code** (Open Camera, FreeDCam, PhotonCamera eszdman, Spektrafilm, etc.) into NanoCam unless the whole distributed app is relicensed under GPLv3 (and GPLv2-only code is avoided). 
- **Apache-2.0 / MIT** code (Photon Camera bjzhou, LightCraft, ImageToolbox, CameraX, OkHttp) can be reused with attribution/license notices; no such code is currently bundled beyond normal library dependencies.
- **CC BY-NC 4.0 / PolyForm Noncommercial** projects (Photo All, FilterCamera) are not OSI open source and are unsuitable for commercial redistribution.
- Deep native fusion (RAW/DNG capture via Camera2, LibRaw/LightCraft Rust engine, PhotonCamera multi-frame stack) should be done as isolated modules with explicit license review before shipping.

## Runtime dependencies

- AndroidX / Jetpack Compose / CameraX / Lifecycle / Core KTX — Apache-2.0
- OkHttp — Apache-2.0
- Kotlin & kotlinx.coroutines — Apache-2.0
- OpenRouter API — remote service, subject to OpenRouter terms; Nano Banana 3 is a Google model billed through OpenRouter.
