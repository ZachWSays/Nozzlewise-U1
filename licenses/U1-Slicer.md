# Slicing engine

`android/app/src/main/jniLibs/arm64-v8a/libprusaslicer-jni.so` and the files under `android/app/src/main/java/com/u1/slicer/` come from
**Your One Slicer for Android** by taylormadearmy, <https://github.com/taylormadearmy/u1-slicer-for-android>, v5.0.15, commit `95ed8c0e`. Licence: AGPL-3.0.
The library is unmodified except for the twelve bytes described below (original SHA-256 `ef51826082b6e46ea94fb368e25e874312b3dfc1804623f461b082fce096fd0e`). `NativeLibrary.kt` is cut down to the calls Nozzlewise makes; the files in `data/` are unmodified.

Source of the library: that repository's `app/src/main/cpp`, with its engine at <https://github.com/taylormadearmy/OrcaSlicer>, commit `f3c6081993c9b7b7b704b22d0f15ec8019f3c5b3`.
The engine is **Snapmaker Orca** (2.2.4 by that project's README; its G-code says 2.3.3), a fork of **OrcaSlicer**, itself based on Bambu Studio, PrusaSlicer and Slic3r. Licence: AGPL-3.0.

`settings.txt` in `android/app/src/main/assets/slicing/` and the presets in `android/app/src/own/assets/slicing/` are made by `tools/bundle-presets.py` from <https://github.com/OrcaSlicer/OrcaSlicer> v2.5.4 and <https://github.com/Snapmaker/OrcaSlicer> v2.4.3 and v2.3.3 (AGPL-3.0), and <https://github.com/Snapmaker/snapmaker-profiles> 02.03.09.00, which that second project includes as its presets and which carries no licence file of its own.

**Changed here (26 December 2026, Nozzlewise 1.18):** eight bytes of the library, so that a profile's own `enable_prime_tower` is kept instead of always being set to 0. `tools/patch-engine.py` makes the change from the original file and says exactly what it is.

**Changed here (30 December 2026, Nozzlewise 2.1.25):** four more bytes, so that a part may be printed with a mixed filament, whose number comes after the printer's nozzles. The same tool makes the change and explains it.

**The U1 edition** has other presets: `android/app/src/u1/assets/slicing/` is made by `tools/u1-presets.py` from OrcaSlicer v2.5.4 alone (AGPL-3.0), <https://github.com/OrcaSlicer/OrcaSlicer>, and has nothing from `snapmaker-profiles`.
