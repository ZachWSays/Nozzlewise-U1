import java.util.Properties

plugins {
    kotlin("jvm") version "2.2.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20"
    id("org.jetbrains.compose") version "1.9.3"
}

/** The number of the Linux and Windows apps. It says nothing about the phone app's. */
version = "0.2.35"

/** One code for two apps, as on the phone: the owner's own ("own") and the public one for the Snapmaker U1 ("u1"). Set in gradle.properties, or -Pedition=u1 for one build. They can be installed side by side. */
val u1 = findProperty("edition") == "u1"; val edition = if (u1) "u1" else "own"; val app = if (u1) "nozzlewise-u1" else "nozzlewise"
/** -Pos=windows makes the Windows app, also from Linux. Only the parts that are made for one system differ. */
val windows = findProperty("os") == "windows"
if (u1 || windows) layout.buildDirectory = file("build" + (if (windows) "-windows" else "") + (if (u1) "-u1" else "")) // each keeps its own

val phone = rootDir.resolve("../android/app/src")

/** The phone's own source, with what Linux can't do left out or put differently. See changes.txt: a change that no longer fits stops the build. */
val shared by tasks.registering(SharedSource::class) {
    from = files(phone.resolve("main/java/app/printdeck"), phone.resolve("$edition/java/app/printdeck"), phone.resolve("main/java/com/u1/slicer/data"))
    changes = rootDir.resolve("changes.txt")
    into = layout.buildDirectory.dir("shared")
}

val numbers by tasks.registering {
    val v = version.toString(); val out = layout.buildDirectory.dir("numbers"); inputs.property("v", v); inputs.property("app", app); val a = app; val public = u1; outputs.dir(out)
    doLast { out.get().asFile.resolve("BuildConfig.kt").writeText("package app.printdeck\n\n/** [APP] is what the system calls this edition: its command, folders and package. */\nobject BuildConfig { const val U1 = $public; const val APP = \"$a\"; const val NAME = \"${if (public) "Nozzlewise for U1" else "Nozzlewise"}\"; const val DEBUG = false; val TEST_SERVER = System.getProperty(\"nozzlewise.test\") != null; const val VERSION_NAME = \"$v\" }\n") }
}

/** Pictures, fonts and presets come straight from the phone app. */
val things by tasks.registering(Sync::class) {
    into(layout.buildDirectory.dir("things"))
    from(phone.resolve("main/res/font")) { into("res/font") }
    from(phone.resolve("main/res/drawable")) { include("ic_*.xml"); into("res/drawable") }
    from(phone.resolve("$edition/res/drawable-nodpi")) { into("res/drawable") }
    // OrcaSlicer here is newer than the engine in the phone app and knows other settings.
    from(phone.resolve("main/assets")) { into("assets"); exclude("slicing/settings.txt", "slicing/spool.json") }
    from("src/main/slicing") { into("assets/slicing") }
    from(phone.resolve("$edition/assets")) { into("assets") }
    from(rootDir.resolve("../docs/icon.png"))
}

kotlin {
    jvmToolchain(21)
    sourceSets.main { kotlin.srcDir(shared); kotlin.srcDir(numbers) }
}
sourceSets.main { resources.srcDir(things); resources.srcDir(phone.resolve("main/resources")) }

