# What the Linux app brings along

- **FFmpeg 7.1.1** (LGPL 3), through Bytedeco's JavaCPP Presets (Apache 2.0). It decodes the cameras' H.264 video. Source: https://ffmpeg.org and https://github.com/bytedeco/javacpp-presets
- **Amazon Corretto 21** (GPL 2 with the Classpath Exception), the Java the app runs on. Source: https://github.com/corretto/corretto-21
- **Compose Multiplatform** (Apache 2.0) and **Skia** (BSD), which draw the screens. https://github.com/JetBrains/compose-multiplatform
- **fyne.io/systray** (Apache 2.0) and **godbus** (BSD 2), for the icon in the tray. https://github.com/fyne-io/systray
- **LWJGL 3** (BSD 3), for the 3D view. https://www.lwjgl.org
- **JCEF** (BSD 3), the way to the browser. https://github.com/chromiumembedded/java-cef
- **EasyList** and **EasyPrivacy**, by the EasyList authors (GPL 3 or CC BY-SA 3.0), the lists of adverts to block. https://easylist.to
- **OkHttp** (Apache 2.0), **ONNX Runtime** (MIT) and **JSON-java** (public domain).
- **Tailscale** (BSD 3), see Tailscale.txt.
- **AppImage type 2 runtime** (MIT), with squashfuse (BSD 2) and libfuse (LGPL 2.1) inside, only in the AppImage. It starts the one file. https://github.com/AppImage/type2-runtime
- **JSch** (BSD 3), see JSch.txt.

Fetched when they are first needed, and not part of the packages:

- **Chromium Embedded Framework** (BSD 3) with **Chromium** (BSD 3 and others), built by jcefmaven. https://github.com/jcefmaven/jcefmaven
- **OrcaSlicer** (AGPL 3) from Flathub, unchanged, run as a program of its own. https://github.com/OrcaSlicer/OrcaSlicer
