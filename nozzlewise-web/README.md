# The app in the browser

The website's demo, made from the phone app's own screens: the same Kotlin source, built for the browser with Compose Multiplatform. It has the list of printers, a printer's page (Print with the live 3D view, Control, Files, Console), Appearance and the Slice tab. Behind them is a pretend Snapmaker U1. Nothing connects to a real printer. It runs on https://zachwsays.github.io/Nozzlewise-U1/.

- `changes.txt` lists which files of the phone app it takes and what it changes in them. The build stops when one of those changes no longer fits.
- `src/wasmJsMain/kotlin/app/Pretend.kt` is the pretend printer. It answers as a real one does, so the app reads it in its usual way. Prints go 20 times as fast, or 4 times while the 3D view is open.
- `java`, `android`, `androidx` and `org` stand in for what a browser doesn't have. `android/Gl.kt` has the 3D view draw with WebGL 2.
- `src/wasmJsMain/kotlin/app/Pretended.kt` takes the place of the slicer. OrcaSlicer's engine can't run in a browser, so this small one cuts the models into layers itself and draws walls, infill, supports and the tower with the chosen settings. What it makes is only to look at, and the page says so. Against the real engine, 3DBenchy comes out at 34 minutes and 10.7 g, where that says 34 minutes and 11.2 g.
- `src/wasmJsMain/kotlin/app/Samples.kt` takes the place of the 3Drop tab, with the models that `models.js` makes. 3DBenchy is in the public domain, the others are this project's own.
- A model that a visitor opens is read in the page and sent nowhere.
- `samples.py` makes the sample prints from sliced files, `filaments.py` the list of filaments.

```
cd nozzlewise-web
gradle wasmJsBrowserDistribution                        # build/dist/wasmJs/productionExecutable, about 3 minutes
gradle wasmJsBrowserDevelopmentExecutableDistribution   # larger, for trying things, under a minute
```

Needs a browser with WebAssembly garbage collection: Chrome and Edge 119, Firefox 120, Safari 18.2 or newer.