val ff = "7.1.1-1.5.12"; val chip = if (windows) "windows-x86_64" else "linux-x86_64"
dependencies {
    if (windows) { implementation(compose.desktop.windows_x64); runtimeOnly("org.jetbrains.skiko:skiko-awt-runtime-angle-windows-x64:0.156.1") { isTransitive = false } /* only for its libEGL and libGLESv2 */ } else implementation(compose.desktop.currentOs)
    // The interface to the browser. The browser itself, over 300 MB, is fetched when it is first needed: see Browser.kt.
    implementation("me.friwi:jcef-api:jcef-17e805a+cef-152.0.6+g708dc14+chromium-152.0.7977.83") { isTransitive = false }
    // For the 3D view: the graphics chip, by way of the system's own libEGL and libGLESv2.
    for (part in listOf("lwjgl", "lwjgl-opengles", "lwjgl-egl")) implementation("org.lwjgl:$part:3.3.6")
    for (part in listOf("lwjgl", "lwjgl-opengles")) runtimeOnly("org.lwjgl:$part:3.3.6:natives-${if (windows) "windows" else "linux"}")
    implementation("org.lwjgl:lwjgl-nfd:3.3.6"); if (windows) runtimeOnly("org.lwjgl:lwjgl-nfd:3.3.6:natives-windows") // Windows' window for choosing files
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.9.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")
    implementation("com.github.mwiede:jsch:2.28.10") // for remote access: a line to the printer
    implementation("com.microsoft.onnxruntime:onnxruntime:1.32.0")
    implementation("org.bytedeco:ffmpeg:$ff"); implementation("org.bytedeco:ffmpeg:$ff:$chip")
    implementation("org.bytedeco:javacpp:1.5.12:$chip")
    testImplementation("junit:junit:4.13.2"); testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}

// The phone's own tests, those that need nothing of a phone.
sourceSets.test { kotlin.srcDir(tasks.register<Copy>("phoneTests") {
    from("../android/app/src/test/java") { include(listOf("Ads", "Alerts", "Arrange", "Arrivals", "Calibration", "Dye", "FilamentCheck", "Finer", "Floors", "Shape", "FinishShot", "Hanging", "Haul", "Lan", "Live", "LiveVideo", "Look", "Make", "Marks", "Mix", "Mod", "Trial", "Moonraker", "Plate", "Power", "Presets", "Preview", "PrintWatcher", "PrintClock", "PrinterUpdates", "Remote", "Roll", "Route", "Scene", "Shelf", "Slicer", "Shared", "Skip").map { "**/${it}Test.kt" }) }
    // OrcaSlicer works out the softening temperature by itself, so here it stays in the printer's code.
    inputs.property("changed", 3) // a filter by itself isn't noticed
    filter { l -> l.replace("""got(setOf(1, 2)).startsWith("{if 90 <= 50}")""", """got(setOf(1, 2)).startsWith("{if min_vit")""").replace("\"{if 45 <= 50}cool", "\"{if min_vitrification_temperature <= 50}cool").replace("""startsWith("{if 45 ")""", """startsWith("{if min_vit")""").replace("assertFalse(f, \"min_vitri\" in", "assertTrue(f, \"\" in") }
    into(layout.buildDirectory.dir("phone-tests"))
}); resources.srcDir("../android/app/src/test/resources") }

compose.desktop.application {
    mainClass = "app.printdeck.MainKt"
    // The Java that goes in the packages. One from a Linux distribution leans on that distribution's libraries, and won't start on another.
    (findProperty("jdk") as String?)?.let { javaHome = it }
    jvmArgs += listOf("--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED", "--add-exports=java.desktop/sun.awt=ALL-UNNAMED", "-Xmx1g", "-XX:+ExplicitGCInvokesConcurrent", "-XX:G1PeriodicGCInterval=60000", "-XX:TrimNativeHeapInterval=30000" /* give memory back */, "--enable-native-access=ALL-UNNAMED")
    nativeDistributions {
        packageName = app; packageVersion = version.toString()
        modules("java.naming", "java.net.http", "jdk.unsupported", "java.management", "java.sql")
        appResourcesRootDir = layout.buildDirectory.dir("beside")
    }
}

// The phone's tests read its files from its own folder.
tasks.test { workingDir = rootDir.resolve("../android/app"); maxHeapSize = "2g"; systemProperties(System.getProperties().filterKeys { "$it".startsWith("nozzlewise.") }.mapKeys { "${it.key}" }); testLogging { showStandardStreams = System.getenv("SLICE") != null } }

/** For windows/package.sh: all that the app runs on, in one folder. */
tasks.register<Sync>("jars") { from(tasks.jar, configurations.runtimeClasspath); into(layout.buildDirectory.dir("jars")); duplicatesStrategy = DuplicatesStrategy.EXCLUDE }
