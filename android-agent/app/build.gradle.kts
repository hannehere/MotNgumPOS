plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "vn.motngum.agent"
    compileSdk = 34

    defaultConfig {
        applicationId = "vn.motngum.agent"
        minSdk = 26          // Android 8.0+
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Ký bằng debug key cho tiện cài nội bộ. Muốn phát hành thì tạo keystore riêng.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

// Robolectric mặc định tự tải "android-all" từ Maven lúc chạy test -> hay lỗi mạng trên CI.
// Cho Gradle tải trước (có cache, tự thử lại) rồi chạy Robolectric ở chế độ offline.
// Đổi version này khi nâng Robolectric hoặc đổi @Config(sdk = ...) trong test.
// Mỗi file một cấu hình riêng: cùng tên thư viện thì Gradle chỉ giữ 1 phiên bản trong 1 cấu hình.
val robolectricSdks = mapOf(
    "34" to "14-robolectric-10818077-i7", // @Config(sdk = [34]) trong test
    "35" to "15-robolectric-12650502-i7", // Robolectric dùng để nạp tài nguyên app
)
val robolectricJars = robolectricSdks.map { (sdk, version) ->
    configurations.create("robolectricSdk$sdk") { isTransitive = false }.also {
        dependencies.add(it.name, "org.robolectric:android-all-instrumented:$version")
    }
}
val robolectricDir = layout.buildDirectory.dir("robolectric-jars")
val copyRobolectricJars by tasks.registering(Copy::class) {
    from(robolectricJars)
    into(robolectricDir)
}
tasks.withType<Test>().configureEach {
    dependsOn(copyRobolectricJars)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricDir.get().asFile.absolutePath)
}
