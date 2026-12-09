// App iPhone của expanda: giao diện Compose Multiplatform + mã dùng chung (:shared).
// Build/cài bằng ios/run.sh (Gradle tạo framework tĩnh "Expanda", Xcode gói thành app).
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Expanda"
            isStatic = true
            binaryOption("bundleId", "app.etranslator.ios.kmp")
        }
    }
    sourceSets {
        iosMain.dependencies {
            implementation(project(":shared"))
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            implementation("io.ktor:ktor-client-darwin:3.3.3")
        }
    }
}
