// App thử iOS (giai đoạn 0): micro iPhone, tai nghe Bluetooth, Qwen LiveTranslate 3.8 qua WebSocket.
// Build bằng ./run.sh (Gradle tạo framework tĩnh "Probe", Xcode gói thành app).
plugins {
    kotlin("multiplatform") version "2.2.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20"
    id("org.jetbrains.compose") version "1.9.0"
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Probe"
            isStatic = true
            binaryOption("bundleId", "app.etranslator.probe.kmp")
        }
    }
    sourceSets {
        iosMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation("io.ktor:ktor-client-darwin:3.3.3")
            implementation("io.ktor:ktor-client-websockets:3.3.3")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
        }
    }
}
