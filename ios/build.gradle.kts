// App iPhone của expanda: giao diện Compose Multiplatform + mã dùng chung (:shared).
// Build/cài bằng ios/run.sh (Gradle tạo framework tĩnh "Expanda", Xcode gói thành app).
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

// ONNX Runtime 1.28.0 (framework tĩnh) cho Silero VAD + Whisper tiny + ECAPA: ios/fetch_onnxruntime.sh tải về .deps/.
val ort = rootProject.file(".deps/onnxruntime.xcframework")
fun ortSlice(target: KotlinNativeTarget) = ort.resolve(if (target.name == "iosArm64") "ios-arm64" else "ios-arm64_x86_64-simulator")

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.compilations.getByName("main").cinterops.create("ort") {
            definitionFile.set(project.file("src/nativeInterop/cinterop/ort.def"))
            compilerOpts("-F${ortSlice(target)}")
        }
        target.binaries.framework {
            baseName = "Expanda"
            isStatic = true
            binaryOption("bundleId", "app.etranslator.ios.kmp")
        }
        // Framework tĩnh: Xcode liên kết ONNX Runtime (project.yml). Test là file chạy riêng nên tự liên kết.
        target.binaries.all {
            if (this !is org.jetbrains.kotlin.gradle.plugin.mpp.Framework) {
                linkerOpts("-F${ortSlice(target)}", "-framework", "onnxruntime", "-lc++", "-framework", "CoreML", "-framework", "Foundation")
            }
        }
    }
    sourceSets {
        iosMain.dependencies {
            implementation(project(":shared"))
            implementation(project(":ui"))
            implementation("org.jetbrains.compose.ui:ui-backhandler:1.9.0")
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            implementation("io.ktor:ktor-client-darwin:3.3.3")
        }
        iosTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// Test chạy trên Simulator đọc mô hình và số liệu tham chiếu thẳng từ repo (app/src/main/assets, app/src/test/resources).
tasks.withType<KotlinNativeSimulatorTest>().configureEach {
    environment("SIMCTL_CHILD_EXPANDA_REPO", rootDir.absolutePath)
}

tasks.matching { it.name.startsWith("cinteropOrt") }.configureEach {
    doFirst {
        check(ort.resolve("ios-arm64").isDirectory) { "Chưa có ONNX Runtime: chạy ios/fetch_onnxruntime.sh" }
    }
}
