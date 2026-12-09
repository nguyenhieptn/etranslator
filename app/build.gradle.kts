import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.etranslator"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.etranslator"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        // Chỉ build cho arm64 (Galaxy S25): bớt thư viện native của các ABI khác.
        ndk { abiFilters += "arm64-v8a" }
    }

    // Mô hình ONNX trong assets (lid/, vad/): không nén để nạp nhanh.
    androidResources { noCompress += "onnx" }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // Unit test chạy trên JVM: các API Android (Log, SystemClock...) trả giá trị mặc định thay vì ném lỗi.
        unitTests.isReturnDefaultValues = true
        // Ảnh chụp màn hình (Robolectric) cần tài nguyên thật của app.
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":shared"))
    // Đăng nhập bằng Google: Credential Manager (bảng chọn tài khoản Google của Android), trả ID token cho máy chủ.
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("com.android.billingclient:billing-ktx:8.0.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    // Mô hình trên máy: Whisper tiny (lang/WhisperLid) và Silero VAD (audio/SpeechDetector).
    // Không dùng chung với thư viện nào khác kèm libonnxruntime.so riêng (vd. sherpa-onnx): hai bản cùng tên không nạp chung
    // được, và JNI của mỗi bản đòi ký hiệu gắn đúng phiên bản của nó (OrtGetApiBase@VERS_1.28.0).
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    // Bản máy tính (có thư viện native cho macOS/Linux/Windows) để chạy Whisper tiny trong unit test (WhisperLidTest).
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.28.0")
    // Chụp ảnh màn hình giao diện trên JVM, không cần điện thoại (xem ui/ScreenshotTest).
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.81.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.81.0")

    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended") // biểu tượng các mục Cài đặt; R8 bỏ phần không dùng
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}

// Ảnh chụp màn hình chỉ chạy khi yêu cầu (chậm, và ghi file PNG):
//   ./gradlew testDebugUnitTest -Pscreenshots     -> app/build/screenshots/
tasks.withType<Test>().configureEach {
    if (project.hasProperty("screenshots")) systemProperty("roborazzi.test.record", "true")
    else exclude("**/ScreenshotTest*")
    // Chạy lại cổng ngôn ngữ trên bản ghi gỡ lỗi thật (xem lang/GateReplayTest):
    //   ./gradlew testDebugUnitTest --tests '*GateReplayTest' -PlidReplay=<thư mục files/debug>
    if (project.hasProperty("lidReplay")) {
        systemProperty("lidReplay", project.property("lidReplay").toString())
        listOf("lidPad", "lidOut", "lidSwap").forEach { k -> if (project.hasProperty(k)) systemProperty(k, project.property(k).toString()) }
    } else exclude("**/GateReplayTest*")
}
