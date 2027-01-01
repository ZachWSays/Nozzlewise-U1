// The phone app's own screens for the website's demo, with a pretend printer behind them. See README.md.
plugins { kotlin("multiplatform") version "2.2.20"; id("org.jetbrains.kotlin.plugin.compose") version "2.2.20"; id("org.jetbrains.compose") version "1.9.3" }

val app = file("../android/app/src")
val shared = tasks.register<SharedSource>("sharedSource") {
    from.from(app.resolve("main/java"), app.resolve("u1/java")); changes = file("changes.txt"); into = layout.buildDirectory.dir("shared")
}
val looks = tasks.register<Sync>("looks") {
    from(app.resolve("main/res")) { include("font/*.ttf", "drawable/ic_mark.xml", "drawable/ic_owl.xml") }; into(layout.buildDirectory.dir("looks/res"))
}

@OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
kotlin {
    wasmJs { outputModuleName = "app"; browser { commonWebpackConfig { outputFileName = "app.js" } }; binaries.executable() }
    sourceSets {
        all { languageSettings.optIn("kotlin.time.ExperimentalTime"); languageSettings.optIn("kotlin.js.ExperimentalWasmJsInterop") }
        wasmJsMain {
            kotlin.srcDir(shared)
            resources.srcDir(looks.map { layout.buildDirectory.dir("looks") })
            dependencies {
                implementation(compose.runtime); implementation(compose.foundation); implementation(compose.material3); implementation(compose.materialIconsExtended); implementation(compose.ui); implementation(compose.components.resources)
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2"); implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.9.5")
            }
        }
    }
}
