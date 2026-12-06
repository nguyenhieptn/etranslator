import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI
import java.security.MessageDigest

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
        // Chỉ build cho arm64 (Galaxy S25): bớt ~60 MB thư viện native của sherpa-onnx.
        ndk { abiFilters += "arm64-v8a" }
    }

    // Mô hình nhận diện ngôn ngữ trong assets/lid: không nén để nạp nhanh.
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

// sherpa-onnx (nhận diện ngôn ngữ nói trên máy) không có trên Maven: tải AAR từ GitHub Releases
// một lần vào .deps/ (gitignore) và kiểm tra SHA-256.
val sherpaVersion = "2.0.3"
val sherpaSha256 = "4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50"
val sherpaAar = rootProject.file(".deps/sherpa-onnx-$sherpaVersion.aar")
fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
if (!sherpaAar.exists() || sha256(sherpaAar) != sherpaSha256) {
    sherpaAar.parentFile.mkdirs()
    val part = File(sherpaAar.path + ".part")
    val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-$sherpaVersion.aar"
    logger.lifecycle("Downloading $url")
    URI(url).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
    check(sha256(part) == sherpaSha256) { "SHA-256 của ${part.name} không khớp" }
    part.renameTo(sherpaAar)
}

dependencies {
    implementation(files(sherpaAar))
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    // Chụp ảnh màn hình giao diện trên JVM, không cần điện thoại (xem ui/ScreenshotTest).
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.81.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.81.0")

    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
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
}
